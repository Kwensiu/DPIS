package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticCapturePlanTest {
    @Test
    fun keepsTheCaptureWhenThePerfettoToggleIsOff() {
        // The toggle defaults to off, so a disabled trace must not reject the session.
        assertEquals(
            0L,
            DiagnosticCapturePlan.perfettoDurationMs(
                perfettoEnabled = false,
                durationEnabled = true,
                durationSeconds = 60,
                defaultDurationMs = 40_000L,
            )
        )
    }

    @Test
    fun usesTheSelectedDurationWhenBothTogglesAreOn() {
        assertEquals(
            60_000L,
            DiagnosticCapturePlan.perfettoDurationMs(
                perfettoEnabled = true,
                durationEnabled = true,
                durationSeconds = 60,
                defaultDurationMs = 40_000L,
            )
        )
    }

    @Test
    fun fallsBackToTheDefaultTraceDurationWithoutATimer() {
        assertEquals(
            40_000L,
            DiagnosticCapturePlan.perfettoDurationMs(
                perfettoEnabled = true,
                durationEnabled = false,
                durationSeconds = 60,
                defaultDurationMs = 40_000L,
            )
        )
    }

    @Test
    fun ignoresAPerfettoDurationBelowOneSecond() {
        // PerfettoTrace.config coerces anything below 1s, so never hand it a zero-length trace
        // for a duration the user explicitly enabled.
        assertEquals(
            1_000L,
            DiagnosticCapturePlan.perfettoDurationMs(
                perfettoEnabled = true,
                durationEnabled = true,
                durationSeconds = 0,
                defaultDurationMs = 40_000L,
            )
        )
    }
}
