package io.github.kwensiu.dpis.appconfig

import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigEditorDraftTest {
    @Test
    fun immediateDpisStateSurvivesSubsequentFieldEdits() {
        val draft = draft().withDpisEnabled(true).withFontInput("125")

        assertTrue(draft.dpisEnabled)
        assertEquals("125", draft.fontInput)
    }

    @Test
    fun immediateScopeStateSurvivesAdvancedConfigEdits() {
        val draft = draft().withScopeSelected(true).withAdvancedConfig(
            "serif",
            "resources_font",
            ViewportApplyMode.COMPAT,
            false,
            false,
        )

        assertTrue(draft.scopeSelected)
        assertEquals("serif", draft.selectedTypefaceId)
        assertEquals(ViewportApplyMode.COMPAT, draft.viewportApplyMode)
    }

    @Test
    fun resetKeepsImmediateStateWhileClearingPersistedConfigDraft() {
        val cleared = draft().withDpisEnabled(true).withScopeSelected(true).cleared()

        assertTrue(cleared.dpisEnabled)
        assertTrue(cleared.scopeSelected)
        assertEquals("", cleared.viewportInputFor(ViewportTargetType.RELATIVE_SCALE))
        assertEquals("", cleared.fontInput)
        assertEquals(FontApplyMode.SYSTEM_EMULATION, cleared.fontMode)
        assertEquals(ViewportApplyMode.OFF, cleared.viewportApplyMode)
        assertTrue(cleared.fontHookDomainsResetRequested)
        assertTrue(cleared.viewportApplyModeResetRequested)
    }

    @Test
    fun fontHookDomainsAreEditableOnlyForFieldRewriteMode() {
        assertTrue(draft().withFontMode(FontApplyMode.FIELD_REWRITE).fontHookDomainsEditable())
        assertFalse(draft().withFontMode(FontApplyMode.SYSTEM_EMULATION).fontHookDomainsEditable())
    }

    @Test
    fun viewportModeSwitchRetainsIndependentScaleAndAbsoluteInputs() {
        val draft = draft()
            .withViewportInput(ViewportTargetType.RELATIVE_SCALE, "125")
            .withViewportMode(ViewportTargetType.ABSOLUTE_DP)
            .withViewportInput(ViewportTargetType.ABSOLUTE_DP, "720")
            .withViewportMode(ViewportTargetType.RELATIVE_SCALE)

        assertEquals("125", draft.viewportInputFor(ViewportTargetType.RELATIVE_SCALE))
        assertEquals("720", draft.viewportInputFor(ViewportTargetType.ABSOLUTE_DP))
    }

    @Test
    fun fontModeSwitchDoesNotDiscardFontInput() {
        val draft = draft()
            .withFontInput("135")
            .withFontMode(FontApplyMode.FIELD_REWRITE)
            .withFontMode(FontApplyMode.SYSTEM_EMULATION)

        assertEquals("135", draft.fontInput)
        assertEquals(FontApplyMode.SYSTEM_EMULATION, draft.fontMode)
    }

    @Test
    fun automaticHookDomainsRemainExplicitAfterAdvancedConfigUpdate() {
        val automatic = draft().withAdvancedConfig(null, "", ViewportApplyMode.AUTO, true, false)
        val updated = automatic.withAdvancedConfig(
            automatic.selectedTypefaceId,
            automatic.draftFontHookDomainsRaw,
            ViewportApplyMode.COMPAT,
            automatic.fontHookDomainsResetRequested,
            false,
        )

        assertEquals("", updated.draftFontHookDomainsRaw)
        assertTrue(updated.fontHookDomainsResetRequested)
        assertEquals(ViewportApplyMode.COMPAT, updated.viewportApplyMode)
    }

    private fun draft() = EditorDraft(
        "com.example.target",
        "100",
        "100",
        "600",
        ViewportTargetType.RELATIVE_SCALE,
        "100",
        FontApplyMode.SYSTEM_EMULATION,
        null,
        null,
        ViewportApplyMode.AUTO,
        false,
        false,
        "",
        false,
        false,
    )
}
