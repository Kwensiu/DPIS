package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Protects the diagnostic store ownership and production resolver wiring. */
class LogGateSourceSmokeTest {
    @Test
    fun factoryDoesNotDependOnApplicationAndEnableUsesTestedResolverSeam() {
        val factory = read("src/main/java/io/github/kwensiu/dpis/runtime/ConfigStoreFactory.kt")
        val gate = read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/LogGate.kt")

        assertFalse(factory.contains("DpisApplication"))
        val enable = gate.substringAfter("fun enable").substringBefore("internal fun enableWithStoreResolver")
        assertTrue(Regex("""enableWithStoreResolver\s*\(""").containsMatchIn(enable))
        assertTrue(gate.contains("resolveStore = { DpisApplication.getActiveHookConfigStore(activity) }"))
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
