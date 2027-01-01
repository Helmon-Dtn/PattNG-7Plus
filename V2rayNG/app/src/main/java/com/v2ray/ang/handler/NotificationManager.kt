package com.v2ray.ang.handler

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.helper.NotificationHelper
import com.v2ray.ang.service.CoreOvnService
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.min

object NotificationManager {
    private const val NOTIFICATION_ID = 1
    private const val NOTIFICATION_PENDING_INTENT_CONTENT = 0
    private const val NOTIFICATION_PENDING_INTENT_STOP_V2RAY = 1
    private const val NOTIFICATION_PENDING_INTENT_RESTART_V2RAY = 2
    private const val NOTIFICATION_ICON_THRESHOLD = 3000

    private var lastQueryTime = 0L
    private var mBuilder: NotificationCompat.Builder? = null
    private var speedNotificationJob: Job? = null
    private var mNotificationManager: NotificationManager? = null
    private var statusLine: String? = null
    private var lastContentText: String? = null
    /** PattNG: the last banner actually posted, to skip IPC that only redraws what is on screen. */
    private var lastDisplayedContent: String? = null
    private var lastDisplayedIcon = 0
    /** PattNG: the OpenVPN tunnel service, when it is the running connection, see [attachOvnService]. */
    @Volatile
    private var ovnService: CoreOvnService? = null

    /**
     * PattNG: an OpenVPN connection owns the notification of this app while it runs. The native notification helpers
     * resolve their service through [CoreServiceManager], which an OpenVPN-only connection never starts, so the
     * [CoreOvnService] makes itself known here and is released when it ends.
     */
    fun attachOvnService(service: CoreOvnService?) {
        ovnService = service
    }

    /**
     * Shows a line above the traffic text while the running profile cannot carry traffic yet;
     * pass null once it can. The Aether warm-up uses it, since Xray is up before the tunnel
     * behind it is.
     */
    fun setStatusLine(text: String?) {
        statusLine = text
        val builder = mBuilder ?: return
        val content = composeContentText()
        builder.setStyle(NotificationCompat.BigTextStyle().bigText(content))
        builder.setContentText(content)
        lastDisplayedContent = content
        getNotificationManager()?.notify(NOTIFICATION_ID, builder.build())
    }

    private fun composeContentText(): String? =
        listOfNotNull(statusLine, lastContentText?.takeIf { it.isNotEmpty() })
            .joinToString("\n")
            .ifEmpty { null }

    /**
     * Starts the speed notification.
     * @param currentConfig The current profile configuration.
     */
    fun startSpeedNotification() {
        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_SPEED_ENABLED) != true) return
        if (speedNotificationJob != null || (CoreServiceManager.isRunning() == false && ovnService == null)) return
        // PattNG: the speed banner is only visible with the screen on. A tunnel started or restarted while the
        // screen is off must not start the 3s poll; the screen-on broadcast starts it when the user comes back.
        val interactive = (getService()?.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        if (!interactive) return

        var lastZeroSpeed = false

        speedNotificationJob = CoroutineScope(Dispatchers.IO).launch {
            var consecutiveZeroPolls = 0
            while (isActive) {
                lastZeroSpeed = updateSpeedNotificationOnce(lastZeroSpeed)
                // PattNG: once the connection has been idle for a few rounds this banner is not changing; poll for
                // new traffic far less often, and spring back to the active interval the moment any traffic returns.
                consecutiveZeroPolls = if (lastZeroSpeed) consecutiveZeroPolls + 1 else 0
                delay(SpeedDisplayPolicy.nextPollDelayMs(consecutiveZeroPolls))
            }
        }
    }

    /**
     * Shows the notification.
     * @param currentConfig The current profile configuration.
     */
    fun showNotification(currentConfig: ProfileItem?) {
        val service = getService() ?: return

        // Reset last query time to avoid querying stats too soon after showing the notification
        lastQueryTime = System.currentTimeMillis()
        lastContentText = null
        lastDisplayedContent = null
        lastDisplayedIcon = 0

        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        val startMainIntent = Intent(service, MainActivity::class.java)
        val contentPendingIntent = PendingIntent.getActivity(service, NOTIFICATION_PENDING_INTENT_CONTENT, startMainIntent, flags)

        val stopV2RayIntent = Intent(AppConfig.BROADCAST_ACTION_SERVICE)
        stopV2RayIntent.`package` = AppConfig.ANG_PACKAGE
        stopV2RayIntent.putExtra("key", AppConfig.MSG_STATE_STOP)
        val stopV2RayPendingIntent = PendingIntent.getBroadcast(service, NOTIFICATION_PENDING_INTENT_STOP_V2RAY, stopV2RayIntent, flags)

        val restartV2RayIntent = Intent(AppConfig.BROADCAST_ACTION_SERVICE)
        restartV2RayIntent.`package` = AppConfig.ANG_PACKAGE
        restartV2RayIntent.putExtra("key", AppConfig.MSG_STATE_RESTART)
        val restartV2RayPendingIntent = PendingIntent.getBroadcast(service, NOTIFICATION_PENDING_INTENT_RESTART_V2RAY, restartV2RayIntent, flags)

        val channelId = createNotificationChannel()

        mBuilder = NotificationCompat.Builder(service, channelId)
            .setSmallIcon(R.drawable.ic_stat_name)
            .setContentTitle(currentConfig?.remarks ?: service.getString(R.string.app_name))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .addAction(
                R.drawable.ic_delete_24dp,
                service.getString(R.string.notification_action_stop_v2ray),
                stopV2RayPendingIntent
            )
            .addAction(
                R.drawable.ic_restore_24dp,
                service.getString(R.string.title_service_restart),
                restartV2RayPendingIntent
            )

        //mBuilder?.setDefaults(NotificationCompat.FLAG_ONLY_ALERT_ONCE)

        service.startForeground(NOTIFICATION_ID, mBuilder?.build())
    }

    /**
     * Fulfills or refreshes the foreground-service contract before a start command can
     * return early. A duplicate startForegroundService call still requires the service
     * to enter foreground state promptly, even when the core is already running.
     */
    fun ensureForeground() {
        val service = getService() ?: return
        val notification = mBuilder?.build()
        if (notification == null) showNotification(null) else service.startForeground(NOTIFICATION_ID, notification)
    }

    /**
     * Cancels the notification. Leaving the foreground removes the notification a service holds
     * there, but the proxy-only and the root service tear down in onDestroy, when stopSelf() has
     * already taken them out of the foreground: whatever was posted since is an ordinary
     * notification, and it is cancelled by its id.
     */
    fun cancelNotification() {
        val service = getService() ?: return
        speedNotificationJob?.cancel()
        speedNotificationJob = null
        service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
        getNotificationManager()?.cancel(NOTIFICATION_ID)

        mBuilder = null
        statusLine = null
        lastContentText = null
        lastDisplayedContent = null
        lastDisplayedIcon = 0
        mNotificationManager = null
    }

    /**
     * Stops the speed notification.
     */
    fun stopSpeedNotification() {
        speedNotificationJob?.let {
            it.cancel()
            speedNotificationJob = null
            updateNotification("", 0, 0)
        }
    }

    /**
     * Creates the notification channel.
     * @return The channel ID.
     */
    private fun createNotificationChannel(): String {
        val channelId = AppConfig.RAY_NG_CHANNEL_ID
        val service = getService() ?: return channelId
        NotificationHelper.ensureNotificationChannel(
            context = service,
            channelId = channelId,
            channelNameRes = R.string.notification_channel_service,
            // Foreground-service notifications must remain visible; LOW is silent but valid.
            importance = NotificationManager.IMPORTANCE_LOW,
        ) {
            // Lint-visible guard: ensureNotificationChannel already skips this lambda below API 26.
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                lightColor = Color.DKGRAY
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
        }
        return channelId
    }

    /**
     * Updates the notification with the given content text and traffic data.
     * @param contentText The content text.
     * @param proxyTraffic The proxy traffic.
     * @param directTraffic The direct traffic.
     */
    private fun updateNotification(contentText: String?, proxyTraffic: Long, directTraffic: Long) {
        // Taken once: the speed job runs on its own thread, and a stop clears the builder meanwhile.
        val builder = mBuilder ?: return
        val icon = when {
            proxyTraffic < NOTIFICATION_ICON_THRESHOLD && directTraffic < NOTIFICATION_ICON_THRESHOLD ->
                R.drawable.ic_stat_name
            proxyTraffic > directTraffic -> R.drawable.ic_stat_proxy
            else -> R.drawable.ic_stat_direct
        }
        lastContentText = contentText
        val content = composeContentText()
        // PattNG: a banner that shows the exact same text and icon posts a full notification to SystemUI and
        // system_server for nothing. Rebuild only when something the user can see changes, so an active-but-steady
        // connection holds the battery instead of re-announcing the same numbers every poll.
        if (!SpeedDisplayPolicy.shouldRefreshBanner(lastDisplayedContent, content, lastDisplayedIcon, icon)) return
        builder.setSmallIcon(icon)
        lastDisplayedContent = content
        lastDisplayedIcon = icon
        builder.setStyle(NotificationCompat.BigTextStyle().bigText(content))
        builder.setContentText(content)
        getNotificationManager()?.notify(NOTIFICATION_ID, builder.build())
    }

    /**
     * Gets the notification manager.
     * @return The notification manager.
     */
    private fun getNotificationManager(): NotificationManager? {
        if (mNotificationManager == null) {
            val service = getService() ?: return null
            mNotificationManager = service.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        }
        return mNotificationManager
    }

    /**
     * Appends the speed string to the given text.
     * @param text The text to append to.
     * @param name The name of the tag.
     * @param up The uplink speed.
     * @param down The downlink speed.
     */
    private fun appendSpeedString(text: StringBuilder, name: String?, up: Double, down: Double) {
        var n = name ?: "no tag"
        n = n.take(min(n.length, 6))
        text.append(n)
        for (i in n.length..6 step 2) {
            text.append("\t")
        }
        text.append("•  ${up.toLong().toSpeedString()}↑  ${down.toLong().toSpeedString()}↓\n")
    }

    /**
     * Updates the speed notification once.
     * Queries traffic stats, separates proxy and direct, and updates the notification.
     * @param lastZeroSpeed The previous zero speed state.
     * @return The current zero speed state.
     */
    private fun updateSpeedNotificationOnce(lastZeroSpeed: Boolean): Boolean {
        val queryTime = System.currentTimeMillis()
        val sinceLastQueryIn = (queryTime - lastQueryTime)

        // If the query interval is too short, skip this round to avoid excessive CPU usage
        if (sinceLastQueryIn < SpeedDisplayPolicy.ACTIVE_INTERVAL_MS) {
            LogUtil.w(AppConfig.TAG, "Query interval too short: ${sinceLastQueryIn}ms, skipping")
            lastQueryTime = queryTime
            return lastZeroSpeed
        }
        val sinceLastQueryInSeconds = sinceLastQueryIn / 1000.0

        // PattNG: an OpenVPN tunnel has no outbound tags; its whole traffic is proxy, read from the tun device.
        val ovn = ovnService
        if (ovn != null) {
            val (proxyUplink, proxyDownlink) = ovn.pollTraffic()
            val proxyTotal = proxyUplink + proxyDownlink
            val zeroSpeed = proxyTotal == 0L
            if (!zeroSpeed || !lastZeroSpeed) {
                val text = StringBuilder()
                appendSpeedString(text, AppConfig.TAG_PROXY, proxyUplink.toDouble(), proxyDownlink.toDouble())
                appendSpeedString(text, AppConfig.TAG_DIRECT, 0.0, 0.0)
                updateNotification(text.toString(), proxyTotal, 0)
            }
            lastQueryTime = queryTime
            return zeroSpeed
        }

        var proxyUplink = 0L
        var proxyDownlink = 0L
        var directUplink = 0L
        var directDownlink = 0L

        CoreServiceManager.queryAllOutboundTrafficStats().forEach { stat ->
            when {
                // PattNG: the Aether core's tunnel, the traffic of the outbound that dials it a second time.
                stat.tag == AppConfig.TAG_EXIT_NODE -> Unit

                stat.tag == AppConfig.TAG_DIRECT -> {
                    when (stat.direction) {
                        AppConfig.UPLINK -> directUplink += stat.value
                        AppConfig.DOWNLINK -> directDownlink += stat.value
                    }
                }

                // Accumulate stats for all proxy outbounds (including custom subscription tags)
                stat.tag != AppConfig.TAG_BLOCKED -> {
                    when (stat.direction) {
                        AppConfig.UPLINK -> proxyUplink += stat.value
                        AppConfig.DOWNLINK -> proxyDownlink += stat.value
                    }
                }
            }
        }

        val proxyTotal = proxyUplink + proxyDownlink
        val directTotal = directUplink + directDownlink
        val zeroSpeed = proxyTotal + directTotal == 0L
        if (!zeroSpeed || !lastZeroSpeed) {
            val text = StringBuilder()
            appendSpeedString(
                text, AppConfig.TAG_PROXY,
                proxyUplink / sinceLastQueryInSeconds,
                proxyDownlink / sinceLastQueryInSeconds
            )

            appendSpeedString(
                text, AppConfig.TAG_DIRECT,
                directUplink / sinceLastQueryInSeconds,
                directDownlink / sinceLastQueryInSeconds
            )
            updateNotification(text.toString(), proxyTotal, directTotal)
        }
        lastQueryTime = queryTime
        return zeroSpeed
    }

    /**
     * Gets the service instance.
     * @return The service instance.
     */
    private fun getService(): Service? {
        return ovnService ?: CoreServiceManager.serviceControl?.get()?.getService()
    }
}

/** PattNG: pure policy of the speed banner's refresh loop — when an idle connection backs off, and when a refresh
 *  would only redraw what is already on screen. Deterministic; covered by SpeedDisplayPolicyTest. */
internal object SpeedDisplayPolicy {
    const val ACTIVE_INTERVAL_MS = 3_000L
    const val IDLE_POLLS_BEFORE_BACKOFF = 3
    const val IDLE_INTERVAL_MS = 20_000L

    fun nextPollDelayMs(consecutiveZeroPolls: Int): Long =
        if (consecutiveZeroPolls >= IDLE_POLLS_BEFORE_BACKOFF) IDLE_INTERVAL_MS else ACTIVE_INTERVAL_MS

    fun shouldRefreshBanner(previousText: String?, nextText: String?, previousIcon: Int, nextIcon: Int): Boolean =
        previousText != nextText || previousIcon != nextIcon
}
