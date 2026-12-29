package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpeedDisplayPolicyTest {

    @Test
    fun activeConnectionPollsAtTheActiveInterval() {
        assertEquals(3_000L, SpeedDisplayPolicy.nextPollDelayMs(0))
        assertEquals(3_000L, SpeedDisplayPolicy.nextPollDelayMs(1))
        assertEquals(3_000L, SpeedDisplayPolicy.nextPollDelayMs(2))
    }

    @Test
    fun idleConnectionBacksOffAfterTheIdleThreshold() {
        assertEquals(20_000L, SpeedDisplayPolicy.nextPollDelayMs(3))
        assertEquals(20_000L, SpeedDisplayPolicy.nextPollDelayMs(10))
        assertEquals(20_000L, SpeedDisplayPolicy.nextPollDelayMs(Int.MAX_VALUE))
    }

    @Test
    fun untouchedTextAndIconSkipTheRefresh() {
        assertFalse(SpeedDisplayPolicy.shouldRefreshBanner("same", "same", 1, 1))
        assertFalse(SpeedDisplayPolicy.shouldRefreshBanner(null, null, 1, 1))
    }

    @Test
    fun changedTextRefreshesEvenWithTheSameIcon() {
        assertTrue(SpeedDisplayPolicy.shouldRefreshBanner("old", "new", 1, 1))
        assertTrue(SpeedDisplayPolicy.shouldRefreshBanner(null, "new", 1, 1))
        assertTrue(SpeedDisplayPolicy.shouldRefreshBanner("old", null, 1, 1))
    }

    @Test
    fun changedIconRefreshesEvenWithTheSameText() {
        assertTrue(SpeedDisplayPolicy.shouldRefreshBanner("same", "same", 1, 2))
    }
}
