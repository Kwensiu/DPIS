package io.github.kwensiu.dpis.settings.ui

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class CacheManagementFormattingTest {
    @Test
    fun cacheUsageKeepsCompactUnitsForSmallTotals() {
        assertEquals("0 B", formatBytesForUi(0, Locale.US))
        assertEquals("512 B", formatBytesForUi(512, Locale.US))
        assertEquals("1.0 KB", formatBytesForUi(1024, Locale.US))
        assertEquals("1.5 KB", formatBytesForUi(1536, Locale.US))
        assertEquals("1.0 MB", formatBytesForUi(1024 * 1024L, Locale.US))
    }

    @Test
    fun usesSelectedLocaleForCacheSizeDecimals() {
        val bytes = 1536L * 1024

        assertEquals("1.5 MB", formatBytesForUi(bytes, Locale.US))
        assertEquals("1,5 MB", formatBytesForUi(bytes, Locale.forLanguageTag("ru")))
    }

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
