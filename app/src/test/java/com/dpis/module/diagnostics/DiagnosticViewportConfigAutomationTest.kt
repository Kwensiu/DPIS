package com.dpis.module.diagnostics

import com.dpis.module.SourceSmokeTestPaths
import com.dpis.module.config.PackageIdentity
import com.dpis.module.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test


class DiagnosticViewportConfigAutomationTest {
    @Test
    fun setAndGetRoundTripScaleWithoutChangingModeOrOtherPackages() {
        val config = FakeConfig().apply {
            scaleByPackage["com.example.other"] = 125_000
            modeByPackage["com.tencent.mobileqq"] = ViewportApplyMode.COMPAT
            widthByPackage["com.tencent.mobileqq"] = 411
            configuredMembers += "com.tencent.mobileqq"
            visibleConfigs += "com.tencent.mobileqq"
        }

        val saved = executeSet(config, scalePercent = 110)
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
        assertEquals(ViewportApplyMode.COMPAT, config.modeByPackage["com.tencent.mobileqq"])
    }



    @Test
    fun reportsExplicitScalePresenceSeparatelyFromNormalizedScale() {
        val config = FakeConfig().apply {
            scaleByPackage["com.tencent.mobileqq"] = 110_500
            explicitScalePackages += "com.tencent.mobileqq"
        }

        val result = executeGet(config)

        assertEquals("ok", result.status)
        assertNull(result.scalePercent)
        assertEquals(110_500, result.scaleMilliPercent)
        assertEquals(true, result.scaleExplicit)
    }

    @Test
    fun rejectsMissingOrOutOfRangeScaleWithoutChangingConfig() {
        val config = FakeConfig()
        val missing = executeSet(config, scalePercent = null)
        val invalid = executeSet(config, scalePercent = 301)

        assertEquals("invalid_scale", missing.status)
        assertEquals("invalid_scale", invalid.status)
        assertTrue(config.scaleByPackage.isEmpty())
        assertFalse(config.writeCalled)
    }

    @Test
    fun rejectsUnauthorizedAndNonDebugCallsWithoutChangingConfig() {
        val config = FakeConfig()
        val wrongToken = DiagnosticViewportConfigAutomation.execute(
            debugBuild = true,
            action = DiagnosticViewportConfigAutomation.ACTION,
            token = "wrong",
            operation = DiagnosticViewportConfigAutomation.OP_SET,
            packageName = "com.tencent.mobileqq",
            scalePercent = 100,
            config = config,
        )
        val releaseBuild = DiagnosticViewportConfigAutomation.execute(
            debugBuild = false,
            action = DiagnosticViewportConfigAutomation.ACTION,
            token = DiagnosticViewportConfigAutomation.TOKEN,
            operation = DiagnosticViewportConfigAutomation.OP_SET,
            packageName = "com.tencent.mobileqq",
            scalePercent = 100,
            config = config,
        )

        assertEquals("rejected", wrongToken.status)
        assertEquals("rejected", releaseBuild.status)
        assertTrue(config.scaleByPackage.isEmpty())
        assertFalse(config.writeCalled)
        assertTrue(config.modeByPackage.isEmpty())
    }

    @Test
    fun endpointIsExportedOnlyInDebugArtifactsAndChecksTheAutomationToken() {
        val debugManifest = SourceSmokeTestPaths.read("src/debug/AndroidManifest.xml")
        val mainManifest = SourceSmokeTestPaths.read("src/main/AndroidManifest.xml")
        val receiverSource = SourceSmokeTestPaths.read(
            "src/debug/java/com/dpis/module/diagnostics/DiagnosticViewportConfigReceiver.kt",
        )

        assertTrue(debugManifest.contains(".diagnostics.DiagnosticViewportConfigReceiver"))
        assertFalse(mainManifest.contains("DiagnosticViewportConfigReceiver"))
        assertTrue(receiverSource.contains("debugBuild = BuildConfig.DEBUG"))
        assertTrue(receiverSource.contains("DiagnosticViewportConfigAutomation.EXTRA_TOKEN"))
    }

    private fun executeSet(config: FakeConfig, scalePercent: Int?) =
        DiagnosticViewportConfigAutomation.execute(
            debugBuild = true,
            action = DiagnosticViewportConfigAutomation.ACTION,
            token = DiagnosticViewportConfigAutomation.TOKEN,
            operation = DiagnosticViewportConfigAutomation.OP_SET,
            packageName = "com.tencent.mobileqq",
            scalePercent = scalePercent,
            config = config,
        )

    private fun executeGet(config: FakeConfig) =
        DiagnosticViewportConfigAutomation.execute(
            debugBuild = true,
            action = DiagnosticViewportConfigAutomation.ACTION,
            token = DiagnosticViewportConfigAutomation.TOKEN,
            operation = DiagnosticViewportConfigAutomation.OP_GET,
            packageName = "com.tencent.mobileqq",
            scalePercent = null,
            config = config,
        )

    private class FakeConfig : DiagnosticViewportConfigAutomation.ConfigAccess {
        val scaleByPackage = mutableMapOf<String, Int>()
        val modeByPackage = mutableMapOf<String, String>()
        val widthByPackage = mutableMapOf<String, Int>()
        val explicitScalePackages = mutableSetOf<String>()
        val configuredMembers = mutableSetOf<String>()
        val visibleConfigs = mutableSetOf<String>()
        var writeCalled = false

        override fun setViewportScale(packageName: String, scaleMilliPercent: Int): Boolean {
            writeCalled = true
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
        )
    }


}
