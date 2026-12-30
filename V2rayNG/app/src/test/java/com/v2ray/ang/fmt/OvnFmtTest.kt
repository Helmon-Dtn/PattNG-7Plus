package com.v2ray.ang.fmt

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OvnFmtTest {

    @Test
    fun `endpoint of the first active remote directive`() {
        val config = """
            # persistent config
            client
            dev tun
            remote 95.217.181.14 443 tcp
            remote second.example.net 1194 udp
        """.trimIndent()
        assertEquals("95.217.181.14" to "443", OvnFmt.endpoint(config))
        assertEquals("95.217.181.14", OvnFmt.remarks(config))
    }

    @Test
    fun `endpoint ignores commented and remote-random lines`() {
        val config = """
            # remote 1.2.3.4 1194
            remote-random
            remote example.com 443
        """.trimIndent()
        assertEquals("example.com" to "443", OvnFmt.endpoint(config))
    }

    @Test
    fun `endpoint is null and remarks fall back when no remote line`() {
        assertNull(OvnFmt.endpoint("client\ndev tun\n"))
        assertEquals("OpenVPN", OvnFmt.remarks("client\ndev tun\n"))
    }

    @Test
    fun `remarks prefers the friendly profile name over the remote host`() {
        val config = """
            # OVPN_FRIENDLY_PROFILE_NAME=TCP-USA
            client
            remote 203.0.113.1 1194
        """.trimIndent()
        assertEquals("TCP-USA", OvnFmt.remarks(config))
        assertEquals("TCP-USA", OvnFmt.friendlyName(config))
    }

    @Test
    fun `friendly name ignores other comments and a blank marker`() {
        val config = """
            # OVPN_FRIENDLY_PROFILE_NAME=
            # OVPN_FRIENDLY_PROFILE_NAME=TCP-Finland
            remote 95.217.181.14 443 tcp
        """.trimIndent()
        assertEquals("TCP-Finland", OvnFmt.friendlyName(config))
        assertEquals("TCP-Finland", OvnFmt.remarks(config))
    }

    @Test
    fun `remarks falls back to the importer's file name before the remote host`() {
        val config = "client\ndev tun\nremote 203.0.113.1 1194\n"
        assertEquals("my-us-server", OvnFmt.remarks(config, "my-us-server"))
        assertEquals("203.0.113.1", OvnFmt.remarks(config))
        assertEquals("TCP-USA", OvnFmt.remarks("# OVPN_FRIENDLY_PROFILE_NAME=TCP-USA\nremote 203.0.113.1 1194", "my-us-server"))
    }

    @Test
    fun `port comes from the first active remote line`() {
        assertEquals("1194", OvnFmt.port("client\nproto udp\nremote uz1.example.com 1194\n"))
        assertNull(OvnFmt.port("client\ndev tun\n"))
        assertNull(OvnFmt.port("# remote 1.2.3.4 1194\n"))
    }

    @Test
    fun `protocol reads the first active proto directive and none when absent`() {
        assertEquals("UDP", OvnFmt.protocol("client\nproto udp\nremote 1.2.3.4 1194\n"))
        assertEquals("TCP", OvnFmt.protocol("client\nproto tcp-client\nremote 1.2.3.4 443\n"))
        assertNull(OvnFmt.protocol("client\ndev tun\nremote 1.2.3.4 1194\n"))
    }

    @Test
    fun `validate needs an active remote and balanced inline blocks`() {
        val good = """
            client
            dev tun
            proto udp
            remote 95.217.181.14 443 tcp
            <ca>
            -----BEGIN CERTIFICATE-----
            AAAA
            -----END CERTIFICATE-----
            </ca>
        """.trimIndent()
        assertTrue(OvnFmt.validate(good))
        assertFalse(OvnFmt.validate("client\ndev tun\nproto udp\n"))
        assertFalse(OvnFmt.validate(good.replace("</ca>", "")))
    }

    @Test
    fun `auth-user-pass is detected with or without an argument and only when active`() {
        assertTrue(OvnFmt.authUserPass("client\nauth-user-pass\nremote 1.2.3.4 1194\n"))
        assertTrue(OvnFmt.authUserPass("client\nauth-user-pass creds.txt\nremote 1.2.3.4 1194\n"))
        assertFalse(OvnFmt.authUserPass("client\n# auth-user-pass creds.txt\nremote 1.2.3.4 1194\n"))
        assertFalse(OvnFmt.authUserPass("client\ndev tun\nremote 1.2.3.4 1194\n"))
    }

    @Test
    fun `withoutCredentials drops proxy and login credentials but keeps the config`() {
        val config = """
            client
            remote 1.2.3.4 1194
            http-proxy proxy.example 8080 alice s3cret
            socks-proxy socks.example 1080 alice s3cret
            auth-user-pass /data/creds.txt
            <ca>
            CERT
            </ca>
        """.trimIndent()
        val cleaned = OvnFmt.withoutCredentials(config)
        assertFalse(cleaned.contains("s3cret"))
        assertFalse(cleaned.contains("alice"))
        assertFalse(cleaned.contains("/data/creds.txt"))
        assertTrue(cleaned.contains("http-proxy proxy.example 8080"))
        assertTrue(cleaned.contains("socks-proxy socks.example 1080"))
        assertTrue(cleaned.contains("auth-user-pass"))
        assertTrue(cleaned.contains("remote 1.2.3.4 1194"))
        assertTrue(cleaned.contains("CERT"))
    }
}
