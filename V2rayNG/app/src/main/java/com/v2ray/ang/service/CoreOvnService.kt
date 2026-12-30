/*
 * PattNG: the VpnService that runs an imported OpenVPN profile. It is the tunnel itself: no Xray, no tun2socks. The
 * OpenVPN process opens no tun on its own; this service creates the tun the pushed configuration asks for, protects the
 * sockets OpenVPN asks for via the management interface, and reports the connection to the rest of the app as the other
 * cores do. Nothing of the configuration is parsed here; the file is run whole by the process and the management
 * interface, see [OvnTunnel].
 */
package com.v2ray.ang.service

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.VpnService
import android.net.NetworkCapabilities
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.OvnDirectRequest
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.LogUtil
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@SuppressLint("VpnServicePolicy")
class CoreOvnService : VpnService(), OvnTunnelCallbacks {

    private val running = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    /** PattNG: whether the started signal was told for the current connection, see [onTunnelState]. */
    private val startedSuccess = AtomicBoolean(false)
    private var tunnel: OvnTunnel? = null
    private var tun: ParcelFileDescriptor? = null
    /** PattNG: whether the last tun's pushed routes covered the whole internet, for the bypass-LAN status. */
    private var lastCoversAll = false

    /** PattNG: the last tun receive/transmit byte counts and when they were taken, for the speed notification. */
    private var lastRx = 0L
    private var lastTx = 0L
    private var lastTrafficTime = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> NotificationManager.stopSpeedNotification()
                Intent.ACTION_SCREEN_ON -> NotificationManager.startSpeedNotification()
            }
            val what = intent?.getIntExtra("key", 0) ?: return
            when (what) {
                AppConfig.MSG_STATE_STOP -> stopOvn(sendStop = true)
                AppConfig.MSG_STATE_RESTART -> restartOvn()
                AppConfig.MSG_REGISTER_CLIENT -> {
                    if (running.get()) {
                        resultCode = Activity.RESULT_OK
                        // PattNG: a screen opening while the tunnel is up is told its state at once, as the Xray
                        // daemon tells it; the answer to the ordered query alone leaves a new screen's button off.
                        MessageHelper.sendMsg2UI(this@CoreOvnService, AppConfig.MSG_STATE_RUNNING, "")
                    }
                }
                AppConfig.MSG_OVN_AUTH_RESPONSE -> {
                    val lines = intent.getStringExtra("content").orEmpty().lines()
                    if (lines.size < 2) {
                        LogUtil.w(AppConfig.TAG, "StartCore-OVN: auth response received with ${lines.size} lines")
                    } else {
                        LogUtil.w(AppConfig.TAG, "StartCore-OVN: auth response received (${lines.size} lines)")
                        // PattNG: only the shape, never the secrets: how long each side is, and whether it is not pure
                        // ASCII or carries zero-width joiners (U+200C/U+200D, common when a Persian IME types).
                        val shape = lines.take(2).joinToString("|") {
                            "len=${it.length},nonAscii=${it.any { c -> c.code > 127 }},zwnj=${it.indexOf('\u200C') >= 0 || it.indexOf('\u200D') >= 0}"
                        }
                        LogUtil.w(AppConfig.TAG, "StartCore-OVN: auth response shape: $shape")
                    }
                    if (lines.size >= 2) tunnel?.supplyCredentials(lines[0], lines[1])
                }
                AppConfig.MSG_OVN_AUTH_CANCEL -> stopOvn(sendStop = true)
                AppConfig.MSG_OVN_MEASURE_DIRECT -> {
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    val request = intent.getSerializableExtra("content") as? OvnDirectRequest
                    if (request != null) measureOvnDirect(request.host, request.port, request.requestId)
                }
                AppConfig.MSG_MEASURE_DELAY -> {
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    measureOvnDelay(intent.getStringExtra("content").orEmpty())
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        LogUtil.i(AppConfig.TAG, "StartCore-OVN: Service created")
        NotificationManager.attachOvnService(this)
        NotificationManager.ensureForeground()
        val filter = IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE)
        filter.addAction(Intent.ACTION_SCREEN_ON)
        filter.addAction(Intent.ACTION_SCREEN_OFF)
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationManager.ensureForeground()
        if (running.compareAndSet(false, true)) {
            stopping.set(false)
            startOvn()
        }
        return START_STICKY
    }

    override fun onRevoke() {
        LogUtil.w(AppConfig.TAG, "StartCore-OVN: Permission revoked")
        stopOvn(sendStop = true)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopOvn(sendStop = false)
        try {
            unregisterReceiver(receiver)
        } catch (ignored: Exception) {
        }
        NotificationManager.attachOvnService(null)
    }

    // ---------- OvnTunnelCallbacks ----------

    override fun protectSocket(fd: Int): Boolean = protect(fd)

    override fun openTun(
        local: String?,
        prefix: Int,
        dns: List<String>,
        routes: List<String>,
        local6: String?,
        prefix6: Int,
        dns6: List<String>,
        routes6: List<String>,
    ): ParcelFileDescriptor? {
        if (tun?.fileDescriptor?.valid() == true) {
            tun?.close()
            tun = null
        }
        return try {
            val builder = Builder()
            builder.setSession("PattNG-OVPN")
            // PattNG: the tun takes the global VPN MTU, as every VPN tun of the app does, instead of a fixed value.
            builder.setMtu(SettingsManager.getVpnMtu())
            builder.addAddress(local ?: "10.8.0.4", prefix)
            var coversAll = false
            for (route in routes) {
                val p = route.split("/")
                if (p.size < 2) continue
                try {
                    val pfx = p[1].toInt()
                    if (pfx == 0) coversAll = true
                    builder.addRoute(p[0], pfx)
                } catch (ignored: Exception) {
                }
            }
            // PattNG: with no covering route pushed, route the whole internet — or, with bypass-LAN, the public
            // ranges of it, so the private/LAN ranges stay direct, as the other VPN tun does.
            if (!coversAll) {
                OvnSettingsPolicy.fallbackRoutes(
                    bypassLan = SettingsManager.routingRulesetsBypassLan(),
                    routedIpList = AppConfig.ROUTED_IP_LIST,
                ).forEach { (addr, pfx) ->
                    try {
                        builder.addRoute(addr, pfx)
                    } catch (ignored: Exception) {
                    }
                }
            }
            lastCoversAll = coversAll
            // PattNG: the server's pushed IPv6 lives on the interface, honoring the global IPv6 setting as the other
            // VPN tun does; without a pushed IPv6 address there is nothing to add, so the interface stays IPv4.
            if (MmkvManager.decodeSettingsBool(AppConfig.PREF_IPV6_ENABLED, AppConfig.DEFAULT_IPV6_ENABLED) &&
                !local6.isNullOrBlank()
            ) {
                try {
                    builder.addAddress(local6, prefix6)
                    if (routes6.isEmpty()) {
                        builder.addRoute("::", 0)
                    } else {
                        for (route in routes6) {
                            val p = route.split("/")
                            if (p.size != 2) continue
                            val pfx = p[1].toIntOrNull() ?: continue
                            builder.addRoute(p[0], pfx)
                        }
                    }
                } catch (ignored: Exception) {
                }
                for (server in dns6) {
                    try {
                        builder.addDnsServer(server)
                    } catch (ignored: IllegalArgumentException) {
                    }
                }
            }
            // PattNG: the DNS of the tun is the pushed servers, then the app's global VPN DNS, deduplicated; a bare
            // fallback only when neither name any.
            val effectiveDns = (dns + SettingsManager.getVpnDnsServers()).distinct()
            for (server in effectiveDns) {
                try {
                    builder.addDnsServer(server)
                } catch (ignored: IllegalArgumentException) {
                }
            }
            if (effectiveDns.isEmpty()) {
                builder.addDnsServer("8.8.8.8")
                builder.addDnsServer("1.1.1.1")
            }
            // PattNG: the OpenVPN tunnel's tun honors the same per-app proxy routing as every other tun this app
            // opens. Unlike the Xray VPN tun, this app's own package stays on the tun in every per-app mode: its own
            // request to the app's IP API must ride the tunnel out at the exit for the connected check, and the
            // OpenVPN process's own sockets are protected individually, so nothing of the tunnel needs the bypass.
            builder.applyVpnPerAppProxyFromSettings(keepSelfOnTunAlways = true)
            tun = builder.establish()
            LogUtil.i(AppConfig.TAG, "StartCore-OVN: tun established local=$local")
            tun
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-OVN: tun refused", e)
            null
        }
    }

    override fun onTunnelState(connected: Boolean, message: String) {
        LogUtil.i(AppConfig.TAG, "StartCore-OVN: $message")
        if (connected) {
            if (startedSuccess.compareAndSet(false, true)) {
                // PattNG: as a native core does, the first completed connection tells the screen it started, so it
                // runs the delay test that shows this server (the exit) and its delay in the two bars.
                MmkvManager.encodeOvnTunnelUp(true)
                MessageHelper.sendMsg2UI(this, AppConfig.MSG_STATE_START_SUCCESS, "")
                showOvnNotification()
                val status = inactiveOvnStatus()
                if (status != null) {
                    NotificationManager.setStatusLine(status)
                    LogUtil.w(AppConfig.TAG, "StartCore-OVN: settings inactive on this tunnel: $status")
                }
            }
        }
        val what = if (connected) AppConfig.MSG_STATE_RUNNING else AppConfig.MSG_STATE_CONNECTING
        MessageHelper.sendMsg2UI(this, what, message)
    }

    /**
     * PattNG: a one-line status for the banner saying which app-global settings are on but have no effect on the
     * OpenVPN tunnel, or null when none is: the user asked that what the tunnel cannot honor is told, not silently
     * ignored. The tokens come from the pure [OvnSettingsPolicy]; the labels are the settings' own, so every locale
     * already has them.
     */
    private fun inactiveOvnStatus(): String? {
        val tokens = OvnSettingsPolicy.inactiveOnOvn(
            sniffing = MmkvManager.decodeSettingsBool(AppConfig.PREF_SNIFFING_ENABLED, true),
            routeOnly = MmkvManager.decodeSettingsBool(AppConfig.PREF_ROUTE_ONLY_ENABLED, false),
            fakeDns = MmkvManager.decodeSettingsBool(AppConfig.PREF_FAKE_DNS_ENABLED, false),
            localDns = MmkvManager.decodeSettingsBool(AppConfig.PREF_LOCAL_DNS_ENABLED, true),
            appendHttpProxy = MmkvManager.decodeSettingsBool(AppConfig.PREF_APPEND_HTTP_PROXY, false),
            proxySharing = MmkvManager.decodeSettingsBool(AppConfig.PREF_PROXY_SHARING, false),
            domainStrategySet = MmkvManager.decodeSettingsString(AppConfig.PREF_ROUTING_DOMAIN_STRATEGY) != null,
            remoteDnsSet = !MmkvManager.decodeSettingsString(AppConfig.PREF_REMOTE_DNS).isNullOrBlank(),
            domesticDnsSet = !MmkvManager.decodeSettingsString(AppConfig.PREF_DOMESTIC_DNS).isNullOrBlank(),
            routingRulesetSet = !MmkvManager.decodeSettingsString(AppConfig.PREF_ROUTING_RULESET).isNullOrBlank(),
            bypassLanIgnored = SettingsManager.routingRulesetsBypassLan() && lastCoversAll,
            runModeNotVpn = !SettingsManager.isVpnMode(),
        )
        if (tokens.isEmpty()) return null
        val labels = tokens.joinToString(", ") { ovnInactiveLabel(it) }
        return getString(R.string.ovn_inactive_status, labels)
    }

    private fun ovnInactiveLabel(token: String): String =
        when (token) {
            OvnSettingsPolicy.TOKEN_SNIFFING -> getString(R.string.title_pref_sniffing_enabled)
            OvnSettingsPolicy.TOKEN_ROUTE_ONLY -> getString(R.string.title_pref_route_only_enabled)
            OvnSettingsPolicy.TOKEN_FAKE_DNS -> getString(R.string.title_pref_fake_dns_enabled)
            OvnSettingsPolicy.TOKEN_LOCAL_DNS -> getString(R.string.title_pref_local_dns_enabled)
            OvnSettingsPolicy.TOKEN_APPEND_HTTP_PROXY -> getString(R.string.title_pref_append_http_proxy)
            OvnSettingsPolicy.TOKEN_PROXY_SHARING -> getString(R.string.title_pref_proxy_sharing_enabled)
            OvnSettingsPolicy.TOKEN_DOMAIN_STRATEGY -> getString(R.string.routing_settings_domain_strategy)
            OvnSettingsPolicy.TOKEN_REMOTE_DNS -> getString(R.string.title_pref_remote_dns)
            OvnSettingsPolicy.TOKEN_DOMESTIC_DNS -> getString(R.string.title_pref_domestic_dns)
            OvnSettingsPolicy.TOKEN_ROUTING_RULESET -> getString(R.string.routing_settings_title)
            OvnSettingsPolicy.TOKEN_BYPASS_LAN -> getString(R.string.title_pref_vpn_bypass_lan)
            OvnSettingsPolicy.TOKEN_RUN_MODE ->
                resources.getStringArray(R.array.mode_entries).getOrNull(1) ?: "Mode"
            else -> token
        }

    /** PattNG: the OpenVPN server asked for an account the tunnel does not hold; the screen prompts for it. */
    override fun onAuthRequired(retry: Boolean) {
        LogUtil.w(AppConfig.TAG, "StartCore-OVN: server asks for credentials (retry=$retry)")
        MessageHelper.sendMsg2UI(this, AppConfig.MSG_OVN_AUTH_REQUEST, if (retry) "retry" else "")
    }

    override fun onTunnelEnded(id: Long) {
        if (tunnel?.id == id && !stopping.get()) {
            // PattNG: the process died on its own, the server dropped the connection: report it as a core's exit
            // callback would and stop, so the screen does not stay on a dead tunnel.
            LogUtil.w(AppConfig.TAG, "StartCore-OVN: connection lost")
            failure(getString(R.string.ovn_connection_lost))
        }
    }

    override fun onTunnelLog(line: String) {
        LogUtil.d(AppConfig.TAG, line)
    }

    // ---------- lifecycle ----------

    private fun startOvn() {
        thread(isDaemon = true, name = "ovn-start") { startTunnel() }
    }

    /** Brings the OpenVPN process of the selected profile up, telling the screen running and connecting first. */
    private fun startTunnel() {
        try {
            val guid = MmkvManager.getSelectServer() ?: return failure("no server selected")
            val profile = MmkvManager.decodeServerConfig(guid) ?: return failure("cannot read profile")
            if (profile.configType != EConfigType.OPENVPN) return failure("profile is not an OpenVPN profile")
            val raw = MmkvManager.decodeServerRaw(guid) ?: return failure("cannot read the .ovpn content")

            val dir = File(cacheDir, "ovn")
            val binDir = File(dir, "bin")
            val abi = pickAbi() ?: return failure("no OpenVPN binaries for this device")
            if (!extractOvnBinaries(assets, abi, binDir)) {
                return failure("failed to extract the OpenVPN binaries")
            }

            val configFile = File(dir, "profile.ovpn")
            writeOvnFile(configFile, ovnProxyDirective(profile)?.let { "$raw\n$it\n" } ?: raw)
            val credFile = credFileFor(profile)
            val t = OvnTunnel(
                File(cacheDir, "ovn_mgmt.sock"), binDir, configFile, credFile, this,
                OvnSettingsPolicy.tunnelArgs(
                    protocol = MmkvManager.decodeSettingsString(AppConfig.PREF_OVN_PROTOCOL) ?: "adaptive",
                    connectTimeout = MmkvManager.decodeSettingsString(AppConfig.PREF_OVN_CONNECT_TIMEOUT) ?: "60",
                    tls13 = MmkvManager.decodeSettingsBool(AppConfig.PREF_OVN_TLS13, false),
                    seamless = MmkvManager.decodeSettingsBool(AppConfig.PREF_OVN_SEAMLESS, false),
                ),
            )
            tunnel = t
            // PattNG: as an Aether core's warm-up does, tell the screen the service runs first, then that it is
            // connecting: the screen shows the connecting state only while it sees a running service.
            MessageHelper.sendMsg2UI(this, AppConfig.MSG_STATE_RUNNING, "")
            MessageHelper.sendMsg2UI(this, AppConfig.MSG_STATE_CONNECTING, getString(R.string.ovn_core_connecting))
            t.start()
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-OVN: start failed", e)
            failure("${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** The username/password the configuration's auth-user-pass asks for, or null when it is inline or absent. */
    private fun credFileFor(profile: ProfileItem): File? {
        if (profile.username.isNullOrEmpty()) return null
        val cred = File(File(cacheDir, "ovn"), "cred")
        writeOvnFile(cred, "${profile.username}\n${profile.password.orEmpty()}\n")
        return cred
    }

    /**
     * PattNG: the http-proxy/socks-proxy directive the profile's proxy calls for, appended to the configuration the
     * tunnel runs, or null when none is set. The proxy username/password, when given, go in their own file beside the
     * profile credentials, as OpenVPN expects for proxy authentication. The directive is appended so it wins over one
     * written in the configuration itself.
     */
    private fun ovnProxyDirective(profile: ProfileItem): String? {
        val directive = when (profile.ovnProxyType) {
            "http" -> "http-proxy"
            "socks5" -> "socks-proxy"
            else -> return null
        }
        val host = profile.ovnProxyHost?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        val port = profile.ovnProxyPort?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        val auth = profile.ovnProxyUsername?.trim().takeUnless { it.isNullOrEmpty() }?.let { user ->
            val authFile = File(File(cacheDir, "ovn"), "proxy-auth")
            writeOvnFile(authFile, "$user\n${profile.ovnProxyPassword.orEmpty()}\n")
            " ${authFile.absolutePath}"
        } ?: ""
        return "$directive $host $port$auth"
    }

    private fun pickAbi(): String? {
        val have = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        return Build.SUPPORTED_ABIS.firstOrNull { have.contains(it) }
    }

    /**
     * PattNG: a restart, like the other cores': the current tunnel stops — the screen is told it stopped — and the
     * newly selected profile connects after the same beat the manager's restart gives the old core to exit.
     */
    private fun restartOvn() {
        thread(isDaemon = true, name = "ovn-restart") {
            stopTunnelOnly()
            MessageHelper.sendMsg2UI(this@CoreOvnService, AppConfig.MSG_STATE_STOP_SUCCESS, "")
            Thread.sleep(500)
            if (running.compareAndSet(false, true)) {
                stopping.set(false)
                startTunnel()
            }
        }
    }

    /** Tears the tunnel and the tun down and resets the per-connection state; the service itself stays. */
    private fun stopTunnelOnly() {
        stopping.set(true)
        running.set(false)
        startedSuccess.set(false)
        MmkvManager.encodeOvnTunnelUp(false)
        tunnel?.stop()
        tunnel = null
        tun?.let {
            try {
                it.close()
            } catch (ignored: Exception) {
            }
            tun = null
        }
        lastTrafficTime = 0L
    }

    /** Tears the tunnel down, once. [sendStop] tells the screen it stopped. */
    private fun stopOvn(sendStop: Boolean) {
        if (!stopping.compareAndSet(false, true)) return
        running.set(false)
        startedSuccess.set(false)
        MmkvManager.encodeOvnTunnelUp(false)
        tunnel?.stop()
        tunnel = null
        tun?.let {
            try {
                it.close()
            } catch (ignored: Exception) {
            }
            tun = null
        }
        lastTrafficTime = 0L
        NotificationManager.stopSpeedNotification()
        NotificationManager.cancelNotification()
        if (sendStop) {
            MessageHelper.sendMsg2UI(this, AppConfig.MSG_STATE_STOP_SUCCESS, "")
            stopSelf()
        }
    }

    private fun failure(message: String) {
        LogUtil.e(AppConfig.TAG, "StartCore-OVN: $message")
        MessageHelper.sendMsg2UI(this, AppConfig.MSG_STATE_START_FAILURE, message)
        stopOvn(sendStop = true)
    }

    /** PattNG: builds the foreground notification of the running profile and starts its speed display. */
    private fun showOvnNotification() {
        val profile = MmkvManager.getSelectServer()?.let { MmkvManager.decodeServerConfig(it) }
        NotificationManager.showNotification(profile)
        NotificationManager.startSpeedNotification()
    }

    /**
     * PattNG: the proxy (tunnel) traffic of this connection, uplink then downlink bytes per second, read from the tun
     * device counters, for the speed notification. Called on the notification's own thread.
     */
    fun pollTraffic(): Pair<Long, Long> {
        var rx = 0L
        var tx = 0L
        try {
            for (line in File("/proc/net/dev").readLines()) {
                val name = line.substringBefore(':').trim()
                if (!name.startsWith("tun")) continue
                val parts = line.substringAfter(':').trim().split(Regex("\\s+"))
                if (parts.size >= 9) {
                    rx += parts[0].toLong()
                    tx += parts[8].toLong()
                }
            }
        } catch (ignored: Exception) {
        }
        val now = System.currentTimeMillis()
        if (lastTrafficTime == 0L) {
            lastRx = rx
            lastTx = tx
            lastTrafficTime = now
            return 0L to 0L
        }
        val seconds = (now - lastTrafficTime) / 1000.0
        val uplink = if (seconds > 0 && tx >= lastTx) ((tx - lastTx) / seconds).toLong() else 0L
        val downlink = if (seconds > 0 && rx >= lastRx) ((rx - lastRx) / seconds).toLong() else 0L
        lastRx = rx
        lastTx = tx
        lastTrafficTime = now
        return uplink to downlink
    }

    /**
     * PattNG: the running OpenVPN profile's delay and place, for the UI's connectivity check. The delay is the same
     * measure the group's ping runs (see [RealPingWorkerService]) — a TCP connect to the profile's own endpoint — and
     * it is reported outside the tunnel first: the protected connect crosses the device's own network, so the
     * connected check shows the same "direct / outside the tunnel" delay as the profile's row, and the log says so.
     * The tunneled connect, then a plain-HTTP anycast probe through the tun, stand in when the direct one does not
     * answer; each a single attempt — a burst of bare handshakes trips the free servers' rate limit, which reads
     * "unreachable" on a connection that carries traffic fine. The place rides the tunnel: the app's IP API over the
     * tun answers with the exit's country, city and address.
     */
    private fun measureOvnDelay(requestId: String) {
        if (requestId.isEmpty()) return
        thread(isDaemon = true, name = "ovn-measure") {
            try {
                val guid = MmkvManager.getSelectServer() ?: return@thread
                val profile = MmkvManager.decodeServerConfig(guid)
                if (profile?.configType != EConfigType.OPENVPN) return@thread
                val host = profile.server.orEmpty()
                val port = profile.serverPort.orEmpty().toIntOrNull()
                if (host.isBlank() || port == null) return@thread
                var delay = -1L
                var path = "direct(network)"
                var errorStr = ""
                // 1) Direct / outside the tunnel, the measure the profile's own row shows: a socket bound to the
                // underlying (non-VPN) network crosses the device's own network, as the OpenVPN process's own do.
                try {
                    delay = directProbeTime(host, port)
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-OVN: measure delay failed", e)
                }
                // 2) The tunneled connect, the way the plain group ping would ride the tun out at the exit.
                if (delay < 0L) {
                    path = "tunnel(route)"
                    try {
                        delay = SpeedtestManager.socketConnectTime(host, port, 2000)
                    } catch (e: Exception) {
                        LogUtil.e(AppConfig.TAG, "StartCore-OVN: measure delay failed", e)
                    }
                }
                // 3) A plain-HTTP anycast probe through the tun; the HTTPS delay URL would add a TLS round trip and
                // read far bigger than the connection really has.
                if (delay < 0L) {
                    path = "tunnel(http-anycast)"
                    val t0 = System.currentTimeMillis()
                    val body = HttpUtil.getUrlContent(
                        UrlContentRequest(
                            url = "http://cp.cloudflare.com/generate_204",
                            timeout = 3000,
                            httpPort = 0,
                        )
                    )
                    if (body != null) delay = System.currentTimeMillis() - t0
                }
                if (delay < 0L) errorStr = getString(R.string.ovn_probe_failed)
                // WARN on purpose: LogUtil's default level is "warning", so an INFO line would never reach the log.
                LogUtil.w(AppConfig.TAG, "PingPath: type=OPENVPN connected=ovn-tunnel path=$path dest=$host:$port ms=$delay")
                // The delay answer first, as the cores'; the place follows, on the app's own IP API.
                MessageHelper.sendMsg2UI(
                    this, AppConfig.MSG_MEASURE_DELAY_RESULT,
                    ConnectionTestResult(delayMillis = delay, errorMessage = errorStr), requestId
                )
                if (delay >= 0L) {
                    val endpoint = SpeedtestManager.lookupRemoteIPInfo(0, null, null)
                    if (endpoint != null && (endpoint.country != null || endpoint.ipAddress != null)) {
                        MessageHelper.sendMsg2UI(
                            this, AppConfig.MSG_MEASURE_DELAY_RESULT,
                            ConnectionTestResult(
                                delayMillis = delay,
                                errorMessage = errorStr,
                                country = endpoint.country,
                                ipAddress = endpoint.ipAddress,
                                countryName = endpoint.countryName,
                                city = endpoint.city,
                            ), requestId
                        )
                    }
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-OVN: measure current failed", e)
            }
        }
    }

    /**
     * PattNG: the direct probe behind the group ping of OpenVPN rows while this tunnel is up: a socket bound to the
     * underlying network in this process crosses the device's own network instead of riding the tun out at the exit
     * (see [RealPingWorkerService]). Runs on a thread of its own, so the daemon's main thread never waits on a connect,
     * and reports on the broadcast the caller's own one-shot receiver listens for, matched by the request id.
     */
    private fun measureOvnDirect(host: String, port: Int, requestId: String) {
        thread(isDaemon = true, name = "ovn-direct-probe") {
            val delay = directProbeTime(host, port)
            // WARN on purpose: LogUtil's default level is "warning", so an INFO line would never reach the log.
            LogUtil.w(AppConfig.TAG, "PingPath: type=OPENVPN connected=ovn-tunnel path=direct(network) dest=$host:$port ms=$delay")
            MessageHelper.sendMsg2UI(
                this, AppConfig.MSG_OVN_MEASURE_DIRECT_RESULT,
                ConnectionTestResult(delayMillis = delay), requestId
            )
        }
    }

    /**
     * PattNG: a direct latency that bypasses the OVN tun at the network level rather than trusting per-socket protect,
     * which this tunnel does not honour in practice: the probe socket is created through the underlying (non-VPN)
     * network's socket factory, so the VPN's routes never carry its packets. On a device whose only connectivity is the
     * tunnel itself there is nothing to bind and it fails.
     */
    private fun directProbeTime(host: String, port: Int): Long {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return -1L
        val network = cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net)
            caps != null
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } ?: return -1L
        val start = System.currentTimeMillis()
        return try {
            network.getSocketFactory().createSocket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 1500)
                System.currentTimeMillis() - start
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-OVN: direct probe failed $host:$port", e)
            -1L
        }
    }
}
