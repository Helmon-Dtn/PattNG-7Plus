package com.v2ray.ang.service

/**
 * PattNG: the policy of syncing the OpenVPN tunnel with the app-global settings — which settings a tunnel cannot
 * honor (and so must be told, not silently ignored), and which routes a tun that is not covered by the pushed ones
 * falls back to. Reading the settings is the callers' job; the decisions here are pure, covered by
 * [OvnSettingsPolicyTest].
 */
internal object OvnSettingsPolicy {
    const val TOKEN_SNIFFING = "sniffing"
    const val TOKEN_ROUTE_ONLY = "route_only"
    const val TOKEN_FAKE_DNS = "fake_dns"
    const val TOKEN_LOCAL_DNS = "local_dns"
    const val TOKEN_APPEND_HTTP_PROXY = "append_http_proxy"
    const val TOKEN_PROXY_SHARING = "proxy_sharing"
    const val TOKEN_DOMAIN_STRATEGY = "domain_strategy"
    const val TOKEN_REMOTE_DNS = "remote_dns"
    const val TOKEN_DOMESTIC_DNS = "domestic_dns"
    const val TOKEN_ROUTING_RULESET = "routing_ruleset"
    const val TOKEN_BYPASS_LAN = "bypass_lan"
    const val TOKEN_RUN_MODE = "run_mode"

    /**
     * Tokens of the app-global settings that are on but have no effect on an OpenVPN tunnel.
     *
     * [bypassLanIgnored] is bypass-LAN enabled at a moment a covering route was pushed, where it can no longer keep
     * the private ranges direct; the caller tells whether that moment is now. [runModeNotVpn] is the run-mode setting
     * set to proxy/root, which an OpenVPN tunnel always runs as a VPN through.
     */
    fun inactiveOnOvn(
        sniffing: Boolean,
        routeOnly: Boolean,
        fakeDns: Boolean,
        localDns: Boolean,
        appendHttpProxy: Boolean,
        proxySharing: Boolean,
        domainStrategySet: Boolean,
        remoteDnsSet: Boolean,
        domesticDnsSet: Boolean,
        routingRulesetSet: Boolean,
        bypassLanIgnored: Boolean,
        runModeNotVpn: Boolean,
    ): List<String> {
        val on = mutableListOf<String>()
        if (sniffing) on += TOKEN_SNIFFING
        if (routeOnly) on += TOKEN_ROUTE_ONLY
        if (fakeDns) on += TOKEN_FAKE_DNS
        if (localDns) on += TOKEN_LOCAL_DNS
        if (appendHttpProxy) on += TOKEN_APPEND_HTTP_PROXY
        if (proxySharing) on += TOKEN_PROXY_SHARING
        if (domainStrategySet) on += TOKEN_DOMAIN_STRATEGY
        if (remoteDnsSet) on += TOKEN_REMOTE_DNS
        if (domesticDnsSet) on += TOKEN_DOMESTIC_DNS
        if (routingRulesetSet) on += TOKEN_ROUTING_RULESET
        if (bypassLanIgnored) on += TOKEN_BYPASS_LAN
        if (runModeNotVpn) on += TOKEN_RUN_MODE
        return on
    }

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
}
