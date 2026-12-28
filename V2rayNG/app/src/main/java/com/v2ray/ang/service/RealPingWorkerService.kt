package com.v2ray.ang.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.AetherDelayTester
import com.v2ray.ang.core.CoreConfigContextBuilder
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.OvnDirectRequest
import com.v2ray.ang.dto.RealPingEvent
import com.v2ray.ang.dto.entities.ProfileEntry
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** PattNG: how long a direct probe through the OVN daemon may take before the ping reads it as a failure. */
internal const val OVN_DIRECT_PROBE_TIMEOUT_MS = 4000L

/**
 * PattNG: whether a profile's ping must be probed direct, through the OVN daemon. While an OpenVPN tunnel is up, an
 * unprotected probe socket would ride the tun out at the exit; a profile with a direct endpoint is then probed there,
 * where alone the daemon can protect the socket from its own tunnel.
 */
internal fun needsOvnDirectProbe(ovnTunnelUp: Boolean, hasDirectEndpoint: Boolean): Boolean =
    ovnTunnelUp && hasDirectEndpoint

/** PattNG: whether [config] can be reached by a plain TCP probe of its own endpoint, the way a direct ping measures it. */
private fun hasDirectPingEndpoint(config: ProfileItem): Boolean =
    !config.configType.isComplexType()
        && config.configType != EConfigType.HYSTERIA2
        && config.configType != EConfigType.WIREGUARD
        && config.alpn?.startsWith("h3") != true
        && config.server.isNotNullEmpty()
        && config.serverPort?.toIntOrNull() != null

internal object RealPingExecutionLimiter {
    private val customConfigMutex = Mutex()

    suspend fun <T> run(configType: EConfigType, block: () -> T): T {
        // Custom profiles bypass speed-test trimming and start complete Xray configs.
        // Parallel teardown can abort the native probe process, so serialize their
        // JNI measurements globally across batches.
        return if (configType == EConfigType.CUSTOM) {
            customConfigMutex.withLock { block() }
        } else {
            block()
        }
    }
}

/**
 * Worker that runs a batch of real-ping tests independently.
 * Each batch owns its own CoroutineScope/dispatcher and can be cancelled separately.
 */
class RealPingWorkerService(
    private val context: Context,
    private val guids: List<String>,
    private val onlyTcp: Boolean = false,
    private val onEvent: (RealPingEvent) -> Unit = {}
) {
    private val job = SupervisorJob()
    private val concurrency = SettingsManager.getRealPingConcurrency()
    private val dispatcher = Executors.newFixedThreadPool(if (onlyTcp) concurrency * 2 else concurrency).asCoroutineDispatcher()
    private val scope = CoroutineScope(job + dispatcher + CoroutineName("RealPingBatchWorker"))

    // Names the measurements of this batch in the native core, so that cancel() ends them and no other batch's
    private val batch = UUID.randomUUID().toString()

    // PattNG: whether the OVN daemon's tunnel is up, asked once per batch on an ordered broadcast that only a running
    // CoreOvnService acknowledges; its OpenVPN rows then probe direct and protected through that daemon.
    private val ovnTunnelUp: Deferred<Boolean> = scope.async {
        suspendCancellableCoroutine { cont ->
            MessageHelper.sendMsg2ServiceForResult(context, AppConfig.MSG_OVN_IS_RUNNING, "") { handled ->
                if (cont.isActive) cont.resume(handled)
            }
        }
    }

    private val runningCount = AtomicInteger(0)
    private val totalCount = AtomicInteger(0)

    fun start() {
        val jobs = guids.map { guid ->
            totalCount.incrementAndGet()
            scope.launch {
                runningCount.incrementAndGet()
                try {
                    val result = if (onlyTcp) startTcping(guid) else startRealPing(guid)
                    if (scope.isActive) {
                        onEvent(RealPingEvent.Result(guid, result))
                    }
                } catch (_: Throwable) {
                    // ignore
                } finally {
                    val count = totalCount.decrementAndGet()
                    val left = runningCount.decrementAndGet()
                    if (scope.isActive) {
                        onEvent(RealPingEvent.Progress("$left / $count"))
                    }
                }
            }
        }

        scope.launch {
            try {
                joinAll(*jobs.toTypedArray())
                if (isActive) {
                    onEvent(RealPingEvent.Finish("0"))
                }
            } catch (_: CancellationException) {
                // If cancelled, don't send finish event to avoid confusion
            } finally {
                close()
            }
        }
    }

    fun cancel() {
        job.cancel()
        // A measurement blocks its thread in the native core, where a cancelled coroutine does not reach it. The
        // native call runs on a thread of its own: cancel() is often called on the main thread of a service.
        thread(name = "RealPingCancel") { CoreNativeManager.cancelOutboundDelays(batch) }
    }

    private fun close() {
        try {
            dispatcher.close()
        } catch (_: Throwable) {
            // ignore
        }
    }

    private suspend fun startRealPing(guid: String): Long {
        val retFailure = -1L

        val config = MmkvManager.decodeServerConfig(guid) ?: return retFailure
        // An Aether profile is measured through its core alone, unless its subscription chains it with
        // other hops: then it is measured as the chain it runs in, as every chained profile is.
        if (config.configType == EConfigType.AETHER && !CoreConfigContextBuilder.isChained(ProfileEntry(guid, config))) {
            val r = AetherDelayTester.measure(context, guid, config, SettingsManager.getDelayTestUrl())
            // WARN on purpose: LogUtil's default level is "warning", so an INFO line would never reach the log.
            LogUtil.w(AppConfig.TAG, "PingPath: type=AETHER connected=${CoreServiceManager.isRunning()} path=core-socks dest=${SettingsManager.getDelayTestUrl()} ms=$r")
            return r
        }
        // PattNG: while an OpenVPN tunnel is up, an unprotected probe socket would ride its tun out at the exit. The OVN
        // daemon alone can protect a socket from its own tunnel, so a profile with a direct endpoint is probed there.
        if (needsOvnDirectProbe(ovnTunnelUp.await(), hasDirectPingEndpoint(config))) {
            val url = config.server.orEmpty()
            val port = config.serverPort.orEmpty().toIntOrNull() ?: return retFailure
            val tcpTime = ovnDirectMeasure(url, port)
            // WARN on purpose: LogUtil's default level is "warning", so an INFO line would never reach the log.
            LogUtil.w(AppConfig.TAG, "PingPath: type=${config.configType} connected=ovn-tunnel path=direct(protected) dest=$url:$port ms=$tcpTime")
            return tcpTime
        }
        // PattNG: an OpenVPN profile has no native core; measure its endpoint directly.
        if (config.configType == EConfigType.OPENVPN) {
            val url = config.server.orEmpty()
            val port = config.serverPort.orEmpty().toIntOrNull() ?: return retFailure
            val tcpTime = SpeedtestManager.socketConnectTime(url, port, 1000)
            if (tcpTime <= -1L) return retFailure
            // WARN on purpose: LogUtil's default level is "warning", so an INFO line would never reach the log.
            LogUtil.w(AppConfig.TAG, "PingPath: type=OPENVPN connected=${CoreServiceManager.isRunning()} path=route dest=$url:$port ms=$tcpTime")
            return tcpTime
        }

        val configResult = CoreConfigManager.getV2rayConfig4Speedtest(context, guid)
        if (!configResult.status) {
            return retFailure
        }
        val aether = configResult.aetherCore
        if (aether != null) {
            // The configuration reaches the internet through an Aether outbound, so it is measured behind
            // that core: the live session, or a test tunnel on the same port, which its Aether outbounds
            // dial either way, and which dials out through a hop of the chain, as the session's would.
            // Its own server is not probed: it is only reachable through that core.
            return AetherDelayTester.measureVia(context, guid, aether, configResult.content) { _, _ ->
                RealPingExecutionLimiter.run(config.configType) {
                    CoreNativeManager.measureOutboundDelay(configResult.content, SettingsManager.getDelayTestUrl(), batch)
                }
            }
        }
        if (!config.configType.isComplexType()
            && config.configType != EConfigType.HYSTERIA2
            && config.configType != EConfigType.WIREGUARD
            && config.alpn?.startsWith("h3") != true
            && config.server.isNotNullEmpty()
            && config.serverPort?.toIntOrNull() != null
        ) {
            val url = config.server.orEmpty()
            val port = config.serverPort.orEmpty().toInt()
            val tcpTime = SpeedtestManager.socketConnectTime(url, port, 1000)
            if (tcpTime <= -1L) {
                return retFailure
            }
        }

        val coreDelay = RealPingExecutionLimiter.run(config.configType) {
            CoreNativeManager.measureOutboundDelay(configResult.content, SettingsManager.getDelayTestUrl(), batch)
        }
        // WARN on purpose: LogUtil's default level is "warning", so an INFO line would never reach the log.
        LogUtil.w(AppConfig.TAG, "PingPath: type=${config.configType} connected=${CoreServiceManager.isRunning()} path=core-outbound dest=${SettingsManager.getDelayTestUrl()} ms=$coreDelay")
        return coreDelay
    }

    private suspend fun startTcping(guid: String): Long {
        val retFailure = -1L

        val config = MmkvManager.decodeServerConfig(guid) ?: return retFailure
        if (config.configType == EConfigType.AETHER) {
            return AetherDelayTester.reachability(config)
        }
        // PattNG: an OpenVPN profile has no native core; probe direct through the OVN daemon while its tunnel is up.
        if (config.configType == EConfigType.OPENVPN) {
            val url = config.server.orEmpty()
            val port = config.serverPort.orEmpty().toIntOrNull() ?: return retFailure
            return if (needsOvnDirectProbe(ovnTunnelUp.await(), hasDirectPingEndpoint(config))) {
                ovnDirectMeasure(url, port)
            } else {
                SpeedtestManager.socketConnectTime(url, port, 1000)
            }
        }
        if (!config.configType.isComplexType()
            && config.configType != EConfigType.HYSTERIA2
            && config.configType != EConfigType.WIREGUARD
            && config.alpn?.split(',')?.all { it.trim().startsWith("h3") } != true
            && config.server.isNotNullEmpty()
            && config.serverPort?.toIntOrNull() != null
        ) {
            val url = config.server.orEmpty()
            val port = config.serverPort.orEmpty().toInt()
            val tcpTime = SpeedtestManager.socketConnectTime(url, port, 1000)

            return tcpTime
        }

        return retFailure
    }

    /**
     * PattNG: probes one endpoint direct, through the OVN daemon, whose VpnService alone protects a socket from its own
     * tun. A one-shot receiver listens on the activity broadcast for the daemon's answer and is unregistered in all
     * cases, so a dead daemon (or a slow probe) fails the ping on the deadline rather than leaking a receiver.
     */
    private suspend fun ovnDirectMeasure(host: String, port: Int): Long {
        val requestId = UUID.randomUUID().toString()
        val delay = CompletableDeferred<Long>()
        val filter = IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.getIntExtra("key", 0) != AppConfig.MSG_OVN_MEASURE_DIRECT_RESULT) return
                if (intent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID) != requestId) return
                val ms = (intent.getSerializableExtra("content") as? ConnectionTestResult)?.delayMillis ?: -1L
                delay.complete(ms)
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        return try {
            MessageHelper.sendMsg2Service(
                context, AppConfig.MSG_OVN_MEASURE_DIRECT, OvnDirectRequest(host, port, requestId)
            )
            withTimeoutOrNull(OVN_DIRECT_PROBE_TIMEOUT_MS) { delay.await() } ?: -1L
        } finally {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Exception) {
                // unregistering a receiver that never became active is nothing to report
            }
        }
    }
}
