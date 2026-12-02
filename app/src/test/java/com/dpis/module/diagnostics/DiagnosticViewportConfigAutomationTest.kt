package com.dpis.module.diagnostics

import com.dpis.module.SourceSmokeTestPaths
import com.dpis.module.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticViewportConfigAutomationTest {
    @Test
    fun setAndGetRoundTripScaleWithoutChangingModeOrOtherPackages() {
        val config = FakeConfig().apply {
            scaleByPackage["com.example.other"] = 125_000
            modeByPackage["com.tencent.mobileqq"] = ViewportApplyMode.COMPAT
        }

        val saved = executeSet(config, scalePercent = 110)
        val readBack = executeGet(config)

        assertEquals("ok", saved.status)
        assertEquals(110, saved.scalePercent)
        assertEquals(ViewportApplyMode.COMPAT, saved.storedMode)
        assertEquals(ViewportApplyMode.COMPAT, saved.effectiveMode)
        assertEquals(saved, readBack)
        assertEquals(125_000, config.scaleByPackage["com.example.other"])
        assertEquals(ViewportApplyMode.COMPAT, config.modeByPackage["com.tencent.mobileqq"])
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
        var writeCalled = false

        override fun setViewportScale(packageName: String, scaleMilliPercent: Int): Boolean {
            writeCalled = true
            scaleByPackage[packageName] = scaleMilliPercent
            return true
        }

        override fun viewportScaleMilliPercent(packageName: String): Int? =
            scaleByPackage[packageName]

        override fun storedViewportMode(packageName: String): String? =
            modeByPackage[packageName]

        override fun effectiveViewportMode(packageName: String): String? =
            modeByPackage[packageName]
    }

}
