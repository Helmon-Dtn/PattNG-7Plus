package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RealPingOvnDirectTest {

    @Test
    fun ovnTunnelUpWithADirectEndpointProbesThroughTheDaemon() {
        assertTrue(needsOvnDirectProbe(ovnTunnelUp = true, hasDirectEndpoint = true))
    }

    @Test
    fun noOvnTunnelKeepsTheExistingPlainPath() {
        assertFalse(needsOvnDirectProbe(ovnTunnelUp = false, hasDirectEndpoint = true))
        assertFalse(needsOvnDirectProbe(ovnTunnelUp = false, hasDirectEndpoint = false))
    }

    @Test
    fun profileWithoutADirectEndpointKeepsItsExistingPath() {
        assertFalse(needsOvnDirectProbe(ovnTunnelUp = true, hasDirectEndpoint = false))
    }
}
