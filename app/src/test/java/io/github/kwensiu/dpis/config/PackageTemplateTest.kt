package io.github.kwensiu.dpis.config
import io.github.kwensiu.dpis.FakePrefs

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.templates.TemplateConfigValueAdapters
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageTemplateTest {
    @Test
    fun packageTemplateConfigValueRoundTripsCopyableFieldsOnly() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        val value = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.relativeScale(110000),
            ViewportApplyMode.AUTO,
            140,
            FontApplyMode.FIELD_REWRITE,
            "missing_font_id",
            "resources_font,textview_sp",
        )

        assertTrue(store.writePackageTemplateConfigValue("com.example.app", value))

        assertEquals(value, store.readPackageTemplateConfigValue("com.example.app"))
        assertTrue(store.getConfiguredPackages().contains("com.example.app"))
        assertTrue(store.isTargetDpisEnabled("com.example.app"))
        assertFalse(prefs.contains("target.com.example.app.dpis_enabled"))
    }

    @Test
    fun packageTemplateUsesEffectiveFontModeWithoutWritingBackfill() {
        val scales = listOf(50, 100, 115, 300)
        for (scale in scales) {
            val packageName = "com.example.scale$scale"
            val prefs = FakePrefs()
            val store = DpisConfigStore(prefs)
            assertTrue(store.setTargetFontScalePercent(packageName, scale))
            for (invalidMode in listOf(false, true)) {
                if (invalidMode) {
                    assertTrue(prefs.edit().putString("font.$packageName.mode", "unknown").commit())
                }
                val beforeRead = prefs.all.toMap()
                val template = store.readPackageTemplateConfigValue(packageName)

                assertEquals(scale, template.fontScalePercent)
                assertEquals(FontApplyMode.SYSTEM_EMULATION, store.getTargetFontApplyMode(packageName))
                assertEquals(FontApplyMode.SYSTEM_EMULATION, store.readPackageConfig(packageName).fontApplyMode())
                assertEquals(FontApplyMode.SYSTEM_EMULATION, template.fontApplyMode)
                assertEquals(beforeRead, prefs.all)
            }
        }

        val offPrefs = FakePrefs()
        val offStore = DpisConfigStore(offPrefs)
        assertTrue(offStore.setTargetFontScalePercent("com.example.off", 115))
        assertTrue(offPrefs.edit().putString("font.com.example.off.mode", FontApplyMode.OFF).commit())
        val beforeRead = offPrefs.all.toMap()

        assertEquals(FontApplyMode.OFF, offStore.readPackageTemplateConfigValue("com.example.off").fontApplyMode)
        assertEquals(beforeRead, offPrefs.all)
    }

    @Test
    fun packageTemplateConfigDoesNotCopyNonTemplateFields() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        assertTrue(
            store.writePackageConfig(
                "com.tencent.mm",
                PackageConfigValue(
                    ViewportTargetSpec.relativeScale(120000),
                    ViewportTargetType.RELATIVE_SCALE,
                    ViewportApplyMode.SYSTEM,
                    130,
                    FontApplyMode.FIELD_REWRITE,
                    "test_font",
                    "resources_font",
                    false,
                    600,
                ),
            ),
        )

        val template = store.readPackageTemplateConfigValue("com.tencent.mm")
        assertTrue(store.writePackageTemplateConfigValue("com.example.target", template))

        assertEquals(130, store.getTargetFontScalePercent("com.example.target"))
        assertEquals("test_font", store.getTargetTypefaceId("com.example.target"))
        assertTrue(store.isTargetDpisEnabled("com.example.target"))
        assertNull(store.getWechatDpi("com.example.target"))
        assertFalse(prefs.contains("target.com.example.target.dpis_enabled"))
        assertFalse(prefs.contains("package_config.com.example.target.target.dpis_enabled"))
        assertFalse(prefs.contains("wechat.com.example.target.dpi"))
        assertFalse(prefs.contains("package_config.com.example.target.app.wechat_dpi"))
    }

    @Test
    fun packageTemplateWriteDoesNotOverwriteExistingNonTemplateFields() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        assertTrue(
            store.writePackageConfig(
                "com.tencent.mm",
                PackageConfigValue(
                    ViewportTargetSpec.absoluteDp(411),
                    ViewportTargetType.ABSOLUTE_DP,
                    ViewportApplyMode.SYSTEM,
                    null,
                    FontApplyMode.OFF,
                    null,
                    null,
                    false,
                    600,
                ),
            ),
        )

        assertTrue(
            store.writePackageTemplateConfigValue(
                "com.tencent.mm",
                TemplateConfigValueAdapters.fromViewportTargetSpec(
                    ViewportTargetSpec.relativeScale(115000),
                    ViewportApplyMode.AUTO,
                    125,
                    FontApplyMode.FIELD_REWRITE,
                    "new_font",
                    "textview_sp",
                ),
            ),
        )

        assertFalse(store.isTargetDpisEnabled("com.tencent.mm"))
        assertEquals(600, store.getWechatDpi("com.tencent.mm"))
        assertEquals(125, store.getTargetFontScalePercent("com.tencent.mm"))
        assertEquals("new_font", store.getTargetTypefaceId("com.tencent.mm"))
    }
}
