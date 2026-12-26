package io.github.kwensiu.dpis.diagnostics.ui

import io.github.kwensiu.dpis.diagnostics.DiagnosticPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackDiagnosticPreparationPresentationTest {
    @Test
    fun acceptedStopImmediatelyMovesToPackagingAndIgnoresRepeatedStop() {
        var stopCalls = 0
        val presentation = presentation(DiagnosticPhase.CAPTURING) {
            stopCalls++
            true
        }

        assertTrue(presentation.stop())
        assertEquals(DiagnosticPhase.PACKAGING, presentation.state.phase)
        assertFalse(presentation.stop())
        assertEquals(1, stopCalls)
    }

    @Test
    fun rejectedStopKeepsCaptureVisible() {
        val presentation = presentation(DiagnosticPhase.CAPTURING) { false }

        assertFalse(presentation.stop())
        assertEquals(DiagnosticPhase.CAPTURING, presentation.state.phase)
    }

    private fun presentation(
        phase: DiagnosticPhase,
        onStop: () -> Boolean,
    ): FeedbackDiagnosticPreparationPresentation = FeedbackDiagnosticPreparationPresentation(
        initialState = FeedbackDiagnosticPreparationPresentation.State(
            appLabel = "Example",
            packageName = "com.example.app",
            appIcon = null,
            versionName = "1.0",
            rootStatus = "",
            logStatus = "",
            lsposedStatus = "",
            lsposedAvailabilityCode = 0,
            lsposedExplanation = "",
            startEnabled = true,
            phase = phase,
        ),
        onBack = {},
        onStart = {},
        onStop = onStop,
        onSave = {},
        onShare = {},
        onRefreshRootPermission = {},
        onRefreshLsposedAvailability = {},
        onExplainLsposedUnavailable = {},
        onCopyPackagePath = {},
        onRestartAppChanged = {},
        onBackToStopChanged = {},
        onDurationEnabledChanged = {},
        onDurationSecondsChanged = {},
    )
}
