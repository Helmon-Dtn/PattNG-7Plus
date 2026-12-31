package com.v2ray.ang.ui.main

import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.vm.applyOvnOrder
import com.v2ray.ang.vm.shownInMainList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MainListFilterTest {

    @Test
    fun `openvpn profiles are kept out of the main list`() {
        assertFalse(shownInMainList(EConfigType.OPENVPN))
    }

    @Test
    fun `other profiles stay in the main list`() {
        assertTrue(shownInMainList(EConfigType.VLESS))
        assertTrue(shownInMainList(EConfigType.VMESS))
        assertTrue(shownInMainList(EConfigType.TROJAN))
    }

    @Test
    fun `saved ovn order is applied and unknown profiles follow in stored order`() {
        val guids = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "a", "b", "d"), applyOvnOrder(guids, listOf("c", "a")))
        assertEquals(listOf("a", "b", "c", "d"), applyOvnOrder(guids, emptyList()))
    }
}
