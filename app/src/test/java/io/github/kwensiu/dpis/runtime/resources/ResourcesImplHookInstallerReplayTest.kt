package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.resources.ResourceMetricsEvidence
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pins the diagnostic classification of one `updateConfiguration` replay.
 *
 * The counter answers a question no hook-timing aggregate can: on this replay, did the incoming
 * configuration already carry DPIS's target font scale, or did DPIS still have to rewrite it.
 * That is what decides whether a replay-skip guard could ever be correct.
 */
class ResourcesImplHookInstallerReplayTest {
    @Before
    fun setUp() {
        resetDiagnosticSession()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @After
    fun tearDown() {
        resetDiagnosticSession()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    private fun resetDiagnosticSession() {
        RuntimeTransport.cancel { _ -> ShellResult(0, "") }
        RuntimeTransport.flushForTest()
        RuntimeHotPathEvents.resetForTest()
    }

    @Test
    fun replayBoundaryEvidenceDoesNotRequireStoredMetrics() {
        assertTrue(ResourceMetricsEvidence.observeBoundary("incoming", 1L))
        assertFalse(ResourceMetricsEvidence.observeBoundary("incoming", 0L))
        assertFalse(ResourceMetricsEvidence.observeBoundary("", 1L))
    }

    @Test
    fun classifiesAReplayThatAlreadyCarriesTheTargetScale() {
        installFontTarget(PACKAGE, TARGET_PERCENT)

        val classification = ResourcesImplHookInstaller.classifyConfigurationReplay(
            PACKAGE,
            configuration(fontScale = TARGET_PERCENT / 100.0f),
        )

        assertEquals("font_already_target", classification)
    }

    @Test
    fun classifiesAReplayThatStillNeedsTheRewrite() {
        installFontTarget(PACKAGE, TARGET_PERCENT)

        val classification = ResourcesImplHookInstaller.classifyConfigurationReplay(
            PACKAGE,
            configuration(fontScale = 1.0f),
        )

        assertEquals("font_needs_rewrite", classification)
    }

    @Test
    fun treatsAFloatWithinEpsilonAsAlreadyAtTarget() {
        installFontTarget(PACKAGE, TARGET_PERCENT)

        val classification = ResourcesImplHookInstaller.classifyConfigurationReplay(
            PACKAGE,
            configuration(fontScale = TARGET_PERCENT / 100.0f + 0.00001f),
        )

        assertEquals("font_already_target", classification)
    }

    /** A package without a font decision must not be reported as a rewrite. */
    @Test
    fun classifiesNothingWhenNoFontTargetIsPublished() {
        val classification = ResourcesImplHookInstaller.classifyConfigurationReplay(
            "com.example.none",
            configuration(fontScale = 1.0f),
        )

        assertEquals(null, classification)
    }

    @Test
    fun classifiesANullConfigurationSeparately() {
        assertEquals("null_config", ResourcesImplHookInstaller.classifyConfigurationReplay(PACKAGE, null))
    }

    /** A configured percentage that resolved to "off" carries no target to compare against. */
    @Test
    fun classifiesNothingWhenTheFontRouteIsDisabled() {
        ProcessRuntimeSnapshotRegistry.installFontOnly(PACKAGE, null, FontApplyMode.OFF)

        assertEquals(
            null,
            ResourcesImplHookInstaller.classifyConfigurationReplay(PACKAGE, configuration(1.0f)),
        )
    }

    @Test
    fun fontOnlySameValueReplayIsCountedWhileViewportRouteIsOff() {
        RuntimeTransport.start(
            PACKAGE,
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
        installFontTarget(PACKAGE, TARGET_PERCENT)
        val config = configuration(TARGET_PERCENT / 100.0f)

        ResourcesImplHookInstaller.recordConfigurationReplay(PACKAGE, config)

        assertEquals(
            "font_already_target",
            ResourcesImplHookInstaller.classifyConfigurationReplay(PACKAGE, config),
        )
        assertEquals(TARGET_PERCENT / 100.0f, config.fontScale, 0f)
        assertEquals(
            1L,
            RuntimeHotPathEvents.counterSnapshot()["resources_impl.replay/font_already_target"],
        )
        val route = RuntimeHotPathEvents.performanceSnapshotForTest()["resources_impl.replay"]!!
        assertEquals(1L, route.calls)
        assertEquals(1L, route.kept)
        assertEquals(1L, route.pathCounts["same_value_replay"])
    }
    @Test
    fun disabledFontReplayIsReportedAsAFontRouteSkip() {
        RuntimeTransport.start(
            PACKAGE,
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
        ProcessRuntimeSnapshotRegistry.installFontOnly(PACKAGE, null, FontApplyMode.OFF)

        ResourcesImplHookInstaller.recordConfigurationReplay(PACKAGE, configuration(1.0f))

        val route = RuntimeHotPathEvents.performanceSnapshotForTest()["resources_impl.replay"]!!
        assertEquals(1L, route.calls)
        assertEquals(1L, route.skipped)
        assertEquals(1L, route.skipReasons["font_route_off"])
        assertEquals(1L, route.pathCounts["skip_font_route_off"])
    }

    @Test
    fun unselectedProcessReplayReportsTheMissingFontRoute() {
        RuntimeTransport.start(
            PACKAGE,
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )

        ResourcesImplHookInstaller.recordConfigurationReplay(PACKAGE, configuration(1.0f))

        val route = RuntimeHotPathEvents.performanceSnapshotForTest()["resources_impl.replay"]!!
        assertEquals(1L, route.calls)
        assertEquals(1L, route.skipped)
        assertEquals(1L, route.skipReasons["process_font_route_missing"])
        assertEquals(1L, route.pathCounts["skip_process_font_route_missing"])
        assertEquals(null, RuntimeHotPathEvents.counterSnapshot()["resources_impl.replay/font_already_target"])
    }
    private fun installFontTarget(packageName: String, percent: Int) {
        ProcessRuntimeSnapshotRegistry.installFontOnly(
            packageName,
            percent,
            FontApplyMode.SYSTEM_EMULATION,
        )
    }

    private fun configuration(fontScale: Float): Configuration =
        Configuration().apply { this.fontScale = fontScale }

    private companion object {
        const val PACKAGE = "com.tencent.mobileqq"
        const val TARGET_PERCENT = 139
    }
}
