package com.v2ray.ang.fmt

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OvnImportTest {

    private val config = "client\ndev tun\nremote 203.0.113.1 1194\n"

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `only ovpn names are accepted regardless of case`() {
        assertTrue(OvnImport.isOvnName("server.ovpn"))
        assertTrue(OvnImport.isOvnName("SERVER.OVPN"))
        assertFalse(OvnImport.isOvnName("server.txt"))
        assertFalse(OvnImport.isOvnName("server.zip"))
        assertFalse(OvnImport.isOvnName("server.ovpn.txt"))
        assertFalse(OvnImport.isOvnName(null))
    }

    @Test
    fun `a single import needs an ovpn name and a valid configuration`() {
        assertEquals(config, OvnImport.acceptOvn("server.ovpn", config))
        assertNull(OvnImport.acceptOvn("server.txt", config))
        assertNull(OvnImport.acceptOvn("server.ovpn", "not a configuration"))
        assertNull(OvnImport.acceptOvn("server.ovpn", "  "))
    }

    @Test
    fun `a zip of ovpn configurations imports all of them`() {
        val zip = zipOf(
            "first.ovpn" to "remote 203.0.113.1 1194\n",
            "folder/second.OVPN" to "remote 203.0.113.2 443\n",
        )
        val configs = OvnImport.readZip(ByteArrayInputStream(zip))
        assertEquals(listOf("first", "second"), configs?.map { it.name })
        assertEquals("remote 203.0.113.1 1194\n", configs?.get(0)?.content)
    }

    @Test
    fun `a zip containing anything besides ovpn configurations imports nothing`() {
        val zip = zipOf(
            "server.ovpn" to config,
            "readme.txt" to "hello",
        )
        assertNull(OvnImport.readZip(ByteArrayInputStream(zip)))
    }

    @Test
    fun `a zip with an invalid ovpn entry imports nothing`() {
        val zip = zipOf(
            "server.ovpn" to config,
            "broken.ovpn" to "no remote here",
        )
        assertNull(OvnImport.readZip(ByteArrayInputStream(zip)))
    }

    @Test
    fun `an empty zip or a non-zip imports nothing`() {
        assertNull(OvnImport.readZip(ByteArrayInputStream(zipOf())))
        assertNull(OvnImport.readZip(ByteArrayInputStream(config.toByteArray(Charsets.UTF_8))))
    }

    @Test
    fun `folder entries are structural and do not reject a zip`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("configs/"))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("configs/server.ovpn"))
            zip.write(config.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val configs = OvnImport.readZip(ByteArrayInputStream(out.toByteArray()))
        assertEquals(listOf("server"), configs?.map { it.name })
    }
}
