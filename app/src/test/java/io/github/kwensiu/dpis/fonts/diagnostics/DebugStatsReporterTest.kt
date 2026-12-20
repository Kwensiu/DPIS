package io.github.kwensiu.dpis.fonts.diagnostics

import io.github.kwensiu.dpis.diagnostics.DpisLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Verifies that disabled diagnostics skip event state and chain work. */
class DebugStatsReporterTest {
    private var savedLoggingEnabled = false

    @Before
    fun setUp() {
        savedLoggingEnabled = DpisLog.isLoggingEnabled()
        DpisLog.setLoggingEnabled(false)
        DebugStatsReporter.resetForTest()
    }

    @After
    fun tearDown() {
        DpisLog.setLoggingEnabled(savedLoggingEnabled)
        DebugStatsReporter.resetForTest()
    }

    @Test
    fun loggingOffRecordUnitDoesNotCountEvents() {
        DebugStatsReporter.recordUnit(0, "android.widget.TextView", null)

        assertEquals(0, DebugStatsReporter.debugTotalEvents())
    }

    @Test
    fun loggingOffRecordDoesNotCountEvents() {
        DebugStatsReporter.record("text-size-float", "android.widget.TextView", null)

        assertEquals(0, DebugStatsReporter.debugTotalEvents())
    }

    @Test
    fun loggingOffNullAndEmptyInputsAreCheap() {
        DebugStatsReporter.record(null, null, null)
        DebugStatsReporter.record("", "", null)
        DebugStatsReporter.recordUnit(2, null, null)

        assertEquals(0, DebugStatsReporter.debugTotalEvents())
    }

    @Test
    fun loggingOnRecordUnitCountsAsUnitChain() {
        DpisLog.setLoggingEnabled(true)
        DebugStatsReporter.recordUnit(0, "android.widget.TextView", null)

        assertEquals(1, DebugStatsReporter.debugTotalEvents())
    }

    @Test
    fun loggingOnRecordCountsEvent() {
        DpisLog.setLoggingEnabled(true)
        DebugStatsReporter.record("text-size-float", "android.widget.TextView", null)

        assertEquals(1, DebugStatsReporter.debugTotalEvents())
    }

    @Test
    fun loggingOnEmptyChainIsSkippedEvenWhenEnabled() {
        DpisLog.setLoggingEnabled(true)
        DebugStatsReporter.record("", "android.widget.TextView", null)
        DebugStatsReporter.record(null, "android.widget.TextView", null)

        assertEquals(0, DebugStatsReporter.debugTotalEvents())
    }

    @Test
    fun loggingOnRecordUnitWithNullViewClassCountsAsUnknown() {
        DpisLog.setLoggingEnabled(true)
        DebugStatsReporter.recordUnit(1, null, null)

        assertEquals(1, DebugStatsReporter.debugTotalEvents())
    }
}
