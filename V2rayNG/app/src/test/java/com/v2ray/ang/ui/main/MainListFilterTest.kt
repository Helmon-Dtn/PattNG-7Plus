package com.v2ray.ang.ui.main

import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.vm.shownInMainList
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
}
