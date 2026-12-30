package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.main.component.maskIpAddress
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MainInfoStripMaskTest {

    @Test
    fun `masked ipv4 keeps its first octet only`() {
        assertEquals("108.***.***.***", maskIpAddress("108.167.225.113"))
    }

    @Test
    fun `masked ipv6 keeps its first group only`() {
        assertEquals("2001:****:****:****", maskIpAddress("2001:db8::1"))
    }

    @Test
    fun `blank address stays blank`() {
        assertEquals("", maskIpAddress("  "))
    }
}
