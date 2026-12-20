package io.github.kwensiu.dpis.templates

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Locks the draft rules shared by template editor presentations. */
class TemplateEditorFormTest {
    @Test
    fun switchingViewportTargetRetainsBothDraftInputs() {
        val form = TemplateEditorForm.global(TemplateConfigValue.EMPTY)
        form.viewportInput = "125"

        form.switchViewportMode(ViewportTargetType.ABSOLUTE_DP)
        form.viewportInput = "411"
        form.switchViewportMode(ViewportTargetType.RELATIVE_SCALE)

        assertEquals("125", form.viewportInput)
        assertEquals("125", form.viewportScaleInput)
        assertEquals("411", form.viewportAbsoluteInput)
    }

    @Test
    fun resetRestoresPersistedDefaultWithoutDiscardingEditorIdentity() {
        val form = TemplateEditorForm.quick(
            QuickTemplateStore.QuickTemplate(
                "template-id", "Display", 1L, null, TemplateConfigValue.EMPTY,
            ),
            "unused-id",
        )
        form.viewportInput = "120"

        form.reset()

        assertEquals("template-id", form.templateId)
        assertFalse(form.newTemplate)
        assertFalse(form.isDirty)
        assertEquals(ViewportTargetType.RELATIVE_SCALE, form.viewportMode)
        assertEquals("", form.viewportInput)
    }

    @Test
    fun newQuickTemplateRequiresNameBeforeItCanSave() {
        val form = TemplateEditorForm.quick(null, "new-id")

        assertTrue(form.newTemplate)
        assertFalse(form.isNameValid())
        assertFalse(form.isValid)

        form.nameInput = "Template"
        assertTrue(form.isNameValid())
        assertTrue(form.isValid)
    }

    @Test
    fun invalidNumericDraftExposesFieldValidityWithoutChangingSaveRules() {
        val form = TemplateEditorForm.global(TemplateConfigValue.EMPTY)

        form.viewportInput = "not-a-number"
        assertFalse(form.isViewportInputValid())
        assertFalse(form.isValid)

        form.viewportInput = ""
        form.fontInput = "301"
        assertTrue(form.isViewportInputValid())
        assertFalse(form.isFontInputValid())
        assertFalse(form.isValid)
    }

    @Test
    fun emptySystemFontDraftIsValidAndStoredOffIsPresentedAsSystemMode() {
        val form = TemplateEditorForm.global(TemplateConfigValue.EMPTY)

        assertEquals(FontApplyMode.SYSTEM_EMULATION, form.fontMode)
        assertEquals("", form.fontInput)
        assertTrue(form.isValid)
    }

    @Test
    fun markSavedClearsDirtyBaselineAndAdoptsCreatedTemplateId() {
        val form = TemplateEditorForm.quick(null, "new-id")
        form.nameInput = "Template"
        form.viewportInput = "120"
        form.updateActiveViewportDraft()

        form.markSaved("generated-id")

        assertEquals("generated-id", form.templateId)
        assertFalse(form.newTemplate)
        assertFalse(form.isDirty)
    }

    @Test
    fun resetAfterSaveRestoresDefaultsAndBecomesDirty() {
        val form = TemplateEditorForm.global(TemplateConfigValue.EMPTY)
        form.viewportInput = "120"
        form.updateActiveViewportDraft()
        form.markSaved(null)

        form.viewportInput = "130"
        form.updateActiveViewportDraft()
        form.reset()

        assertTrue(form.isDirty)
        assertEquals(ViewportTargetType.RELATIVE_SCALE, form.viewportMode)
        assertEquals("", form.viewportInput)
        assertEquals("", form.viewportScaleInput)
        assertEquals("", form.viewportAbsoluteInput)
    }

    @Test
    fun restoredDraftRetainsItsOriginalDirtyBaseline() {
        val source = TemplateEditorForm.global(TemplateConfigValue.EMPTY)
        source.viewportInput = "125"
        source.updateActiveViewportDraft()

        val restored = TemplateEditorForm.restore(
            source.quickTemplate,
            source.templateId,
            source.newTemplate,
            source.nameInput,
            source.viewportInput,
            source.viewportMode,
            source.viewportApplyMode,
            source.viewportScaleInput,
            source.viewportAbsoluteInput,
            source.fontInput,
            source.fontMode,
            source.selectedTypefaceId,
            source.fontHookDomainsRaw,
            source.initialSignature(),
        )

        assertTrue(restored.isDirty)
        assertEquals("125", restored.viewportInput)
    }

    @Test
    fun retainedGlobalDraftRestoresBothViewportInputsAndRemainsDirty() {
        val form = TemplateEditorForm.global(TemplateConfigValue.EMPTY)
        form.applyDraft(
            TemplateEditorDraft(
                false,
                "",
                "411",
                ViewportTargetType.ABSOLUTE_DP,
                "system",
                "125",
                "411",
                "130",
                FontApplyMode.SYSTEM_EMULATION,
                null,
                null,
            ),
        )

        assertTrue(form.isDirty)
        assertEquals("411", form.viewportInput)
        assertEquals("125", form.viewportScaleInput)
        assertEquals("411", form.viewportAbsoluteInput)
        assertEquals("130", form.fontInput)
    }

    @Test
    fun retainedQuickDraftRestoresNewTemplateIdentityAndContent() {
        val form = TemplateEditorForm.quick(null, "new-id")
        form.applyDraft(
            TemplateEditorDraft(
                true,
                "Draft",
                "120",
                ViewportTargetType.RELATIVE_SCALE,
                "off",
                "120",
                "411",
                "",
                FontApplyMode.SYSTEM_EMULATION,
                null,
                null,
            ),
        )

        assertTrue(form.newTemplate)
        assertTrue(form.isDirty)
        assertEquals("Draft", form.nameInput)
        assertEquals("411", form.viewportAbsoluteInput)
    }
}
