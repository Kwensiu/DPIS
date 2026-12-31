package io.github.kwensiu.dpis.settings.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CacheManagementFormattingTest {
    @Test
    fun formatsRecordingDurationAtUnitBoundaries() {
        assertEquals("3s", formatCachedRecordingDuration(3))
        assertEquals("59s", formatCachedRecordingDuration(59))
        assertEquals("1m", formatCachedRecordingDuration(60))
        assertEquals("59m", formatCachedRecordingDuration(3_599))
        assertEquals("1h", formatCachedRecordingDuration(3_600))
    }

    @Test
    fun clampsNegativeRecordingDurationToZeroSeconds() {
        assertEquals("0s", formatCachedRecordingDuration(-1))
    }
}
