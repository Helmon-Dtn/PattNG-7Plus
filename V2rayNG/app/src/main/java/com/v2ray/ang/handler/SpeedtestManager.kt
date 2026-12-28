package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.IPAPIInfo
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException

object SpeedtestManager {

    data class RemoteEndpointInfo(
        val country: String?,
        val ipAddress: String?,
        // PattNG-7Plus: the exit's full country name and city, as the lookup answered them.
        val countryName: String? = null,
        val city: String? = null,
    )

    /**
     * Measures the time taken to establish a TCP connection to a given URL and port.
     *
     * @param url The URL to connect to.
     * @param port The port to connect to.
     * @return The connection time in milliseconds, or -1 if the connection failed.
     */
    fun socketConnectTime(url: String, port: Int, timeoutMs: Int = 1500): Long =
        socketConnectTime(url, port, timeoutMs, null)

    /**
     * Measures the time taken to establish a TCP connection to a given URL and port, letting the caller protect the
     * socket against a VPN tunnel first, so the probe crosses the device's own network (as the OpenVPN tunnel's does,
     * see [com.v2ray.ang.service.CoreOvnService]).
     *
     * @param protect Runs with the raw socket, before the connection, for a [com.v2ray.ang.service.CoreOvnService] to
     * protect it from its own tunnel; null to connect plain.
     * @return The connection time in milliseconds, or -1 if the connection failed.
     */
    fun socketConnectTime(url: String, port: Int, timeoutMs: Int, protect: ((Socket) -> Unit)?): Long {
        var socket: Socket? = null
        val start = System.currentTimeMillis()

        try {
            val s = Socket()
            socket = s
            protect?.invoke(s)
            s.connect(InetSocketAddress(url, port), timeoutMs)

            return System.currentTimeMillis() - start
        } catch (e: UnknownHostException) {
            LogUtil.e(AppConfig.TAG, "Unknown host: $url", e)
        } catch (e: IOException) {
            LogUtil.e(AppConfig.TAG, "socketConnectTime IOException: ${e.message}")
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to establish socket connection to $url:$port", e)
        } finally {
            socket?.let { s ->
                try {
                    if (!s.isClosed) {
                        s.close()
                    }
                } catch (closeEx: IOException) {
                }
            }
        }
        return -1
    }

    /** Where the connection stands, looked up through the running core's local proxy, as its check reads it. */
    fun getRemoteIPInfo(): RemoteEndpointInfo? {
        val httpPort = SettingsManager.getHttpPort()
        if (httpPort == 0) return null
        return lookupRemoteIPInfo(httpPort, SettingsManager.getSocksUsername(), SettingsManager.getSocksPassword())
    }

    /**
     * Where the connection stands, looked up on the app's IP API over [httpPort]. PattNG: the OpenVPN tunnel has no
     * local proxy; its check passes 0, and the unprotected request rides the tun out at the exit the profile runs.
     */
    fun lookupRemoteIPInfo(httpPort: Int, proxyUsername: String?, proxyPassword: String?): RemoteEndpointInfo? {
        // PattNG-7Plus: a stored old default migrates to the new one; a URL the user picked stays.
        val oldDefault = "https://api.ip.sb/geoip"
        val url = MmkvManager.decodeSettingsString(AppConfig.PREF_IP_API_URL)
            ?.takeIf { it.isNotBlank() && it != oldDefault }
            ?: AppConfig.IP_API_URL

        val content = HttpUtil.getUrlContent(
            UrlContentRequest(
                url = url,
                timeout = 5000,
                httpPort = httpPort,
                proxyUsername = proxyUsername,
                proxyPassword = proxyPassword,
            )
        ) ?: return null
        val ipInfo = JsonUtil.fromJsonSafe(content, IPAPIInfo::class.java) ?: return null

        val ip = listOf(
            ipInfo.ip,
            ipInfo.clientIp,
            ipInfo.ip_addr,
            ipInfo.query
        ).firstOrNull { !it.isNullOrBlank() }

        val country = listOf(
            ipInfo.country_code,
            ipInfo.country,
            ipInfo.countryCode,
            ipInfo.location?.country_code
        ).firstOrNull { !it.isNullOrBlank() }

        return RemoteEndpointInfo(
            country = country,
            ipAddress = ip,
            // PattNG-7Plus: the full name sits in country_name where the API names it so, and in
            // country where that field carries the name (api.ip.sb) rather than the code.
            countryName = listOf(ipInfo.country_name, ipInfo.country)
                .firstOrNull { !it.isNullOrBlank() && !it.equals(country, ignoreCase = true) },
            city = listOf(ipInfo.city, ipInfo.city_name)
                .firstOrNull { !it.isNullOrBlank() },
        )
    }
}
