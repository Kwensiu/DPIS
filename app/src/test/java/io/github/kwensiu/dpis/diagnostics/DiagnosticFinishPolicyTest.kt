package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticFinishPolicyTest {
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
