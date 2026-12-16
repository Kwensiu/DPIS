package io.github.kwensiu.dpis.appconfig

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.SourceSmokeTestPaths
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.templates.TemplateConfigValue
import io.github.kwensiu.dpis.templates.TemplateConfigValueAdapters
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigPrefillPreviewTest {
    @Test
    fun prefillEligibilityReadsPackageConfigThroughRepository() {
        val source = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/appconfig/AppConfigPrefillPreview.kt",
        )

        assertTrue(source.contains("PackageConfigRepository(store)"))
        assertTrue(source.contains("packageConfigRepository.hasRealPackageConfig("))
    }

    @Test
    fun configuredAppsIgnoreGlobalPrefill() {
        val store = DpisConfigStore(FakePrefs())
        val item = app("com.example.app")
        store.setTargetFontScalePercent(item.packageName, 110)
        val prefill = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.relativeScale(85000),
            ViewportApplyMode.AUTO,
            125,
            FontApplyMode.FIELD_REWRITE,
            "serif",
            "resources_font",
        )

        val result = checkNotNull(AppConfigPrefillPreview.applyIfEligible(item, store, prefill))

        assertSame(item, result)
        assertFalse(result.previewFromGlobalPrefill)
        assertEquals(110, store.getTargetFontScalePercent(item.packageName))
    }

    @Test
    fun partiallyConfiguredAppsIgnoreGlobalPrefill() {
        val store = DpisConfigStore(FakePrefs())
        val item = app("com.example.app")
        store.setTargetDpisEnabled(item.packageName, false)
        val prefill = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.absoluteDp(411),
            ViewportApplyMode.SYSTEM,
            130,
            FontApplyMode.SYSTEM_EMULATION,
            "sans",
            null,
        )

        val result = checkNotNull(AppConfigPrefillPreview.applyIfEligible(item, store, prefill))

        assertSame(item, result)
        assertFalse(result.previewFromGlobalPrefill)
    }

    @Test
    fun unconfiguredAppsDisplayGlobalPrefillAsPreviewOnly() {
        val store = DpisConfigStore(FakePrefs())
        val item = app("com.example.app")
        val prefill = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.relativeScale(87500),
            ViewportApplyMode.AUTO,
            125,
            FontApplyMode.FIELD_REWRITE,
            "serif",
            "resources_font",
        )

        val result = checkNotNull(AppConfigPrefillPreview.applyIfEligible(item, store, prefill))

        assertTrue(result.previewFromGlobalPrefill)
        assertEquals(ViewportTargetSpec.relativeScale(87500), result.viewportTargetSpec)
        assertEquals(87500, result.viewportScaleMilliPercent)
        assertEquals(ViewportApplyMode.AUTO, result.viewportMode)
        assertEquals(125, result.fontScalePercent)
        assertEquals(FontApplyMode.FIELD_REWRITE, result.fontMode)
        assertEquals("serif", result.typefaceId)
        assertEquals("resources_font", result.previewFontHookDomainsRaw)
        val draft = EditorDraft.fromItem(result)
        assertEquals("87.5", draft.viewportScaleInput)
        assertEquals("125", draft.fontInput)
        assertEquals("serif", draft.selectedTypefaceId)
        assertEquals("resources_font", draft.draftFontHookDomainsRaw)
        assertFalse(store.hasRealPackageConfig(item.packageName))
        assertFalse(store.getConfiguredPackages().contains(item.packageName))
    }

    @Test
    fun widthOnlyPrefillRestoresWidthModeAndValueInEditorDraft() {
        val store = DpisConfigStore(FakePrefs())
        val item = app("com.example.app")
        val prefill = TemplateConfigValue(
            ViewportTargetType.ABSOLUTE_DP,
            null,
            null,
            null,
            411,
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            null,
            null,
        )

        val result = checkNotNull(AppConfigPrefillPreview.applyIfEligible(item, store, prefill))
        val draft = EditorDraft.fromItem(result)

        assertTrue(result.previewFromGlobalPrefill)
        assertEquals(ViewportTargetSpec.off(), result.viewportTargetSpec)
        assertEquals(411, result.viewportWidthDp)
        assertEquals(ViewportTargetType.ABSOLUTE_DP, draft.viewportMode)
        assertEquals("411", draft.viewportInput)
        assertEquals("411", draft.viewportAbsoluteInput)
    }

    @Test
    fun advancedEnabledStateCanChangeWithoutSavingPrefillConfig() {
        val store = DpisConfigStore(FakePrefs())
        val item = app("com.example.app")
        val prefill = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.relativeScale(87500),
            ViewportApplyMode.AUTO,
            125,
            FontApplyMode.FIELD_REWRITE,
            "serif",
            "resources_font",
        )

        val preview = checkNotNull(AppConfigPrefillPreview.applyIfEligible(item, store, prefill))
        assertTrue(preview.previewFromGlobalPrefill)
        assertTrue(store.setTargetDpisEnabled(item.packageName, false))

        assertFalse(store.isTargetDpisEnabled(item.packageName))
        assertTrue(store.getConfiguredPackages().contains(item.packageName))
        assertNull(store.getTargetViewportWidthDp(item.packageName))
        assertEquals(ViewportTargetSpec.off(), store.getTargetViewportSpec(item.packageName))
        assertNull(store.getTargetFontScalePercent(item.packageName))
        assertNull(store.getTargetTypefaceId(item.packageName))
        assertEquals(ViewportApplyMode.OFF, store.getTargetViewportApplyMode(item.packageName))
        assertEquals(FontApplyMode.OFF, store.getTargetFontApplyMode(item.packageName))
    }

    @Test
    fun emptyGlobalPrefillDoesNotCreatePreview() {
        val store = DpisConfigStore(FakePrefs())
        val item = app("com.example.app")

        val result = checkNotNull(
            AppConfigPrefillPreview.applyIfEligible(item, store, TemplateConfigValue.EMPTY),
        )

        assertSame(item, result)
        assertFalse(result.previewFromGlobalPrefill)
    }

    @Test
    fun configuredItemCarriesPersistedHookDomainsSeparatelyFromPreviewDomains() {
        val item = AppListItem(
            "Example",
            "com.example.app",
            true,
            true,
            null,
            null,
            ViewportApplyMode.OFF,
            ViewportTargetType.OFF,
            ViewportTargetSpec.off(),
            null,
            FontApplyMode.FIELD_REWRITE,
            null,
            false,
            null,
            true,
            true,
            true,
            false,
            false,
            "textview_sp_rewrite,paint_text_size_fallback",
            null,
        )

        assertEquals("textview_sp_rewrite,paint_text_size_fallback", item.effectiveFontHookDomainsRaw())
        assertEquals("textview_sp_rewrite,paint_text_size_fallback", EditorDraft.fromItem(item).draftFontHookDomainsRaw)

        val preview = item.withGlobalPrefillPreview(
            TemplateConfigValueAdapters.fromViewportTargetSpec(
                ViewportTargetSpec.off(),
                ViewportApplyMode.OFF,
                null,
                FontApplyMode.FIELD_REWRITE,
                null,
                "webview_text_zoom",
            ),
        )

        assertEquals("textview_sp_rewrite,paint_text_size_fallback", preview.fontHookDomainsRaw)
        assertEquals("webview_text_zoom", preview.previewFontHookDomainsRaw)
        assertEquals("webview_text_zoom", preview.effectiveFontHookDomainsRaw())
    }

    @Test
    fun emptyCustomHookDomainsRemainDistinctFromRecommendedDomains() {
        val item = AppListItem(
            "Example",
            "com.example.app",
            true,
            true,
            null,
            null,
            ViewportApplyMode.OFF,
            ViewportTargetType.OFF,
            ViewportTargetSpec.off(),
            null,
            FontApplyMode.FIELD_REWRITE,
            null,
            false,
            null,
            true,
            true,
            true,
            false,
            false,
            "",
            null,
        )

        assertEquals("", item.effectiveFontHookDomainsRaw())
        assertEquals("", EditorDraft.fromItem(item).draftFontHookDomainsRaw)
    }

    private fun app(packageName: String) = AppListItem(
        "Example",
        packageName,
        false,
        true,
        null,
        ViewportApplyMode.OFF,
        null,
        FontApplyMode.OFF,
        null,
        true,
        false,
        false,
        null,
    )
}
