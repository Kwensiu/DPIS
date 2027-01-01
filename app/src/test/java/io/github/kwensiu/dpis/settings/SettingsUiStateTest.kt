package io.github.kwensiu.dpis.settings

import io.github.kwensiu.dpis.settings.SettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsUiStateTest {
    @Test
    fun coalescesMissingLabelsAndLeavesImportIdle() {
        val state = SettingsUiState(
            true,
            false,
            false,
            true,
            false,
            false,
            100,
            null,
            null,
        )
        assertEquals("", state.languageLabel)
        assertNull(state.pendingImportUri)
    }

    @Test
    fun preservesProvidedLabels() {
        val state = SettingsUiState(
            true,
            true,
            true,
            true,
            true,
            true,
            90,
            "English",
            null,
        )
        assertEquals("English", state.languageLabel)
        assertNull(state.pendingImportUri)
    }
}
