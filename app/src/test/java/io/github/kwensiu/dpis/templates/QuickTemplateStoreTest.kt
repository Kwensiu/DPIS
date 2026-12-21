package io.github.kwensiu.dpis.templates

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import java.util.LinkedHashMap
import java.util.LinkedHashSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTemplateStoreTest {
    @Test
    fun quickTemplateConfigAndSelectedPackagesRoundTrip() {
        val prefs = FakePrefs()
        val store = QuickTemplateStore(prefs)
        val configValue = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.absoluteDp(411),
            ViewportApplyMode.COMPAT,
            115,
            FontApplyMode.SYSTEM_EMULATION,
            "missing_font_id",
            "resources_font,paint_text",
        )
        val template = QuickTemplateStore.QuickTemplate(
            "template_a",
            "Compact",
            1000L,
            LinkedHashSet(setOf("com.example.one", "com.example.two")),
            configValue,
        )

        assertTrue(store.save(template))
        assertEquals(template, store.read("template_a"))
        assertEquals(listOf(template), store.readAll())
        assertEquals(setOf("com.example.one", "com.example.two"), checkNotNull(store.read("template_a")).selectedPackages)
        assertFalse(prefs.contains(DpisConfigStore.KEY_TARGET_PACKAGES))
    }

    @Test
    fun legacyDefaultEditorSelectionsReadAsEmptyTemplateConfig() {
        val prefs = FakePrefs()
        prefs.edit()
            .putStringSet(QuickTemplateStore.KEY_TEMPLATE_IDS, setOf("template_a"))
            .putString("template.template_a.name", "Default")
            .putLong("template.template_a.updated_at", 1000L)
            .putString("template.template_a.config.viewport.target_type", ViewportTargetType.RELATIVE_SCALE)
            .putString("template.template_a.config.font.mode", FontApplyMode.SYSTEM_EMULATION)
            .commit()
        val store = QuickTemplateStore(prefs)

        val template = checkNotNull(store.read("template_a"))

        assertEquals(TemplateConfigValue.EMPTY, template.configValue)
        assertFalse(template.configValue.hasAnyValue())
    }

    @Test
    fun selectedPackagesCanChangeWithoutChangingTemplateIdOrConfig() {
        val prefs = FakePrefs()
        val store = QuickTemplateStore(prefs)
        val configValue = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.relativeScale(90000),
            ViewportApplyMode.AUTO,
            null,
            FontApplyMode.OFF,
            null,
            null,
        )
        assertTrue(
            store.save(
                QuickTemplateStore.QuickTemplate(
                    "template_a", "Small", 1000L, linkedSetOf<String?>("com.example.old"), configValue,
                ),
            ),
        )

        assertTrue(store.setSelectedPackages("template_a", linkedSetOf<String?>("com.example.one", "com.example.two")))

        val template = checkNotNull(store.read("template_a"))
        assertEquals("template_a", template.id)
        assertEquals(configValue, template.configValue)
        assertEquals(setOf("com.example.one", "com.example.two"), template.selectedPackages)
    }

    @Test
    fun saveAppendsNewTemplatesToTheEndWithoutReorderingExistingEntries() {
        val prefs = FakePrefs()
        val store = QuickTemplateStore(prefs)
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_b", "Beta", 1000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_a", "Alpha", 2000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_c", "Alpha", 2000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))

        var templates = store.readAll()
        assertEquals("template_b", templates[0].id)
        assertEquals("template_a", templates[1].id)
        assertEquals("template_c", templates[2].id)

        assertTrue(store.reorder(listOf("template_b", "template_c", "template_a")))

        templates = store.readAll()
        assertEquals("template_b", templates[0].id)
        assertEquals("template_c", templates[1].id)
        assertEquals("template_a", templates[2].id)
        assertEquals("template_b\ntemplate_c\ntemplate_a", prefs.getString(QuickTemplateStore.KEY_TEMPLATE_ORDER, null))
    }

    @Test
    fun newTemplatesAreAppendedToTheEndOfTheStoredOrder() {
        val prefs = FakePrefs()
        val store = QuickTemplateStore(prefs)
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_a", "Alpha", 1000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_b", "Beta", 2000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))

        var templates = store.readAll()
        assertEquals("template_a", templates[0].id)
        assertEquals("template_b", templates[1].id)

        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_c", "Gamma", 3000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))

        templates = store.readAll()
        assertEquals("template_a", templates[0].id)
        assertEquals("template_b", templates[1].id)
        assertEquals("template_c", templates[2].id)
    }

    @Test
    fun deletePreservesStoredOrderForRemainingTemplates() {
        val prefs = FakePrefs()
        val store = QuickTemplateStore(prefs)
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_a", "Alpha", 1000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_b", "Beta", 2000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_c", "Gamma", 3000L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))
        assertTrue(store.reorder(listOf("template_c", "template_a", "template_b")))

        assertTrue(store.delete("template_a"))

        val templates = store.readAll()
        assertEquals("template_c", templates[0].id)
        assertEquals("template_b", templates[1].id)
        assertEquals("template_c\ntemplate_b", prefs.getString(QuickTemplateStore.KEY_TEMPLATE_ORDER, null))
    }

    @Test
    fun invalidTemplateEntriesAreIgnoredWithoutCrashingOrErasingTypefaceId() {
        val prefs = FakePrefs()
        prefs.edit()
            .putStringSet(QuickTemplateStore.KEY_TEMPLATE_IDS, LinkedHashSet(setOf("template_a", "", "bad.id")))
            .putString("template.template_a.name", "Broken")
            .putString("template.template_a.updated_at", "not_a_long")
            .putString("template.template_a.config.viewport.target_type", ViewportTargetType.RELATIVE_SCALE)
            .putString("template.template_a.config.viewport.scale_milli_percent", "not_an_int")
            .putInt("template.template_a.config.font.scale_percent", 40)
            .putString("template.template_a.config.font.typeface_id", "missing_font_id")
            .commit()

        val store = QuickTemplateStore(prefs)
        val template = checkNotNull(store.read("template_a"))

        assertEquals("Broken", template.name)
        assertEquals(0L, template.updatedAt)
        assertFalse(TemplateConfigValueAdapters.toViewportTargetSpec(template.configValue).isEnabled())
        assertNull(template.configValue.fontScalePercent)
        assertEquals("missing_font_id", template.configValue.typefaceId)
        assertEquals(listOf(template), store.readAll())
        assertEquals("missing_font_id", prefs.getString("template.template_a.config.font.typeface_id", null))
    }

    @Test
    fun blankTemplateNameDoesNotPersist() {
        val store = QuickTemplateStore(FakePrefs())

        assertFalse(store.save(QuickTemplateStore.QuickTemplate("template_a", " ", 1L, linkedSetOf<String?>("com.example.app"), TemplateConfigValue.EMPTY)))
        assertNull(store.read("template_a"))
    }

    @Test
    fun duplicateNameCheckIgnoresCaseWhitespaceAndExcludedTemplate() {
        val store = QuickTemplateStore(FakePrefs())
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_a", "Daily Font", 1L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))

        assertTrue(store.hasDuplicateName(" daily font ", "template_b"))
        assertFalse(store.hasDuplicateName(" daily font ", "template_a"))
        assertFalse(store.hasDuplicateName("Other", null))
    }

    @Test
    fun backupWithoutTemplateEntriesDoesNotEraseLocalTemplates() {
        val store = QuickTemplateStore(FakePrefs())
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_a", "Daily", 1L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))

        assertFalse(store.restoreFromBackup(mutableMapOf<String, Any?>("font.mode" to "off")))

        assertEquals("Daily", checkNotNull(store.read("template_a")).name)
    }

    @Test
    fun restoreFromBackupReplacesTemplatesWhenTemplateEntriesArePresent() {
        val store = QuickTemplateStore(FakePrefs())
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_a", "Old", 1L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))
        val backup = linkedMapOf<String, Any?>(
            "template.ids" to setOf("template_b"),
            "template.template_b.name" to "New",
            "template.template_b.updated_at" to 2L,
        )

        assertTrue(store.restoreFromBackup(backup))

        assertNull(store.read("template_a"))
        assertEquals("New", checkNotNull(store.read("template_b")).name)
    }
    @Test
    fun exactBackupRestoreClearsTheCatalogWhenThereAreNoTemplateEntries() {
        val store = QuickTemplateStore(FakePrefs())
        assertTrue(store.save(QuickTemplateStore.QuickTemplate("template_a", "Daily", 1L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY)))

        assertTrue(store.restoreExactFromBackup(mutableMapOf("font.mode" to "off")))

        assertTrue(store.readAll().isEmpty())
    }

    @Test
    fun domainBackupRoundTripPreservesOrderTargetsAndTypeface() {
        val source = QuickTemplateStore(FakePrefs())
        val value = TemplateConfigValue(
            TemplateConfigValue.VIEWPORT_TARGET_RELATIVE_SCALE,
            125_000,
            null,
            TemplateConfigValue.VIEWPORT_MODE_AUTO,
            110,
            TemplateConfigValue.FONT_MODE_FIELD_REWRITE,
            "font_face_1",
            "system_server,activity_thread",
        )
        assertTrue(source.save(QuickTemplateStore.QuickTemplate("template_a", "A", 1L, linkedSetOf<String?>("com.example.a"), value)))
        assertTrue(source.save(QuickTemplateStore.QuickTemplate("template_b", "B", 2L, linkedSetOf<String?>("com.example.b"), TemplateConfigValue.EMPTY)))
        assertTrue(source.reorder(listOf("template_b", "template_a")))

        val restored = QuickTemplateStore(FakePrefs())
        assertTrue(restored.restoreBackup(source.exportBackup()))
        assertEquals(listOf("template_b", "template_a"), restored.readAll().map { it.id })
        assertEquals("font_face_1", checkNotNull(restored.read("template_a")).configValue.typefaceId)
        assertEquals(setOf("com.example.a"), checkNotNull(restored.read("template_a")).selectedPackages)
    }

    @Test
    fun restoreBackupIgnoresMissingEntriesAndRejectsMissingBackupList() {
        val source = QuickTemplateStore(FakePrefs())
        assertTrue(
            source.save(
                QuickTemplateStore.QuickTemplate(
                    "template_a", "A", 1L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY,
                ),
            ),
        )
        val backups = source.exportBackup().apply { add(0, null) }
        val restored = QuickTemplateStore(FakePrefs())
        assertTrue(
            restored.save(
                QuickTemplateStore.QuickTemplate(
                    "template_old", "Old", 2L, linkedSetOf<String?>(), TemplateConfigValue.EMPTY,
                ),
            ),
        )

        assertFalse(restored.restoreBackup(null))
        assertFalse(restored.restoreBackup(backups))

        assertTrue(restored.readAll().isEmpty())
    }
}
