package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OvnSettingsPolicyTest {

    @Test
    fun emptyStateListsNothing() {
        assertTrue(
            OvnSettingsPolicy.inactiveOnOvn(
                sniffing = false, routeOnly = false, fakeDns = false, localDns = false,
                appendHttpProxy = false, proxySharing = false,
                domainStrategySet = false, remoteDnsSet = false, domesticDnsSet = false,
                routingRulesetSet = false, bypassLanIgnored = false, runModeNotVpn = false,
            ).isEmpty()
        )
    }

    @Test
    fun everyOnSettingIsReported() {
        val tokens = OvnSettingsPolicy.inactiveOnOvn(
            sniffing = true, routeOnly = true, fakeDns = true, localDns = true,
            appendHttpProxy = true, proxySharing = true,
            domainStrategySet = true, remoteDnsSet = true, domesticDnsSet = true,
            routingRulesetSet = true, bypassLanIgnored = true, runModeNotVpn = true,
        )
        assertEquals(
            listOf(
                OvnSettingsPolicy.TOKEN_SNIFFING,
                OvnSettingsPolicy.TOKEN_ROUTE_ONLY,
                OvnSettingsPolicy.TOKEN_FAKE_DNS,
                OvnSettingsPolicy.TOKEN_LOCAL_DNS,
                OvnSettingsPolicy.TOKEN_APPEND_HTTP_PROXY,
                OvnSettingsPolicy.TOKEN_PROXY_SHARING,
                OvnSettingsPolicy.TOKEN_DOMAIN_STRATEGY,
                OvnSettingsPolicy.TOKEN_REMOTE_DNS,
                OvnSettingsPolicy.TOKEN_DOMESTIC_DNS,
                OvnSettingsPolicy.TOKEN_ROUTING_RULESET,
                OvnSettingsPolicy.TOKEN_BYPASS_LAN,
                OvnSettingsPolicy.TOKEN_RUN_MODE,
            ),
            tokens,
        )
    }

    @Test
    fun bypassLanIsReportedOnlyWhenOneIsOnAndIgnored() {
        assertEquals(
            listOf(OvnSettingsPolicy.TOKEN_BYPASS_LAN),
            OvnSettingsPolicy.inactiveOnOvn(
                sniffing = false, routeOnly = false, fakeDns = false, localDns = false,
                appendHttpProxy = false, proxySharing = false,
                domainStrategySet = false, remoteDnsSet = false, domesticDnsSet = false,
                routingRulesetSet = false, bypassLanIgnored = true, runModeNotVpn = false,
            ),
        )
        assertTrue(
            OvnSettingsPolicy.inactiveOnOvn(
                sniffing = false, routeOnly = false, fakeDns = false, localDns = false,
                appendHttpProxy = false, proxySharing = false,
                domainStrategySet = false, remoteDnsSet = false, domesticDnsSet = false,
                routingRulesetSet = false, bypassLanIgnored = false, runModeNotVpn = false,
            ).isEmpty()
        )
        assertEquals(
            listOf(OvnSettingsPolicy.TOKEN_RUN_MODE),
            OvnSettingsPolicy.inactiveOnOvn(
                sniffing = false, routeOnly = false, fakeDns = false, localDns = false,
                appendHttpProxy = false, proxySharing = false,
                domainStrategySet = false, remoteDnsSet = false, domesticDnsSet = false,
                routingRulesetSet = false, bypassLanIgnored = false, runModeNotVpn = true,
            ),
        )
    }

    @Test
    fun openvpnTunnelArgsFollowTheSelectedSettings() {
        assertEquals(
            listOf("--proto", "tcp-client", "--connect-timeout", "30", "--tls-version-min", "1.3", "--persist-tun"),
            OvnSettingsPolicy.tunnelArgs("tcp", "30", tls13 = true, seamless = true),
        )
        assertEquals(
            listOf("--connect-timeout", "60"),
            OvnSettingsPolicy.tunnelArgs("adaptive", "60", tls13 = false, seamless = false),
        )
        assertEquals(
            listOf("--proto", "udp"),
            OvnSettingsPolicy.tunnelArgs("udp", "0", tls13 = false, seamless = false),
        )
        assertEquals(
            emptyList<String>(),
            OvnSettingsPolicy.tunnelArgs("adaptive", "0", tls13 = false, seamless = false),
        )
    }

    @Test
    fun fallbackRoutesBypassLanSkipsPrivateRanges() {
        val publicOnly = OvnSettingsPolicy.fallbackRoutes(true, listOf("0.0.0.0/0", "10.0.0.0/8"))
        assertEquals(listOf("0.0.0.0" to 0, "10.0.0.0" to 8), publicOnly)
        assertEquals(listOf("0.0.0.0" to 0), OvnSettingsPolicy.fallbackRoutes(false, listOf("10.0.0.0/8")))
    }

    @Test
    fun fallbackRoutesDropsMalformedEntries() {
        assertEquals(
            listOf("1.2.3.0" to 24),
            OvnSettingsPolicy.fallbackRoutes(true, listOf("1.2.3.0/24", "not-a-cidr", "x/y", "1.1.1.1/notNumber")),
        )
    }
}
