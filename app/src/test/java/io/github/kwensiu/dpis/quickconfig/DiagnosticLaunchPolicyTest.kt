package io.github.kwensiu.dpis.quickconfig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLaunchPolicyTest {
    @Test
    fun runtimeSyncFailureIsReportedWithoutLaunchingTarget() {
        var launches = 0
        var reportedError: String? = null

        val launched = DiagnosticLaunchPolicy.launchAfterRuntimeSync(
            syncRuntime = { "Runtime properties could not be synchronized." },
            launch = {
                launches++
                true
            },
            onSyncFailure = { reportedError = it },
        )

        assertFalse(launched)
        assertEquals(0, launches)
        assertEquals("Runtime properties could not be synchronized.", reportedError)
    }

    @Test
    fun successfulRuntimeSyncDelegatesLaunchResult() {
        var launches = 0

        val launched = DiagnosticLaunchPolicy.launchAfterRuntimeSync(
            syncRuntime = { null },
            launch = {
                launches++
                false
            },
            onSyncFailure = { error -> error("Unexpected sync failure: $error") },
        )

        assertFalse(launched)
        assertEquals(1, launches)
    }
}
