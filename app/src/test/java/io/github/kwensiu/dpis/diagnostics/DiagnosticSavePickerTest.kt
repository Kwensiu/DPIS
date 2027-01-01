package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticSavePickerTest {
    @Test
    fun failedLaunchLeavesNoFileNameToRestoreOrSave() {
        val picker = DiagnosticSavePicker<String>(42) { false }

        picker.launch("failed.zip")

        assertNull(picker.pending)
        assertTrue(picker.handleResult(42) { assertNull(it) })
    }

    @Test
    fun retryAfterFailureSavesOnlyTheNewSelectionOnce() {
        val picker = DiagnosticSavePicker<String>(42) { it == "retry.zip" }

        picker.launch("failed.zip")
        picker.launch("retry.zip")

        val saved = mutableListOf<String>()
        repeat(2) {
            picker.handleResult(42) { fileName -> if (fileName != null) saved.add(fileName) }
        }
        assertEquals(listOf("retry.zip"), saved)
        assertNull(picker.pending)
    }

    @Test
    fun restoredSelectionSurvivesUnrelatedResultsUntilThePickerReturns() {
        val picker = DiagnosticSavePicker<String>(42) { true }
        picker.launch("selected.zip")
        val restored = DiagnosticSavePicker(42, picker.pending) { error("Restoring must not reopen the picker") }

        assertFalse(restored.handleResult(43) { error("Unrelated request") })
        assertTrue(restored.handleResult(42) { assertEquals("selected.zip", it) })
        assertNull(restored.pending)
    }

    @Test
    fun twoRecreationsAndAnotherSaveCannotReplaceTheOutstandingSelection() {
        val launches = mutableListOf<String>()
        val launch: (String) -> Boolean = { launches.add(it) }
        val original = DiagnosticSavePicker(42, launchPicker = launch)
        original.launch("first.zip")
        val replacement = DiagnosticSavePicker(42, original.pending, launch)
        val restored = DiagnosticSavePicker(42, replacement.pending, launch)

        restored.launch("second.zip")

        assertEquals(listOf("first.zip"), launches)
        assertTrue(restored.handleResult(42) { assertEquals("first.zip", it) })
        assertNull(restored.pending)
    }

    @Test
    fun cancellingARestoredPickerAllowsANewSelectionImmediately() {
        val launches = mutableListOf<String>()
        val restored = DiagnosticSavePicker(42, "cancelled.zip") { launches.add(it) }

        assertTrue(restored.handleResult(42) {})
        assertNull(restored.pending)
        restored.launch("retry.zip")

        assertEquals(listOf("retry.zip"), launches)
        assertTrue(restored.handleResult(42) { assertEquals("retry.zip", it) })
        assertNull(restored.pending)
    }
}
