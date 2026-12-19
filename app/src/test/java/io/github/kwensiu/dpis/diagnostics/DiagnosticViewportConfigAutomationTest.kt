package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.PackageIdentity
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test


class DiagnosticViewportConfigAutomationTest {
    @Test
    fun readsViewportConfigInProcessWithoutWriting() {
        val config = FakeConfig().apply {
            scaleByPackage["com.tencent.mobileqq"] = 109_000
            explicitScalePackages += "com.tencent.mobileqq"
            modeByPackage["com.tencent.mobileqq"] = ViewportApplyMode.COMPAT
            widthByPackage["com.tencent.mobileqq"] = 411
            configuredMembers += "com.tencent.mobileqq"
            visibleConfigs += "com.tencent.mobileqq"
        }

        val result = executeGet(config)

        assertEquals("ok", result.status)
        assertEquals(109, result.scalePercent)
        assertEquals(109_000, result.scaleMilliPercent)
        assertEquals(true, result.scaleExplicit)
        assertEquals(411, result.viewportWidthDp)
        assertEquals(PackageIdentity("com.tencent.mobileqq", 0), result.packageIdentity)
        assertEquals(true, result.configuredPackageMember)
        assertEquals(true, result.hasUserVisibleConfig)
        assertEquals(ViewportApplyMode.COMPAT, result.storedMode)
        assertEquals(ViewportApplyMode.COMPAT, result.effectiveMode)
        assertFalse(config.writeCalled)
        assertEquals(1, config.readCount)
    }

    @Test
    fun reportsFractionalScaleWithoutInventingIntegerPercentOrPresence() {
        val config = FakeConfig().apply {
            scaleByPackage["com.tencent.mobileqq"] = 110_500
        }

        val result = executeGet(config)

        assertEquals(110_500, result.scaleMilliPercent)
        assertNull(result.scalePercent)
        assertEquals(false, result.scaleExplicit)
    }

    @Test
    fun setsAndReadsBackViewportConfigInProcess() {
        val config = FakeConfig().apply {
            scaleByPackage["com.example.other"] = 125_000
            modeByPackage["com.tencent.mobileqq"] = ViewportApplyMode.COMPAT
            widthByPackage["com.tencent.mobileqq"] = 411
            configuredMembers += "com.tencent.mobileqq"
            visibleConfigs += "com.tencent.mobileqq"
        }

        val saved = executeSet(config, 110)
        val readBack = executeGet(config)

        assertEquals("ok", saved.status)
        assertEquals(110, saved.scalePercent)
        assertEquals(110_000, saved.scaleMilliPercent)
        assertEquals(true, saved.scaleExplicit)
        assertEquals(411, saved.viewportWidthDp)
        assertEquals(PackageIdentity("com.tencent.mobileqq", 0), saved.packageIdentity)
        assertEquals(true, saved.configuredPackageMember)
        assertEquals(true, saved.hasUserVisibleConfig)
        assertEquals(ViewportApplyMode.COMPAT, saved.storedMode)
        assertEquals(ViewportApplyMode.COMPAT, saved.effectiveMode)
        assertEquals(saved, readBack)
        assertEquals(125_000, config.scaleByPackage["com.example.other"])
        assertEquals(1, config.writeCount)
        assertEquals(2, config.readCount)
    }

    @Test
    fun productionStoreReadDoesNotChangePersistedStateOrSyncProperties() {
        val packageName = "com.tencent.mobileqq"
        val preferences = FakePrefs()
        val store = DpisConfigStore(preferences)
        assertTrue(store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(109_500)))
        val before = preferences.all
        val syncedPackages = mutableListOf<String>()
        val config = DiagnosticViewportConfigStoreAccess(store) { target, _ ->
            syncedPackages += target
        }

        val result = DiagnosticViewportConfigAutomation.read(
            debugBuild = true,
            packageName = packageName,
            config = config,
        )

        assertEquals(before, preferences.all)
        assertTrue(syncedPackages.isEmpty())
        assertEquals(109_500, result.scaleMilliPercent)
        assertNull(result.scalePercent)
        assertTrue(result.scaleExplicit == true)
        assertEquals(PackageIdentity(packageName, 0), result.packageIdentity)
        assertTrue(result.configuredPackageMember == true)
        assertTrue(result.hasUserVisibleConfig == true)
    }

    @Test
    fun productionStoreSetScopesTheSaveAndRequestsSyncForOnlyThatPackage() {
        val packageName = "com.tencent.mobileqq"
        val otherPackage = "com.example.other"
        val store = DpisConfigStore(FakePrefs())
        assertTrue(store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(109_000)))
        assertTrue(store.setTargetViewportSpec(otherPackage, ViewportTargetSpec.relativeScale(125_000)))
        val syncedPackages = mutableListOf<String>()
        val config = DiagnosticViewportConfigStoreAccess(store) { target, _ ->
            syncedPackages += target
        }

        val result = DiagnosticViewportConfigAutomation.set(
            debugBuild = true,
            packageName = packageName,
            scalePercent = 110,
            config = config,
        )

        assertEquals("ok", result.status)
        assertEquals(110_000, store.getTargetViewportScaleMilliPercent(packageName))
        assertEquals(125_000, store.getTargetViewportScaleMilliPercent(otherPackage))
        assertEquals(listOf(packageName), syncedPackages)
    }

    @Test
    fun rejectsMissingOrOutOfRangeScaleWithoutChangingConfig() {
        val config = FakeConfig()
        val missing = executeSet(config, null)
        val invalid = executeSet(config, 301)

        assertEquals("invalid_scale", missing.status)
        assertEquals("invalid_scale", invalid.status)
        assertTrue(config.scaleByPackage.isEmpty())
        assertEquals(0, config.writeCount)
    }

    @Test
    fun rejectsReleaseCallsWithoutReadingOrWritingConfig() {
        val config = FakeConfig()
        val getResult = DiagnosticViewportConfigAutomation.read(
            debugBuild = false,
            packageName = "com.tencent.mobileqq",
            config = config,
        )
        val setResult = DiagnosticViewportConfigAutomation.set(
            debugBuild = false,
            packageName = "com.tencent.mobileqq",
            scalePercent = 100,
            config = config,
        )

        assertEquals("rejected", getResult.status)
        assertEquals("rejected", setResult.status)
        assertFalse(config.writeCalled)
        assertEquals(0, config.writeCount)
        assertEquals(0, config.readCount)
    }

    @Test
    fun viewportConfigIsAvailableOnlyThroughThePrivateDebugEntry() {
        val debugManifest = read("src/debug/AndroidManifest.xml")
        val mainManifest = read("src/main/AndroidManifest.xml")
        val activity = read(
            "src/main/java/io/github/kwensiu/dpis/diagnostics/DiagnosticViewportConfigActivity.kt",
        )
        val aboutActivity = read("src/main/java/io/github/kwensiu/dpis/about/AboutActivity.kt")
        val aboutContent = read("src/main/java/io/github/kwensiu/dpis/about/ui/AboutContent.kt")
        val screenContent = read(
            "src/main/java/io/github/kwensiu/dpis/diagnostics/ui/DiagnosticViewportConfigContent.kt",
        )
        val component = debugManifest.substringAfter(
            """android:name=".diagnostics.DiagnosticViewportConfigActivity""",
            missingDelimiterValue = "",
        ).substringBefore("/>")

        assertTrue(component.contains("android:exported=\"false\""))
        assertFalse(debugManifest.contains("DiagnosticViewportConfigReceiver"))
        assertFalse(debugManifest.contains("AUTOMATION_VIEWPORT_CONFIG"))
        assertFalse(debugManifest.contains("automationToken"))
        assertFalse(mainManifest.contains("DiagnosticViewportConfigActivity"))
        assertTrue(activity.contains("DiagnosticViewportConfigAutomation.read("))
        assertTrue(activity.contains("DiagnosticViewportConfigAutomation.set("))
        assertFalse(activity.contains("getIntent()"))
        assertFalse(activity.contains("onNewIntent("))
        assertTrue(aboutActivity.contains("BuildConfig.DEBUG"))
        assertTrue(aboutActivity.contains("Intent().setClass(this, DiagnosticViewportConfigActivity::class.java)"))
        assertTrue(aboutActivity.contains("showDebugViewportConfigEntry = BuildConfig.DEBUG"))
        assertTrue(aboutContent.contains("if (showDebugViewportConfigEntry)"))
        assertTrue(screenContent.contains("result = onGet(packageName)"))
        assertTrue(screenContent.contains("onSet(packageName, scalePercent.toIntOrNull())"))
    }

    private fun executeGet(config: FakeConfig) =
        DiagnosticViewportConfigAutomation.read(
            debugBuild = true,
            packageName = "com.tencent.mobileqq",
            config = config,
        )

    private fun executeSet(config: FakeConfig, scalePercent: Int?) =
        DiagnosticViewportConfigAutomation.set(
            debugBuild = true,
            packageName = "com.tencent.mobileqq",
            scalePercent = scalePercent,
            config = config,
        )

    private fun read(relativePath: String) = SourceSmokeTestPaths.read(relativePath)

    private class FakeConfig : DiagnosticViewportConfigAutomation.ConfigAccess {
        val scaleByPackage = mutableMapOf<String, Int>()
        val modeByPackage = mutableMapOf<String, String>()
        val widthByPackage = mutableMapOf<String, Int>()
        val explicitScalePackages = mutableSetOf<String>()
        val configuredMembers = mutableSetOf<String>()
        val visibleConfigs = mutableSetOf<String>()
        var writeCalled = false
        var writeCount = 0
        var readCount = 0

        override fun setViewportScale(packageName: String, scaleMilliPercent: Int): Boolean {
            writeCalled = true
            writeCount++
            scaleByPackage[packageName] = scaleMilliPercent
            explicitScalePackages += packageName
            return true
        }

        override fun readViewportConfig(
            packageName: String,
        ) = DiagnosticViewportConfigAutomation.ViewportConfigSnapshot(
            packageIdentity = PackageIdentity(packageName, 0),
            viewportWidthDp = widthByPackage[packageName],
            scaleMilliPercent = scaleByPackage[packageName],
            scaleExplicit = packageName in explicitScalePackages,
            storedMode = modeByPackage[packageName] ?: ViewportApplyMode.OFF,
            effectiveMode = modeByPackage[packageName] ?: ViewportApplyMode.OFF,
            configuredPackageMember = packageName in configuredMembers,
            hasUserVisibleConfig = packageName in visibleConfigs,
        ).also { readCount++ }
    }
}
