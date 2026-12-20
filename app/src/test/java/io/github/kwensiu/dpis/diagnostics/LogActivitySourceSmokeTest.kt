package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM-unreachable UI/root wiring anchors; log behavior is tested through the domain APIs. */
class LogActivitySourceSmokeTest {
    @Test
    fun logPageUsesVirtualizedListForLargeLsposedLogs() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/LogContent.kt")
                .contains("LazyColumn("),
        )
    }

    @Test
    fun messageExpansionStateUsesEntryKeys() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/LogActivitySession.kt")
                .contains("expandedEntryKeys"),
        )
    }

    @Test
    fun lsposedLogsUseSharedRootProbeBeforeReadingFiles() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/LogActivitySession.kt")
                .contains("RootAccessProbe.cachedResult()"),
        )
    }

    @Test
    fun autoRefreshReadsLsposedLogsThroughTheSelectedPage() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/LogActivitySession.kt")
                .contains("selectedPage == Page.LSPOSED_RELATED"),
        )
    }

    @Test
    fun logExportUsesSystemFilePickerForDiagnosticZip() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/LogActivitySession.kt")
                .contains("Intent.ACTION_CREATE_DOCUMENT"),
        )
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
