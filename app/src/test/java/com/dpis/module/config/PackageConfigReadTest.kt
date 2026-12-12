package com.dpis.module.config

import com.dpis.module.FakePrefs
import com.dpis.module.fonts.runtime.FontApplyMode
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageConfigReadTest {
    @Test
    fun samePackageWritesAndUpdatesRemainIsolatedByArchiveOwner() {
        val prefs = FakePrefs()
        val userZero = DpisConfigStore(prefs, 0)
        val user999 = DpisConfigStore(prefs, 999)
        val identityZero = PackageIdentity("com.example.app", 0)
        val identity999 = PackageIdentity("com.example.app", 999)

        assertTrue(userZero.writePackageConfig(identityZero, packageConfig(140)))
        assertTrue(user999.writePackageConfig(identity999, packageConfig(160)))

        assertEquals(140, userZero.readPackageConfig(identityZero).fontScalePercent())
        assertEquals(160, user999.readPackageConfig(identity999).fontScalePercent())

        assertTrue(user999.setTargetFontScalePercent("com.example.app", 180))

        assertEquals(140, userZero.readPackageConfig(identityZero).fontScalePercent())
        assertEquals(180, user999.readPackageConfig(identity999).fontScalePercent())
    }

    @Test
    fun identityReadRejectsAnOwnerDifferentFromThePrivateArchive() {
        val store = DpisConfigStore(FakePrefs(), 0)

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            store.readPackageConfig(PackageIdentity("com.example.app", 999))
        }
    }

    private fun packageConfig(fontScale: Int) = PackageConfigValue(
        null,
        null,
        null,
        fontScale,
        null,
        null,
        null,
        null,
        null,
    )

    @Test
    fun readPackageConfigAggregatesCurrentScatteredKeys() {
        val prefs = FakePrefs()
        prefs.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, setOf("com.tencent.mm"))
            .putString("viewport.com.tencent.mm.target_type", ViewportTargetType.RELATIVE_SCALE)
            .putInt("viewport.com.tencent.mm.scale_permille", 1250)
            .putString("viewport.com.tencent.mm.mode", ViewportApplyMode.SYSTEM)
            .putInt("font.com.tencent.mm.scale_percent", 140)
            .putString("font.com.tencent.mm.mode", FontApplyMode.FIELD_REWRITE)
            .putString("font.com.tencent.mm.typeface_id", "test_font")
            .putString("font.com.tencent.mm.hook_domains", "resources_font,textview_sp")
            .putBoolean("target.com.tencent.mm.dpis_enabled", false)
            .putInt("wechat.com.tencent.mm.dpi", 600)
            .commit()
        val store = DpisConfigStore(prefs)

        val value = store.readPackageConfig("com.tencent.mm")

        assertEquals(
            PackageConfigValue(
                ViewportTargetSpec.relativeScale(125000),
                ViewportTargetType.RELATIVE_SCALE,
                ViewportApplyMode.SYSTEM,
                140,
                FontApplyMode.FIELD_REWRITE,
                "test_font",
                "resources_font,textview_sp",
                false,
                600,
            ),
            value,
        )
    }

    @Test
    fun migrateLegacyPackageConfigToAggregatedCopiesLegacyOnlyAndDeletesLegacyKeys() {
        val prefs = FakePrefs()
        prefs.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, setOf("com.tencent.mm"))
            .putString("viewport.com.tencent.mm.target_type", ViewportTargetType.RELATIVE_SCALE)
            .putInt("viewport.com.tencent.mm.scale_permille", 1250)
            .putString("viewport.com.tencent.mm.mode", ViewportApplyMode.SYSTEM)
            .putInt("font.com.tencent.mm.scale_percent", 140)
            .putString("font.com.tencent.mm.mode", FontApplyMode.FIELD_REWRITE)
            .putString("font.com.tencent.mm.typeface_id", "test_font")
            .putString("font.com.tencent.mm.hook_domains", "resources_font")
            .putBoolean("target.com.tencent.mm.dpis_enabled", false)
            .putInt("wechat.com.tencent.mm.dpi", 600)
            .commit()
        val store = DpisConfigStore(prefs)

        assertTrue(store.migrateLegacyPackageConfigToAggregated())
        assertEquals(
            PackageConfigValue(
                ViewportTargetSpec.relativeScale(125000),
                ViewportTargetType.RELATIVE_SCALE,
                ViewportApplyMode.SYSTEM,
                140,
                FontApplyMode.FIELD_REWRITE,
                "test_font",
                "resources_font",
                false,
                600,
            ),
            store.readPackageConfig("com.tencent.mm"),
        )
        assertEquals(
            ViewportTargetType.RELATIVE_SCALE,
            prefs.getString("package_config.com.tencent.mm.viewport.target_type", null),
        )
        assertEquals(1250, prefs.getInt("package_config.com.tencent.mm.viewport.scale_permille", 0))
        assertEquals(140, prefs.getInt("package_config.com.tencent.mm.font.scale_percent", 0))
        assertFalse(prefs.getBoolean("package_config.com.tencent.mm.target.dpis_enabled", true))
        assertEquals(600, prefs.getInt("package_config.com.tencent.mm.app.wechat_dpi", 0))
        for (key in listOf(
            "viewport.com.tencent.mm.target_type",
            "viewport.com.tencent.mm.scale_permille",
            "font.com.tencent.mm.scale_percent",
            "font.com.tencent.mm.typeface_id",
            "target.com.tencent.mm.dpis_enabled",
            "wechat.com.tencent.mm.dpi",
        )) {
            assertFalse(prefs.contains(key))
        }
    }

    @Test
    fun migrateLegacyPackageConfigToAggregatedKeepsAggregatedValueOnConflict() {
        val prefs = FakePrefs()
        prefs.edit()
            .putString("viewport.com.example.app.target_type", ViewportTargetType.ABSOLUTE_DP)
            .putInt("viewport.com.example.app.width_dp", 411)
            .putInt("font.com.example.app.scale_percent", 130)
            .putString(
                "package_config.com.example.app.viewport.target_type",
                ViewportTargetType.RELATIVE_SCALE,
            )
            .putInt("package_config.com.example.app.viewport.scale_permille", 900)
            .putInt("package_config.com.example.app.font.scale_percent", 150)
            .commit()
        val store = DpisConfigStore(prefs)
        assertEquals(150, store.getTargetFontScalePercent("com.example.app"))

        assertTrue(store.migrateLegacyPackageConfigToAggregated())

        assertEquals(
            ViewportTargetSpec.relativeScale(90000),
            store.readPackageConfig("com.example.app").viewportTargetSpec(),
        )
        assertEquals(150, store.readPackageConfig("com.example.app").fontScalePercent())
        assertFalse(prefs.contains("viewport.com.example.app.target_type"))
        assertFalse(prefs.contains("viewport.com.example.app.width_dp"))
        assertFalse(prefs.contains("font.com.example.app.scale_percent"))
        assertEquals(
            ViewportTargetType.ABSOLUTE_DP,
            prefs.getString(
                PackageIdentity("com.example.app", 0)
                    .packageConfigResidualKey("legacy.viewport.target_type"),
                null,
            ),
        )
        assertEquals(
            411,
            prefs.getInt("package_config.com.example.app.viewport.width_dp", 0),
        )
        assertEquals(
            130,
            prefs.getInt(
                PackageIdentity("com.example.app", 0)
                    .packageConfigResidualKey("legacy.font.scale_percent"),
                0,
            ),
        )
    }

    @Test
    fun preservesUnsupportedWechatFieldAndDoesNotConfigurePackage() {
        val prefs = FakePrefs()
        prefs.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, setOf("com.example.target_only"))
            .putInt("wechat.com.example.app.dpi", 600)
            .commit()
        val store = DpisConfigStore(prefs)

        assertTrue(store.migrateLegacyPackageConfigToAggregated())

        assertFalse(prefs.contains("package_config.com.example.app.app.wechat_dpi"))
        assertFalse(store.hasUserVisiblePackageConfig("com.example.app"))
        assertFalse(store.snapshotRuntimeDelivery().containsKey("wechat.com.example.app.dpi"))
        assertFalse(store.hasUserVisiblePackageConfig("com.example.target_only"))
        assertEquals(PackageConfigValue.EMPTY, store.readPackageConfig("com.example.target_only"))
        assertTrue(prefs.contains("wechat.com.example.app.dpi"))
    }

    @Test
    fun readPackageConfigAggregatesNewPackageConfigKeys() {
        val prefs = FakePrefs()
        prefs.edit()
            .putString("package_config.com.tencent.mm.viewport.target_type", ViewportTargetType.RELATIVE_SCALE)
            .putInt("package_config.com.tencent.mm.viewport.scale_permille", 1250)
            .putString("package_config.com.tencent.mm.viewport.mode", ViewportApplyMode.SYSTEM)
            .putInt("package_config.com.tencent.mm.font.scale_percent", 140)
            .putString("package_config.com.tencent.mm.font.mode", FontApplyMode.FIELD_REWRITE)
            .putString("package_config.com.tencent.mm.font.typeface_id", "test_font")
            .putString("package_config.com.tencent.mm.font.hook_domains", "resources_font,textview_sp")
            .putBoolean("package_config.com.tencent.mm.target.dpis_enabled", false)
            .putInt("package_config.com.tencent.mm.app.wechat_dpi", 600)
            .commit()
        val store = DpisConfigStore(prefs)

        val value = store.readPackageConfig("com.tencent.mm")

        assertEquals(
            PackageConfigValue(
                ViewportTargetSpec.relativeScale(125000),
                ViewportTargetType.RELATIVE_SCALE,
                ViewportApplyMode.SYSTEM,
                140,
                FontApplyMode.FIELD_REWRITE,
                "test_font",
                "resources_font,textview_sp",
                false,
                600,
            ),
            value,
        )
        assertEquals(140, store.getTargetFontScalePercent("com.tencent.mm"))
        assertFalse(store.isTargetDpisEnabled("com.tencent.mm"))
        assertTrue(store.getConfiguredPackages().contains("com.tencent.mm"))
        assertTrue(store.hasUserVisiblePackageConfig("com.tencent.mm"))
    }

    @Test
    fun fontFieldsUseTheFirstValidScopedAggregateOrLegacyValue() {
        val packageName = "com.example.app"
        val identity = PackageIdentity(packageName, 999)
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs, identity.userId)
        val scale = identity.packageConfigKey("font.scale_percent")
        val face = identity.packageConfigKey("font.typeface_id")
        val domains = identity.packageConfigKey("font.hook_domains")
        val mode = identity.packageConfigKey("font.mode")
        val aggregate = "package_config.$packageName.font"
        val legacy = "font.$packageName"
        prefs
            .edit()
            .putInt(scale, 160)
            .putString(face, " scoped-face ")
            .putString(domains, " textview_sp ")
            .putString(mode, FontApplyMode.OFF)
            .putInt("$aggregate.scale_percent", 150)
            .putString("$aggregate.typeface_id", " aggregate-face ")
            .putString("$aggregate.hook_domains", " resources_font ")
            .putString("$aggregate.mode", FontApplyMode.SYSTEM_EMULATION)
            .putInt("$legacy.scale_percent", 140)
            .putString("$legacy.typeface_id", " legacy-face ")
            .putString("$legacy.hook_domains", " resources_font,textview_sp ")
            .putString("$legacy.mode", FontApplyMode.FIELD_REWRITE)
            .commit()

        fun assertFontFields(
            percent: Int,
            typeface: String,
            hookDomains: String,
            applyMode: String,
        ) {
            assertEquals(percent, store.getTargetFontScalePercent(packageName))
            assertEquals(typeface, store.getTargetTypefaceId(packageName))
            assertEquals(hookDomains, store.getTargetFontHookDomainsRaw(packageName))
            assertEquals(hookDomains, store.getPackageFontHookDomainsRaw(packageName))
            assertEquals(applyMode, store.getTargetFontApplyMode(packageName))
            val config = store.readPackageConfig(identity)
            assertEquals(percent, config.fontScalePercent())
            assertEquals(typeface, config.typefaceId())
            assertEquals(hookDomains, config.fontHookDomainsRaw())
            assertEquals(applyMode, config.fontApplyMode())
        }

        assertFontFields(160, "scoped-face", "textview_sp", FontApplyMode.OFF)

        prefs
            .edit()
            .putInt(scale, 9999)
            .putString(face, " ")
            .putInt(domains, 1)
            .putString(mode, "unknown")
            .commit()
        assertFontFields(150, "aggregate-face", "resources_font", FontApplyMode.SYSTEM_EMULATION)

        prefs
            .edit()
            .putString("$aggregate.scale_percent", "150")
            .putInt("$aggregate.typeface_id", 1)
            .putString("$aggregate.hook_domains", " ")
            .putInt("$aggregate.mode", 1)
            .commit()
        assertFontFields(140, "legacy-face", "resources_font,textview_sp", FontApplyMode.FIELD_REWRITE)

        prefs.edit().putString("$legacy.mode", "unknown").commit()
        assertEquals(FontApplyMode.SYSTEM_EMULATION, store.getTargetFontApplyMode(packageName))
        assertEquals(FontApplyMode.OFF, store.readPackageConfig(identity).fontApplyMode())

        prefs
            .edit()
            .remove(mode)
            .remove("$aggregate.mode")
            .remove("$legacy.mode")
            .remove("$legacy.scale_percent")
            .commit()
        assertNull(store.getTargetFontScalePercent(packageName))
        assertEquals(FontApplyMode.OFF, store.getTargetFontApplyMode(packageName))
    }

    @Test
    fun fontFieldsSelectStoragePerKeyBeforeValidatingTheCandidate() {
        val packageName = "com.example.app"
        val scale = PackageIdentity(packageName, 0).packageConfigKey("font.scale_percent")
        val aggregate = "package_config.$packageName.font"
        val primary = FakePrefs()
        val fallback = FakePrefs()
        primary
            .edit()
            .putInt(scale, 9999)
            .putString("$aggregate.typeface_id", "primary-face")
            .putString("font.$packageName.hook_domains", "textview_sp")
            .commit()
        fallback
            .edit()
            .putInt(scale, 170)
            .putInt("$aggregate.scale_percent", 150)
            .putString("$aggregate.typeface_id", "fallback-face")
            .putString("$aggregate.hook_domains", "resources_font")
            .commit()
        val store = DpisConfigStore(primary, fallback)

        val value = store.readPackageConfig(packageName)
        assertEquals(150, value.fontScalePercent())
        assertEquals("primary-face", value.typefaceId())
        assertEquals("resources_font", value.fontHookDomainsRaw())

        primary.edit().remove(scale).commit()
        assertEquals(170, store.getTargetFontScalePercent(packageName))
    }

    @Test
    fun legacyGettersDoNotResurrectClearedValuesFromAggregatedResidue() {
        val store = DpisConfigStore(FakePrefs())
        assertTrue(
            store.writePackageConfig(
                "com.tencent.mm",
                PackageConfigValue(
                    ViewportTargetSpec.absoluteDp(411),
                    ViewportTargetType.ABSOLUTE_DP,
                    ViewportApplyMode.SYSTEM,
                    135,
                    FontApplyMode.FIELD_REWRITE,
                    "test_font",
                    "resources_font",
                    false,
                    700,
                ),
            ),
        )

        assertTrue(store.clearTargetViewportWidthDp("com.tencent.mm"))
        assertTrue(store.clearTargetFontScalePercent("com.tencent.mm"))
        assertTrue(store.clearTargetTypefaceId("com.tencent.mm"))
        assertTrue(store.clearPackageFontHookDomainsRaw("com.tencent.mm"))
        assertTrue(store.clearWechatDpi("com.tencent.mm"))
        assertTrue(store.setTargetDpisEnabled("com.tencent.mm", true))

        assertNull(store.getTargetViewportWidthDp("com.tencent.mm"))
        assertNull(store.getTargetFontScalePercent("com.tencent.mm"))
        assertNull(store.getTargetTypefaceId("com.tencent.mm"))
        assertNull(store.getPackageFontHookDomainsRaw("com.tencent.mm"))
        assertNull(store.getWechatDpi("com.tencent.mm"))
        assertTrue(store.isTargetDpisEnabled("com.tencent.mm"))
        assertTrue(store.readPackageConfig("com.tencent.mm").hasAnyValue())
        assertTrue(store.hasUserVisiblePackageConfig("com.tencent.mm"))
    }
}
