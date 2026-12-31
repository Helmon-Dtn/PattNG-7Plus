package com.v2ray.ang.service

/**
 * PattNG: the policy of syncing the OpenVPN tunnel with the app-global settings — which routes a tun that is not
 * covered by the pushed ones falls back to, and the command-line options of the OpenVPN settings page. Reading the
 * settings is the callers' job; the decisions here are pure, covered by [OvnSettingsPolicyTest].
 */
internal object OvnSettingsPolicy {
    /**
     * The routes a tun that no pushed route covers falls back to: the whole internet, or, with bypass-LAN, the public
     * ranges of it so the private/LAN ranges stay direct, mirroring the other VPN tun.
     */
    fun fallbackRoutes(bypassLan: Boolean, routedIpList: List<String>): List<Pair<String, Int>> =
        if (bypassLan) {
            routedIpList.mapNotNull { cidr ->
                val p = cidr.split("/")
                if (p.size != 2) return@mapNotNull null
                val pfx = p[1].toIntOrNull() ?: return@mapNotNull null
                p[0] to pfx
            }
        } else {
            listOf("0.0.0.0" to 0)
        }

    /**
     * PattNG: the command-line options the OpenVPN settings of this page put on the tunnel. The configuration stays
     * untouched; these options come after `--config` so they win over a directive of the file:
     *  - protocol: ADAPTIVE leaves the profile's own `proto`; TCP and UDP force `--proto tcp-client`/`--proto udp`;
     *  - connect timeout: 10/30/60/120 seconds map to `--connect-timeout`; "0" is the continuous retry the OpenVPN
     *    client already does on its own (infinite retries), so no cap is added;
     *  - Enforce TLS 1.3 adds `--tls-version-min 1.3`;
     *  - Seamless tunnel keeps the tun across reconnects with `--persist-tun` (the tun stays routed, so traffic is
     *    blocked while reconnecting instead of leaking).
     */
    fun tunnelArgs(protocol: String, connectTimeout: String, tls13: Boolean, seamless: Boolean): List<String> {
        val args = mutableListOf<String>()
        when (protocol.lowercase()) {
            "tcp" -> args += listOf("--proto", "tcp-client")
            "udp" -> args += listOf("--proto", "udp")
            else -> Unit
        }
        connectTimeout.trim().toIntOrNull()?.takeIf { it > 0 }?.let { seconds ->
            args += listOf("--connect-timeout", seconds.toString())
        }
        if (tls13) args += listOf("--tls-version-min", "1.3")
        if (seamless) args += "--persist-tun"
        return args
    }
}
