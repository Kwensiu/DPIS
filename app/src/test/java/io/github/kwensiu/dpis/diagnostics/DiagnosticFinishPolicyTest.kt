package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticFinishPolicyTest {
    @Test
    fun openingHistoryAndReturningToMainNeverBackgroundsDpis() {
        val visibility = DiagnosticActivityVisibility<String>()
        visibility.onStarted("main")
        visibility.onStarted("history")
        assertFalse(visibility.onStopped("main", changingConfigurations = false))
        visibility.onStarted("main")
        assertFalse(visibility.onStopped("history", changingConfigurations = false))

        assertTrue(visibility.onStopped("main", changingConfigurations = false))
    }

    @Test
    fun leavingFromHistoryCountsAsDepartureButRotatingItDoesNot() {
        val visibility = DiagnosticActivityVisibility<String>()
        visibility.onStarted("main")
        visibility.onStarted("history")
        assertFalse(visibility.onStopped("main", changingConfigurations = false))
        assertFalse(visibility.onStopped("history", changingConfigurations = true))
        visibility.onStarted("new history")

        assertTrue(visibility.onStopped("new history", changingConfigurations = false))
    }

    @Test
    fun finishesOnlyAfterCaptureHasStartedWhenDpisResumes() {
        assertTrue(
            DiagnosticFinishPolicy.canFinishAfterDpisResume(
                running = true,
                captureStarted = true,
                finishing = false,
            )
        )
        assertFalse(
            DiagnosticFinishPolicy.canFinishAfterDpisResume(
                running = false,
                captureStarted = true,
                finishing = false,
            )
        )
        assertFalse(
            DiagnosticFinishPolicy.canFinishAfterDpisResume(
                running = true,
                captureStarted = false,
                finishing = false,
            )
        )
        assertFalse(
            DiagnosticFinishPolicy.canFinishAfterDpisResume(
                running = true,
                captureStarted = true,
                finishing = true,
            )
        )
    }

    @Test
    fun manualFinishModeDoesNotFinishWhenDpisResumes() {
        assertFalse(
            DiagnosticFinishPolicy.canFinishAfterDpisResume(
                running = true,
                captureStarted = true,
                finishing = false,
                finishMode = DiagnosticFinishMode.MANUAL,
            )
        )
    }
}
