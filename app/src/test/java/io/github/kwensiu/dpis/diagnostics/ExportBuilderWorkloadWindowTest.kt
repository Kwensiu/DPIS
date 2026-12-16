package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the exported workload-window contract: the decision is always visible in `diagnostic.txt`,
 * while the separate `workload-window.txt` entry exists only for a window that belongs to the
 * exported capture.
 */
class ExportBuilderWorkloadWindowTest {
    @Test
    fun reportsUnavailableInsideDiagnosticTextWhenNoMarkerStreamExists() {
        val entries = export(markerStream = "")

        assertEquals(EXPECTED_ENTRIES, entries.keys)
        val section = section(entries.getValue(ExportBuilder.DIAGNOSTIC_ENTRY_NAME))
        assertTrue(section.contains("state=unavailable"))
        assertTrue(section.contains("reason=no_marker_stream"))
    }

    /**
     * The r356 package shipped an aborted attempt (start, then stop, never an end). Exporting it
     * as a window made an unrelated interval look like the analysed workload.
     */
    @Test
    fun keepsAnAbortedAttemptOutOfThePackage() {
        val entries = export(
            markerStream = markerStream(
                marker("workload_started", SESSION_START + 2_000L),
                marker("stop_requested", SESSION_START + 2_006L),
            ),
        )

        assertEquals(EXPECTED_ENTRIES, entries.keys)
        val section = section(entries.getValue(ExportBuilder.DIAGNOSTIC_ENTRY_NAME))
        assertTrue(section.contains("state=unavailable"))
        assertTrue(section.contains("reason=no_end_marker"))
    }

    @Test
    fun exportsAWindowThatBelongsToThisCaptureAsItsOwnEntry() {
        val entries = export(
            markerStream = markerStream(
                marker("workload_started", SESSION_START + 2_000L),
                marker("workload_ended", SESSION_START + 8_000L),
            ),
        )

        assertTrue(entries.containsKey(ExportBuilder.WORKLOAD_WINDOW_ENTRY_NAME))
        val entry = entries.getValue(ExportBuilder.WORKLOAD_WINDOW_ENTRY_NAME)
        assertTrue(entry.contains("state=available"))
        assertTrue(entry.contains("workloadWindowMs=6000"))
        assertTrue(
            section(entries.getValue(ExportBuilder.DIAGNOSTIC_ENTRY_NAME))
                .contains("state=available"),
        )
    }

    /** A package without a diagnostic result has no capture bounds, so it must not claim a state. */
    @Test
    fun omitsTheSectionWhenThereIsNoCaptureToValidateAgainst() {
        val entries = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder(markerStream = markerStream())
                .buildZip(null),
        )

        assertFalse(entries.getValue(ExportBuilder.DIAGNOSTIC_ENTRY_NAME).contains("[automation-workload]"))
        assertFalse(entries.containsKey(ExportBuilder.WORKLOAD_WINDOW_ENTRY_NAME))
    }

    private fun export(markerStream: String): Map<String, String> =
        ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder(markerStream = markerStream)
                .buildZip(ExportBuilderFixtures.result()),
        )

    private fun section(diagnostic: String): String {
        val start = diagnostic.indexOf("[automation-workload]")
        if (start < 0) return ""
        val end = diagnostic.indexOf("\n[", start + 1)
        return if (end < 0) diagnostic.substring(start) else diagnostic.substring(start, end)
    }

    private fun marker(state: String, epochMillis: Long): String = buildString {
        appendLine("state=$state")
        appendLine("sessionId=$SESSION_ID")
        appendLine("emittedElapsedMs=${epochMillis - BOOT_EPOCH_OFFSET_MS}")
        appendLine("emittedEpochMs=$epochMillis")
        appendLine("experimentLabel=export-contract-test")
    }

    private fun markerStream(vararg blocks: String): String = blocks.joinToString("\n")

    private companion object {
        const val SESSION_ID = "857cc4d5-4a77-41d8-9515-30f69e7f8141"
        const val BOOT_EPOCH_OFFSET_MS = 1_782_059_000_000L
        val SESSION_START = ExportBuilderFixtures.sessionStart
        val EXPECTED_ENTRIES = setOf(
            "diagnostic.txt",
            "timeline.tsv",
            "module-effects.tsv",
            "dpis-log.txt",
            "lsposed-log.txt",
        )
    }
}
