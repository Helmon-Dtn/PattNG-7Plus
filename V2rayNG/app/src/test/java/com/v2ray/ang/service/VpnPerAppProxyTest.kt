package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VpnPerAppProxyTest {

    private val self = "com.patterniha.pattng"

    @Test
    fun offDisallowsOnlyTheAppItselfWhenRequested() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = false, bypassApps = false, selected = setOf("a", "b"),
            excludeSelfWhenOff = true,
        )
        assertEquals(listOf(self), rules.disallowed)
        assertEquals(emptyList<String>(), rules.allowed)
    }

    @Test
    fun offDoesNotDisallowTheAppItselfWhenItMustRideTheTun() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = false, bypassApps = false, selected = setOf("a", "b"),
            excludeSelfWhenOff = false,
        )
        assertEquals(emptyList<String>(), rules.disallowed)
        assertEquals(emptyList<String>(), rules.allowed)
    }

    @Test
    fun enabledWithoutSelectionFallsBackToSelfWhenRequested() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = true, bypassApps = false, selected = null,
            excludeSelfWhenOff = true,
        )
        assertEquals(listOf(self), rules.disallowed)
        assertEquals(emptyList<String>(), rules.allowed)
    }

    @Test
    fun bypassModeKeepsTheSelectedAndTheAppDirect() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = true, bypassApps = true, selected = setOf("a", "b"),
            excludeSelfWhenOff = false,
        )
        assertEquals(setOf(self, "a", "b"), rules.disallowed.toSet())
        assertEquals(emptyList<String>(), rules.allowed)
    }

    @Test
    fun proxyModeRoutesOnlyTheSelected() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = true, bypassApps = false, selected = setOf("a", "b"),
            excludeSelfWhenOff = false,
        )
        assertEquals(emptyList<String>(), rules.disallowed)
        assertEquals(setOf("a", "b"), rules.allowed.toSet())
    }

    @Test
    fun proxyModeDropsTheAppItselfFromTheTun() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = true, bypassApps = false, selected = setOf("a", self),
            excludeSelfWhenOff = false,
        )
        assertEquals(emptyList<String>(), rules.disallowed)
        assertEquals(listOf("a"), rules.allowed)
    }

    @Test
    fun offKeepsTheAppItselfOnTheTunWhenItMustRideTheTun() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = false, bypassApps = false, selected = setOf("a", "b"),
            excludeSelfWhenOff = true, keepSelfOnTunAlways = true,
        )
        assertEquals(emptyList<String>(), rules.disallowed)
        assertEquals(emptyList<String>(), rules.allowed)
    }

    @Test
    fun enabledWithoutSelectionKeepsTheAppItselfOnTheTunWhenItMustRideTheTun() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = true, bypassApps = false, selected = null,
            excludeSelfWhenOff = true, keepSelfOnTunAlways = true,
        )
        assertEquals(emptyList<String>(), rules.disallowed)
        assertEquals(emptyList<String>(), rules.allowed)
    }

    @Test
    fun bypassModeKeepsTheAppItselfOnTheTunWhenItMustRideTheTun() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = true, bypassApps = true, selected = setOf("a", "b"),
            excludeSelfWhenOff = true, keepSelfOnTunAlways = true,
        )
        assertEquals(setOf("a", "b"), rules.disallowed.toSet())
        assertEquals(emptyList<String>(), rules.allowed)
    }

    @Test
    fun proxyModeRoutesTheSelectedAndTheAppItselfWhenItMustRideTheTun() {
        val rules = vpnPerAppRules(
            self, perAppEnabled = true, bypassApps = false, selected = setOf("a", "b"),
            excludeSelfWhenOff = true, keepSelfOnTunAlways = true,
        )
        assertEquals(emptyList<String>(), rules.disallowed)
        assertEquals(setOf(self, "a", "b"), rules.allowed.toSet())
    }
}
