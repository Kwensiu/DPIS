package io.github.kwensiu.dpis.config

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.templates.QuickTemplateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalSnapshotTest {
    @Test
    fun reportsFailureWhenViewportWidthCommitFails() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        assertTrue(store.setTargetViewportWidthDp("bin.mt.plus.canary", 360))
        prefs.setCommitResult(false)

        assertFalse(store.setTargetViewportWidthDp("bin.mt.plus.canary", 320))
        assertEquals(
            360,
            store.getTargetViewportWidthDp("bin.mt.plus.canary"),
        )
    }

    @Test
    fun reportsFailureWhenViewportWidthClearCommitFails() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        assertTrue(store.setTargetViewportWidthDp("bin.mt.plus.canary", 360))
        prefs.setCommitResult(false)

        assertFalse(store.clearTargetViewportWidthDp("bin.mt.plus.canary"))
        assertEquals(
            360,
            store.getTargetViewportWidthDp("bin.mt.plus.canary"),
        )
    }

    @Test
    fun disablesSystemServerHooksByDefault() {
        val store = DpisConfigStore(FakePrefs())

        assertTrue(store.isSystemServerHooksEnabled())
    }

    @Test
    fun enablesSystemServerSafeModeByDefault() {
        val store = DpisConfigStore(FakePrefs())

        assertTrue(store.isSystemServerSafeModeEnabled())
    }

    @Test
    fun updatesSystemServerGlobalToggles() {
        val store = DpisConfigStore(FakePrefs())

        assertTrue(store.setSystemServerHooksEnabled(false))
        assertTrue(store.setSystemServerSafeModeEnabled(false))
        assertFalse(store.isSystemServerHooksEnabled())
        assertFalse(store.isSystemServerSafeModeEnabled())
    }

    @Test
    fun disablesGlobalLogsByDefault() {
        val store = DpisConfigStore(FakePrefs())

        assertFalse(store.isGlobalLogEnabled())
    }

    @Test
    fun updatesGlobalLogToggle() {
        val store = DpisConfigStore(FakePrefs())

        assertTrue(store.setGlobalLogEnabled(false))
        assertFalse(store.isGlobalLogEnabled())
    }

    @Test
    fun notificationPreferencesDefaultOnPersistIndependentlyAndReload() {
        val preferences = FakePrefs()
        val store = DpisConfigStore(preferences)

        assertTrue(store.notificationsEnabled)
        assertTrue(store.scopeStopNotificationsEnabled)
        assertTrue(store.hookReloadNotificationsEnabled)
        assertTrue(store.diagnosticForegroundNotificationEnabled)

        assertTrue(store.setNotificationsEnabled(false))
        assertTrue(store.setScopeStopNotificationsEnabled(false))
        assertTrue(store.setHookReloadNotificationsEnabled(false))
        assertTrue(store.setDiagnosticForegroundNotificationEnabled(false))

        val reloaded = DpisConfigStore(preferences)
        assertFalse(reloaded.notificationsEnabled)
        assertFalse(reloaded.scopeStopNotificationsEnabled)
        assertFalse(reloaded.hookReloadNotificationsEnabled)
        assertFalse(reloaded.diagnosticForegroundNotificationEnabled)
    }

    @Test
    fun diagnosticActionSettingsDefaultGloballyAndPersistAfterReload() {
        val preferences = FakePrefs()
        val store = DpisConfigStore(preferences)

        assertTrue(store.diagnosticRestartAppEnabled)
        assertTrue(store.diagnosticBackToStopEnabled)
        assertFalse(store.diagnosticDurationEnabled)
        assertEquals(30, store.diagnosticDurationSeconds)

        assertTrue(store.setDiagnosticRestartAppEnabled(false))
        assertTrue(store.setDiagnosticBackToStopEnabled(false))
        assertTrue(store.setDiagnosticDurationEnabled(true))
        assertTrue(store.setDiagnosticDurationSeconds(120))

        val reloaded = DpisConfigStore(preferences)
        assertFalse(reloaded.diagnosticRestartAppEnabled)
        assertFalse(reloaded.diagnosticBackToStopEnabled)
        assertTrue(reloaded.diagnosticDurationEnabled)
        assertEquals(120, reloaded.diagnosticDurationSeconds)
    }

    @Test
    fun diagnosticCacheRetentionPersistsEachSupportedOption() {
        val preferences = FakePrefs()
        val store = DpisConfigStore(preferences)

        assertEquals(7, store.diagnosticCacheRetentionDays)
        for (days in listOf(0, 3, 7, 30)) {
            assertTrue(store.setDiagnosticCacheRetentionDays(days))
            assertEquals(days, DpisConfigStore(preferences).diagnosticCacheRetentionDays)
        }
    }

    @Test
    fun failedRetentionWriteRestoresTheLastSavedValueBeforeAnotherSettingCommits() {
        val preferences = FakePrefs()
        val store = DpisConfigStore(preferences)
        assertTrue(store.setDiagnosticCacheRetentionDays(3))
        preferences.setCommitResultsApplyingBeforeFailure(false, false)

        assertFalse(store.setDiagnosticCacheRetentionDays(30))
        assertEquals(3, store.diagnosticCacheRetentionDays)
        assertTrue(store.setDiagnosticDurationEnabled(true))
        assertEquals(3, DpisConfigStore(preferences).diagnosticCacheRetentionDays)
    }

    @Test
    fun rejectedRetentionDoesNotOverrideTheDefaultOrFallbackOnReopen() {
        val preferences = FakePrefs()
        val fallback = FakePrefs()
        val store = DpisConfigStore(preferences, fallback)
        preferences.setCommitResultsApplyingBeforeFailure(false, true)

        assertFalse(store.setDiagnosticCacheRetentionDays(30))
        assertEquals(7, store.diagnosticCacheRetentionDays)
        assertTrue(DpisConfigStore(fallback).setDiagnosticCacheRetentionDays(0))
        assertEquals(0, DpisConfigStore(preferences, fallback).diagnosticCacheRetentionDays)
        assertTrue(store.setDiagnosticCacheRetentionDays(30))
        assertEquals(30, store.diagnosticCacheRetentionDays)
    }

    @Test
    fun unsupportedDiagnosticCacheRetentionDoesNotReplaceSavedValue() {
        val preferences = FakePrefs()
        val store = DpisConfigStore(preferences)
        assertTrue(store.setDiagnosticCacheRetentionDays(3))

        for (days in listOf(14, -1, 31)) {
            assertFalse("Unsupported retention: $days", store.setDiagnosticCacheRetentionDays(days))
            assertEquals(3, DpisConfigStore(preferences).diagnosticCacheRetentionDays)
        }
    }

    @Test
    fun diagnosticCacheRetentionFallsBackWhenStoredValueIsUnsupported() {
        val preferences = FakePrefs()
        preferences.edit().putInt(ConfigPreferenceKeys.DIAGNOSTIC_CACHE_RETENTION_DAYS, 14).commit()

        assertEquals(7, DpisConfigStore(preferences).diagnosticCacheRetentionDays)
    }

    @Test
    fun startupDisclaimerRequiresExplicitAcceptance() {
        val store = DpisConfigStore(FakePrefs())

        assertFalse(store.isStartupDisclaimerAccepted)
        assertTrue(store.setStartupDisclaimerAccepted(true))
        assertTrue(store.isStartupDisclaimerAccepted)
    }

    @Test
    fun storeReadsOnlyItsOwnPreferences() {
        val localPrefs = FakePrefs()
        val remotePrefs = FakePrefs()
        remotePrefs.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, setOf("com.max.xiaoheihe"))
            .putInt("font.com.max.xiaoheihe.scale_percent", 165)
            .putBoolean(DpisConfigStore.KEY_GLOBAL_LOG_ENABLED, true)
            .commit()
        val store = DpisConfigStore(localPrefs)

        assertFalse(store.getConfiguredPackages().contains("com.max.xiaoheihe"))
        assertNull(store.getTargetFontScalePercent("com.max.xiaoheihe"))
        assertFalse(store.isGlobalLogEnabled())
    }

    @Test
    fun storeWritesOnlyItsOwnPreferences() {
        val localPrefs = FakePrefs()
        val remotePrefs = FakePrefs()
        val store = DpisConfigStore(localPrefs)

        assertTrue(store.setTargetFontScalePercent("com.max.xiaoheihe", 150))
        assertTrue(store.setTargetViewportWidthDp("com.max.xiaoheihe", 360))
        assertTrue(store.setStartupDisclaimerAccepted(true))
        assertTrue(store.setInterfaceScalePercent(73))

        assertEquals(150, store.getTargetFontScalePercent("com.max.xiaoheihe"))
        assertEquals(360, store.getTargetViewportWidthDp("com.max.xiaoheihe"))
        assertTrue(store.isStartupDisclaimerAccepted)
        assertEquals(73, store.interfaceScalePercent)
        assertTrue(remotePrefs.all.isEmpty())
    }

    @Test
    fun localOnlyUiStateUsesExplicitLocalPreferences() {
        val remotePrefs = FakePrefs()
        val localPrefs = FakePrefs()
        val store = DpisConfigStore(remotePrefs, null, null, localPrefs)

        assertTrue(store.setTargetFontScalePercent("com.max.xiaoheihe", 150))
        assertTrue(store.setInterfaceScalePercent(73))
        assertTrue(store.setStartupDisclaimerAccepted(true))

        assertEquals(150, store.getTargetFontScalePercent("com.max.xiaoheihe"))
        assertEquals(73, store.interfaceScalePercent)
        assertTrue(store.isStartupDisclaimerAccepted)
        assertTrue(remotePrefs.all.containsKey("font.com.max.xiaoheihe.scale_percent"))
        assertFalse(remotePrefs.all.containsKey(DpisConfigStore.KEY_INTERFACE_SCALE_PERCENT))
        assertFalse(remotePrefs.all.containsKey(DpisConfigStore.KEY_STARTUP_DISCLAIMER_ACCEPTED))
        assertEquals(73, localPrefs.getInt(DpisConfigStore.KEY_INTERFACE_SCALE_PERCENT, 0))
        assertTrue(localPrefs.getBoolean(DpisConfigStore.KEY_STARTUP_DISCLAIMER_ACCEPTED, false))
    }

    @Test
    fun snapshotAllUsesOnlyCurrentStoreValues() {
        val prefs = FakePrefs()
        prefs.edit()
            .putBoolean(DpisConfigStore.KEY_GLOBAL_LOG_ENABLED, true)
            .putBoolean(DpisConfigStore.KEY_STARTUP_DISCLAIMER_ACCEPTED, true)
            .putInt("viewport.com.max.xiaoheihe.width_dp", 420)
            .putString("font.library.entries", "[{\"id\":\"font_abcd1234\"}]")
            .commit()
        val store = DpisConfigStore(prefs)

        val snapshot = store.snapshotAll()

        assertEquals(true, snapshot[DpisConfigStore.KEY_GLOBAL_LOG_ENABLED])
        assertEquals(420, snapshot["viewport.com.max.xiaoheihe.width_dp"])
        assertEquals("[{\"id\":\"font_abcd1234\"}]", snapshot["font.library.entries"])
        assertEquals(true, snapshot[DpisConfigStore.KEY_STARTUP_DISCLAIMER_ACCEPTED])
    }

    @Test
    fun configuredScaleOnlyPackagesSnapshotTheirEffectiveFontModeWithoutWritingBackfill() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        val scales = listOf(50, 100, 115, 300)
        for (scale in scales) {
            assertTrue(store.setTargetFontScalePercent("com.example.scale$scale", scale))
            val invalidPackage = "com.example.invalid$scale"
            assertTrue(store.setTargetFontScalePercent(invalidPackage, scale))
            assertTrue(prefs.edit().putInt("font.$invalidPackage.mode", 1).commit())
        }
        assertTrue(store.setTargetFontScalePercent("com.example.off", 115))
        assertTrue(prefs.edit().putString("font.com.example.off.mode", FontApplyMode.OFF).commit())
        val beforeRead = prefs.all.toMap()

        val snapshot = ConfigSnapshotLoader.fromStore(store)

        for (scale in scales) {
            for (packageName in listOf("com.example.scale$scale", "com.example.invalid$scale")) {
                val effectiveMode = store.getTargetFontApplyMode(packageName)
                assertEquals(FontApplyMode.SYSTEM_EMULATION, effectiveMode)
                assertEquals(effectiveMode, store.readPackageConfig(packageName).fontApplyMode())
                assertEquals(effectiveMode, snapshot.getPackage(packageName)?.targetFontMode)
                assertEquals(scale, snapshot.getPackage(packageName)?.targetFontScalePercent)
            }
        }
        assertEquals(FontApplyMode.OFF, snapshot.getPackage("com.example.off")?.targetFontMode)
        assertEquals(beforeRead, prefs.all)
    }

    @Test
    fun runtimeSnapshotRetainsValidFontModesAndFiltersUnknownModesInBothNamespaces() {
        val packageName = "com.example.app"
        for (modeKey in listOf("package_config.$packageName.font.mode", "font.$packageName.mode")) {
            for (mode in listOf(FontApplyMode.OFF, FontApplyMode.SYSTEM_EMULATION, FontApplyMode.FIELD_REWRITE)) {
                val prefs = FakePrefs()
                assertTrue(prefs.edit().putString(modeKey, mode).commit())

                assertEquals(mode, DpisConfigStore(prefs).snapshotRuntimeDelivery()[modeKey])
            }
            val prefs = FakePrefs()
            assertTrue(prefs.edit().putString(modeKey, "unknown").commit())

            assertFalse(DpisConfigStore(prefs).snapshotRuntimeDelivery().containsKey(modeKey))
        }
    }

    @Test
    fun snapshotRuntimeDeliveryExcludesLocalOnlyUiStateAndTemplates() {
        val remotePrefs = FakePrefs()
        remotePrefs.edit()
            .putBoolean(DpisConfigStore.KEY_STARTUP_DISCLAIMER_ACCEPTED, true)
            .putInt(DpisConfigStore.KEY_INTERFACE_SCALE_PERCENT, 73)
            .putString("default_config.font.typeface_id", "remote_default_font")
            .putStringSet(QuickTemplateStore.KEY_TEMPLATE_IDS, setOf("template_a"))
            .putString("template.template_a.name", "Remote")
            .putBoolean(DpisConfigStore.KEY_GLOBAL_LOG_ENABLED, true)
            .commit()
        val store = DpisConfigStore(remotePrefs)

        val snapshot = store.snapshotRuntimeDelivery()

        assertFalse(snapshot.containsKey(DpisConfigStore.KEY_STARTUP_DISCLAIMER_ACCEPTED))
        assertFalse(snapshot.containsKey(DpisConfigStore.KEY_INTERFACE_SCALE_PERCENT))
        assertFalse(snapshot.containsKey("default_config.font.typeface_id"))
        assertFalse(snapshot.containsKey(QuickTemplateStore.KEY_TEMPLATE_IDS))
        assertFalse(snapshot.containsKey("template.template_a.name"))
        assertEquals(true, snapshot[DpisConfigStore.KEY_GLOBAL_LOG_ENABLED])
    }
}
