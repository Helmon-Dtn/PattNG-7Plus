package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OvnSettingsPolicyTest {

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
