package io.github.kwensiu.dpis.config

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.settings.AppUiScaleManager
import io.github.kwensiu.dpis.templates.GlobalPrefillStore
import io.github.kwensiu.dpis.templates.QuickTemplateStore
import io.github.kwensiu.dpis.templates.TemplateConfigValue
import io.github.kwensiu.dpis.templates.TemplateConfigValueAdapters
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigSnapshotPublisherTest {
    @Test
    fun oneTimeRemoteSeedPreservesMissingValuesAndLocalWinsConflicts() {
        val localPreferences = FakePrefs()
        val localStore = DpisConfigStore(localPreferences)
        val localPrefill = config(411, "font_local")
        assertTrue(localStore.setWechatDpi("com.tencent.mm", 600))
        assertTrue(localStore.setHyperOsFlutterFontHookEnabled(false))
        assertTrue(localStore.setStartupDisclaimerAccepted(true))
        assertTrue(localStore.setInterfaceScalePercent(73))
        assertTrue(GlobalPrefillStore(localPreferences).write(localPrefill))
        assertTrue(QuickTemplateStore(localPreferences).save(template("local-template")))

        val remotePreferences = FakePrefs()
        val remoteStore = DpisConfigStore(remotePreferences)
        assertTrue(remoteStore.setWechatDpi("com.tencent.mm", 480))
        assertTrue(remoteStore.setHyperOsFlutterFontHookEnabled(true))
        assertTrue(remoteStore.setTargetFontScalePercent("com.example.stale", 200))
        assertTrue(remoteStore.setStartupDisclaimerAccepted(true))
        assertTrue(remoteStore.setInterfaceScalePercent(54))
        assertTrue(GlobalPrefillStore(remotePreferences).write(config(512, "font_remote")))
        assertTrue(QuickTemplateStore(remotePreferences).save(template("remote-template")))

        assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, remoteStore))

        assertEquals(Integer.valueOf(600), remoteStore.getWechatDpi("com.tencent.mm"))
        assertFalse(remoteStore.isHyperOsFlutterFontHookEnabled)
        assertEquals(
            Integer.valueOf(200),
            localStore.getTargetFontScalePercent("com.example.stale")
        )
        assertEquals(
            Integer.valueOf(200),
            remoteStore.getTargetFontScalePercent("com.example.stale")
        )
        assertFalse(remoteStore.isStartupDisclaimerAccepted)
        assertEquals(
            AppUiScaleManager.DEFAULT_SCALE_PERCENT,
            remoteStore.interfaceScalePercent,
        )
        assertEquals(TemplateConfigValue.EMPTY, GlobalPrefillStore(remotePreferences).read())
        assertNull(QuickTemplateStore(remotePreferences).read("remote-template"))
        assertNull(QuickTemplateStore(remotePreferences).read("local-template"))
        assertFalse(remoteStore.snapshotAll().keys.any { it?.startsWith("runtime.") == true })
        assertFalse(localStore.snapshotBackup().keys.any { it.startsWith("runtime.") })

        assertEquals(Integer.valueOf(600), localStore.getWechatDpi("com.tencent.mm"))
        assertFalse(localStore.isHyperOsFlutterFontHookEnabled)
        assertTrue(localStore.isStartupDisclaimerAccepted)
        assertEquals(73, localStore.interfaceScalePercent)
        assertEquals(localPrefill, GlobalPrefillStore(localPreferences).read())
        assertEquals(
            "local-template", QuickTemplateStore(localPreferences)
                .read("local-template")?.name
        )
    }

    @Test
    fun remoteSeedDoesNotImportInvalidOrUnknownPackageFields() {
        val localStore = DpisConfigStore(FakePrefs())
        val remotePreferences = FakePrefs().apply {
            edit()
                .putInt("font.com.example.app.scale_percent", 9999)
                .putString("font.com.example.app.unknown_route", "custom")
                .commit()
        }
        val remoteStore = DpisConfigStore(remotePreferences)

        assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, remoteStore))

        assertNull(localStore.getTargetFontScalePercent("com.example.app"))
        assertFalse(localStore.snapshotAll().containsKey("font.com.example.app.scale_percent"))
        assertFalse(localStore.snapshotAll().containsKey("font.com.example.app.unknown_route"))
    }

    @Test
    fun completedRemoteSeedDoesNotRestoreLocallyDeletedConfig() {
        val localStore = DpisConfigStore(FakePrefs())
        val remoteStore = DpisConfigStore(FakePrefs()).apply {
            assertTrue(setWechatDpi("com.tencent.mm", 480))
        }

        assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, remoteStore))
        assertEquals(Integer.valueOf(480), localStore.getWechatDpi("com.tencent.mm"))

        assertTrue(localStore.clearWechatDpi("com.tencent.mm"))
        assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, remoteStore))

        assertNull(localStore.getWechatDpi("com.tencent.mm"))
        assertNull(remoteStore.getWechatDpi("com.tencent.mm"))
    }

    @Test
    fun failedRemotePublicationLeavesLocalConfigAvailable() {
        val localStore = DpisConfigStore(FakePrefs()).apply {
            assertTrue(setWechatDpi("com.tencent.mm", 600))
        }
        val remotePreferences = FakePrefs()
        val remoteStore = DpisConfigStore(remotePreferences).apply {
            assertTrue(setWechatDpi("com.tencent.mm", 480))
        }
        remotePreferences.setCommitResult(false)

        assertFalse(RuntimeConfigSnapshotPublisher.publish(localStore, remoteStore))

        assertEquals(Integer.valueOf(600), localStore.getWechatDpi("com.tencent.mm"))
        assertEquals(Integer.valueOf(480), remoteStore.getWechatDpi("com.tencent.mm"))
    }

    @Test
    fun missingRemoteStoreDoesNotInvalidateLocalConfig() {
        val localStore = DpisConfigStore(FakePrefs()).apply {
            assertTrue(setWechatDpi("com.tencent.mm", 600))
        }

        assertFalse(RuntimeConfigSnapshotPublisher.publish(localStore, null))

        assertEquals(Integer.valueOf(600), localStore.getWechatDpi("com.tencent.mm"))
    }

    @Test
    fun publicationPreservesExplicitFontModesFromAggregateAndLegacyInTheRuntimeStore() {
        val packageName = "com.example.app"
        val modeKeys =
            listOf(
                "package_config.$packageName.font.mode",
                "font.$packageName.mode",
            )
        val modes = listOf(FontApplyMode.OFF, FontApplyMode.SYSTEM_EMULATION, FontApplyMode.FIELD_REWRITE)
        for (modeKey in modeKeys) {
            for (mode in modes) {
                val localPrefs = FakePrefs()
                assertTrue(
                    localPrefs
                        .edit()
                        .putInt("font.$packageName.scale_percent", 130)
                        .putString(modeKey, mode)
                        .commit(),
                )
                val localStore = DpisConfigStore(localPrefs)
                val runtimeStore = DpisConfigStore(FakePrefs())

                assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, runtimeStore))

                assertEquals(130, runtimeStore.getTargetFontScalePercent(packageName))
                assertEquals(mode, runtimeStore.getTargetFontApplyMode(packageName))
                assertEquals(mode, runtimeStore.readPackageConfig(packageName).fontApplyMode())
            }
        }
    }

    @Test
    fun publicationPreservesEffectiveModesForScaleOnlyAndInvalidModeRecords() {
        val scales = listOf(50, 100, 115, 300)
        for (scale in scales) {
            for (invalidMode in listOf(false, true)) {
                val packageName = "com.example.scale${scale}_${if (invalidMode) "invalid" else "only"}"
                val localPrefs = FakePrefs()
                val localStore = DpisConfigStore(localPrefs)
                assertTrue(localStore.setTargetFontScalePercent(packageName, scale))
                if (invalidMode) {
                    assertTrue(localPrefs.edit().putString("font.$packageName.mode", "unknown").commit())
                }
                val runtimePrefs = FakePrefs()
                val runtimeStore = DpisConfigStore(runtimePrefs)

                assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, runtimeStore))

                val expected = FontApplyMode.SYSTEM_EMULATION
                assertEquals(expected, runtimeStore.getTargetFontApplyMode(packageName))
                assertEquals(expected, runtimeStore.readPackageConfig(packageName).fontApplyMode())
                assertEquals(
                    expected,
                    ConfigSnapshotLoader.fromStore(runtimeStore).getPackage(packageName)?.targetFontMode,
                )
                assertFalse(localStore.snapshotRuntimeDelivery().containsKey("font.$packageName.mode"))
                val runtimeRaw = runtimeStore.snapshotRuntimeDelivery()
                assertFalse(runtimeRaw.containsKey("font.$packageName.mode"))
                assertFalse(runtimeRaw.containsKey("package_config.$packageName.font.mode"))
                if (invalidMode) {
                    assertEquals("unknown", localPrefs.getString("font.$packageName.mode", null))
                } else {
                    assertFalse(localPrefs.contains("font.$packageName.mode"))
                }
                assertFalse(runtimePrefs.contains("font.$packageName.mode"))
                val beforeReads = runtimePrefs.all.toMap()
                runtimeStore.getTargetFontApplyMode(packageName)
                runtimeStore.readPackageConfig(packageName)
                ConfigSnapshotLoader.fromStore(runtimeStore)
                assertEquals(beforeReads, runtimePrefs.all)
            }
        }

        val packageName = "com.example.explicit_off"
        val localPrefs = FakePrefs()
        val localStore = DpisConfigStore(localPrefs)
        assertTrue(localStore.setTargetFontScalePercent(packageName, 115))
        assertTrue(
            localPrefs
                .edit()
                .putString("package_config.$packageName.font.mode", FontApplyMode.OFF)
                .putString("font.$packageName.mode", FontApplyMode.SYSTEM_EMULATION)
                .commit(),
        )
        val runtimeStore = DpisConfigStore(FakePrefs())

        assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, runtimeStore))

        assertEquals(FontApplyMode.OFF, runtimeStore.getTargetFontApplyMode(packageName))
        assertEquals(FontApplyMode.OFF, runtimeStore.readPackageConfig(packageName).fontApplyMode())
        assertEquals(
            FontApplyMode.OFF,
            ConfigSnapshotLoader.fromStore(runtimeStore).getPackage(packageName)?.targetFontMode,
        )
    }

    @Test
    fun publicationKeepsValidLowerPriorityFontFieldsWhenHigherPriorityValuesAreInvalid() {
        val packageName = "com.example.app"
        val localPrefs = FakePrefs()
        assertTrue(
            localPrefs
                .edit()
                .putString("package_config.$packageName.font.scale_percent", "wrong_type")
                .putString("package_config.$packageName.font.mode", "unknown")
                .putString("package_config.$packageName.font.typeface_id", "  ")
                .putString("font.$packageName.mode", FontApplyMode.OFF)
                .putInt("font.$packageName.scale_percent", 150)
                .putString("font.$packageName.typeface_id", " legacy_font ")
                .commit(),
        )
        val localStore = DpisConfigStore(localPrefs)
        val runtimeStore = DpisConfigStore(FakePrefs())

        assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, runtimeStore))

        assertEquals(150, runtimeStore.getTargetFontScalePercent(packageName))
        assertEquals(FontApplyMode.OFF, runtimeStore.getTargetFontApplyMode(packageName))
        assertEquals("legacy_font", runtimeStore.getTargetTypefaceId(packageName))
    }

    @Test
    fun migrationAndPublicationPreserveExplicitEmptyHookDomainSelection() {
        val packageName = "com.example.app"
        val prefs = FakePrefs()
        assertTrue(
            prefs
                .edit()
                .putString("package_config.$packageName.font.hook_domains", "")
                .putString("font.$packageName.hook_domains", "resources_font")
                .commit(),
        )
        val localStore = DpisConfigStore(prefs)
        assertEquals("", localStore.getPackageFontHookDomainsRaw(packageName))
        assertTrue(localStore.migrateLegacyPackageConfigToAggregated())
        assertTrue(localStore.migratePackageConfigToUserScoped())
        assertEquals("", localStore.getPackageFontHookDomainsRaw(packageName))
        val runtimeStore = DpisConfigStore(FakePrefs())

        assertTrue(RuntimeConfigSnapshotPublisher.publish(localStore, runtimeStore))

        assertEquals("", runtimeStore.getPackageFontHookDomainsRaw(packageName))
        val config = requireNotNull(ConfigSnapshotLoader.fromStore(runtimeStore).getPackage(packageName))
        assertTrue(config.hookDomainOverride.customPathEnabled)
        assertTrue(config.hookDomainOverride.enabledKnownDomains.isEmpty())
    }

    private fun config(widthDp: Int, typefaceId: String) =
        TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.absoluteDp(widthDp),
            ViewportApplyMode.AUTO,
            120,
            FontApplyMode.SYSTEM_EMULATION,
            typefaceId,
            "resources_font",
        )

    private fun template(id: String) = QuickTemplateStore.QuickTemplate(
        id,
        id,
        1000L,
        linkedSetOf<String?>("com.example.app"),
        config(411, "font_template"),
    )
}
