package com.monicapass.kmp.ui.secondary

import kotlin.test.Test
import kotlin.test.assertEquals

class EpochDateFormatterTest {
    @Test
    fun formatsUtcCalendarDate() {
        assertEquals("1970-01-01", formatEpochDate(1L))
        assertEquals("2024-02-29", formatEpochDate(1_709_164_800_000L))
        assertEquals("2026-07-22", formatEpochDate(1_784_678_400_000L))
    }

    @Test
    fun emptyTimestampHasNoMisleadingDate() {
        assertEquals("", formatEpochDate(0L))
    }
}
