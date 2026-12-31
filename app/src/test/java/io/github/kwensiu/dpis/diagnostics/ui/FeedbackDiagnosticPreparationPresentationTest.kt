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

    @Test
    fun resettingReadyResultClearsItsFileActionsWithoutLosingRecordingSettings() {
        val presentation = presentation(DiagnosticPhase.PREPARING) { false }
        presentation.setPerfettoEnabled(true)
        presentation.showReady(
            "result.zip",
            "/cache/shared/result.zip",
            "12 KB",
            listOf(FeedbackDiagnosticPreparationPresentation.OutputEntry("diagnostic.txt", "10 KB")),
        )

        presentation.resetForRestart()

        val state = presentation.state
        assertEquals(DiagnosticPhase.PREPARING, state.phase)
        assertTrue(state.packageFileName.isEmpty())
        assertTrue(state.packagePath.isEmpty())
        assertTrue(state.packageMetadata.isEmpty())
        assertTrue(state.outputEntries.isEmpty())
        assertTrue(state.perfettoEnabled)
        assertTrue(state.startEnabled)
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
        onOpenCacheManagement = {},
    )
}
