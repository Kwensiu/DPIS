package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Protects the diagnostic store ownership and production resolver wiring. */
class LogGateSourceSmokeTest {
    @Test
    fun logGateDelegatesRuntimePublishingToDiagnosticsUseCase() {
        val factory = read("src/main/java/io/github/kwensiu/dpis/runtime/ConfigStoreFactory.kt")
        val gate = read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/LogGate.kt")
        val enablement = read("src/main/java/io/github/kwensiu/dpis/diagnostics/DiagnosticLogEnablement.kt")

        assertFalse(factory.contains("DpisApplication"))
        assertTrue(gate.contains("DiagnosticLogEnablement.enable("))
        assertFalse(gate.contains("RuntimeDebugPropertySyncer"))
        assertFalse(gate.contains("RuntimeConfigDelivery"))
        assertTrue(gate.contains("resolveStore = { DpisApplication.getActiveHookConfigStore(activity) }"))
        assertTrue(enablement.contains("RuntimeDebugPropertySyncer.publishAsync(true, overlayEnabled)"))
        assertTrue(enablement.contains("RuntimeConfigDelivery::publishLocalSnapshotAfterSave"))
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
