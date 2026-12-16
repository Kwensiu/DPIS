package io.github.kwensiu.dpis.templates

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTemplateSaveHandlerTest {
    private val handler = QuickTemplateSaveHandler()

    @Test
    fun createsTemplateWithValidatedConfigValues() {
        val store = QuickTemplateStore(FakePrefs())
        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_a", "  Compact  ", "411", ViewportTargetType.ABSOLUTE_DP,
                ViewportApplyMode.COMPAT, "115", FontApplyMode.FIELD_REWRITE, "font_a",
                "resources_font,paint_text",
            ),
        )

        assertTrue(result.success)
        assertEquals(R.string.quick_template_save_success, result.messageResId)
        val template = checkNotNull(store.read("template_a"))
        assertEquals("Compact", template.name)
        assertEquals(ViewportTargetSpec.absoluteDp(411), TemplateConfigValueAdapters.toViewportTargetSpec(template.configValue))
        assertEquals(ViewportApplyMode.COMPAT, template.configValue.viewportApplyMode)
        assertEquals(115, template.configValue.fontScalePercent)
        assertEquals(FontApplyMode.FIELD_REWRITE, template.configValue.fontApplyMode)
        assertEquals("font_a", template.configValue.typefaceId)
        assertEquals("resources_font,paint_text", template.configValue.fontHookDomainsRaw)
    }

    @Test
    fun updatePreservesExistingSelectedPackages() {
        val store = QuickTemplateStore(FakePrefs())
        assertTrue(
            store.save(
                QuickTemplateStore.QuickTemplate(
                    "template_a",
                    "Old",
                    1000L,
                    linkedSetOf<String?>("com.example.one", "com.example.two"),
                    TemplateConfigValueAdapters.fromViewportTargetSpec(
                        ViewportTargetSpec.absoluteDp(360),
                        ViewportApplyMode.AUTO,
                        null,
                        FontApplyMode.OFF,
                        null,
                        null,
                    ),
                ),
            ),
        )

        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_a", "New", "90", ViewportTargetType.RELATIVE_SCALE,
                ViewportApplyMode.AUTO, "", FontApplyMode.SYSTEM_EMULATION, null,
                "resources_font",
            ),
        )

        assertTrue(result.success)
        val template = checkNotNull(store.read("template_a"))
        assertEquals("New", template.name)
        assertEquals(ViewportTargetSpec.relativeScale(90000), TemplateConfigValueAdapters.toViewportTargetSpec(template.configValue))
        assertEquals(setOf("com.example.one", "com.example.two"), template.selectedPackages)
    }

    @Test
    fun emptyInputsPreserveModeIntentWithoutRuntimeValues() {
        val store = QuickTemplateStore(FakePrefs())
        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_modes", "Modes", "", ViewportTargetType.ABSOLUTE_DP,
                ViewportApplyMode.COMPAT, "", FontApplyMode.FIELD_REWRITE, null, null,
            ),
        )

        assertTrue(result.success)
        val template = checkNotNull(store.read("template_modes"))
        assertFalse(TemplateConfigValueAdapters.toViewportTargetSpec(template.configValue).isEnabled())
        assertEquals(ViewportTargetType.ABSOLUTE_DP, template.configValue.viewportTargetType)
        assertEquals(ViewportApplyMode.COMPAT, template.configValue.viewportApplyMode)
        assertNull(template.configValue.fontScalePercent)
        assertEquals(FontApplyMode.FIELD_REWRITE, template.configValue.fontApplyMode)
    }

    @Test
    fun viewportApplyStrategyWithoutValueStillCreatesCustomTemplateValue() {
        val store = QuickTemplateStore(FakePrefs())
        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_viewport_strategy", "Viewport strategy", "",
                ViewportTargetType.RELATIVE_SCALE, ViewportApplyMode.SYSTEM, "",
                FontApplyMode.SYSTEM_EMULATION, null, null,
            ),
        )

        assertTrue(result.success)
        val template = checkNotNull(store.read("template_viewport_strategy"))
        assertFalse(TemplateConfigValueAdapters.toViewportTargetSpec(template.configValue).isEnabled())
        assertEquals(ViewportTargetType.OFF, template.configValue.viewportTargetType)
        assertEquals(ViewportApplyMode.SYSTEM, template.configValue.viewportApplyMode)
        assertEquals(FontApplyMode.OFF, template.configValue.fontApplyMode)
        assertTrue(template.configValue.hasAnyValue())
    }

    @Test
    fun defaultEditorSelectionsDoNotCreateCustomTemplateValues() {
        val store = QuickTemplateStore(FakePrefs())
        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_default", "Default", "", ViewportTargetType.RELATIVE_SCALE,
                ViewportApplyMode.OFF, "", FontApplyMode.SYSTEM_EMULATION, null, null,
            ),
        )

        assertTrue(result.success)
        val template = checkNotNull(store.read("template_default"))
        assertEquals(TemplateConfigValue.EMPTY, template.configValue)
        assertFalse(template.configValue.hasAnyValue())
    }

    @Test
    fun autoViewportStrategyDoesNotCreateCustomTemplateValue() {
        val store = QuickTemplateStore(FakePrefs())
        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_auto", "Auto", "", ViewportTargetType.RELATIVE_SCALE,
                ViewportApplyMode.AUTO, "", FontApplyMode.SYSTEM_EMULATION, null, null,
            ),
        )

        assertTrue(result.success)
        val template = checkNotNull(store.read("template_auto"))
        assertEquals(TemplateConfigValue.EMPTY, template.configValue)
    }

    @Test
    fun savePreservesBothViewportDraftValues() {
        val store = QuickTemplateStore(FakePrefs())
        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_drafts", "Drafts", "411", ViewportTargetType.ABSOLUTE_DP,
                ViewportApplyMode.COMPAT, "88", "411", "", FontApplyMode.SYSTEM_EMULATION,
                null, null,
            ),
        )

        assertTrue(result.success)
        val template = checkNotNull(store.read("template_drafts"))
        assertEquals(ViewportTargetSpec.absoluteDp(411), TemplateConfigValueAdapters.toViewportTargetSpec(template.configValue))
        assertEquals(88000, template.configValue.viewportScaleMilliPercentDraft)
        assertEquals(411, template.configValue.viewportWidthDpDraft)
    }

    @Test
    fun blankNameBlocksSave() {
        val store = QuickTemplateStore(FakePrefs())
        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_a", " ", "411", ViewportTargetType.ABSOLUTE_DP,
                ViewportApplyMode.AUTO, "", FontApplyMode.SYSTEM_EMULATION, null, null,
            ),
        )

        assertFalse(result.success)
        assertEquals(R.string.quick_template_name_required, result.messageResId)
        assertNull(store.read("template_a"))
    }

    @Test
    fun duplicateNameBlocksSaveButAllowsEditingSameTemplateName() {
        val store = QuickTemplateStore(FakePrefs())
        assertTrue(
            store.save(
                QuickTemplateStore.QuickTemplate(
                    "template_a", "Daily Font", 1000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY,
                ),
            ),
        )

        val duplicate = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_b", " daily font ", "", ViewportTargetType.OFF,
                ViewportApplyMode.OFF, "", FontApplyMode.OFF, null, null,
            ),
        )

        assertFalse(duplicate.success)
        assertEquals(R.string.quick_template_name_duplicate, duplicate.messageResId)
        assertNull(store.read("template_b"))

        val sameTemplate = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_a", "Daily Font", "", ViewportTargetType.OFF,
                ViewportApplyMode.OFF, "", FontApplyMode.OFF, null, null,
            ),
        )

        assertTrue(sameTemplate.success)
        assertEquals("Daily Font", checkNotNull(store.read("template_a")).name)
    }

    @Test
    fun invalidConfigBlocksSave() {
        val store = QuickTemplateStore(FakePrefs())
        val result = handler.save(
            store,
            QuickTemplateSaveHandler.Request(
                "template_a", "Bad", "10", ViewportTargetType.RELATIVE_SCALE,
                ViewportApplyMode.AUTO, "20", FontApplyMode.SYSTEM_EMULATION, null, null,
            ),
        )

        assertFalse(result.success)
        assertEquals(R.string.status_save_invalid, result.messageResId)
        assertNull(store.read("template_a"))
    }
}
