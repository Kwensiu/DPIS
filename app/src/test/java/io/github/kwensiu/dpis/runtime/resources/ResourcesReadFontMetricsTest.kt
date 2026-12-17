package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.ComposeResourcesFontEvidence
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.putCompatViewport
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadFallback
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ResourcesReadFontMetricsTest {
    private fun currentRouteGeneration(packageName: String): Long =
        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L

    private fun stateFor(
        packageName: String,
        targetSpec: ViewportTargetSpec,
    ): VirtualDisplayOverride.Result? = VirtualDisplayState.getForTarget(
        packageName,
        targetSpec,
        null,
        currentRouteGeneration(packageName),
    )
    @Test
    fun storedMetricsNormalizeDensityWithoutReplacingTheirOwnerPixels() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        putCompatViewport(prefs, 800)
        val config = Configuration().apply {
            densityDpi = 404
            fontScale = 1f
        }
        val stored = DisplayMetrics().apply {
            densityDpi = 404
            density = 2.73375f
            writeScaledDensity(2.73375f)
            widthPixels = 720
            heightPixels = 1400
        }
        val resources = StoredResources(StoredImplementation(stored))
        assertEquals(720, ResourcesImplStoredMetrics.snapshot(resources)?.widthPixels)
        recordStoredTarget()
        val result = DisplayMetrics()

        ResourcesReadFallback.apply(
            resources, result, config, PACKAGE_NAME, true, store,
            viewportScope = ViewportSourceSnapshot.SCOPE_WINDOW,
        )

        assertEquals(404, result.densityDpi)
        assertEquals(404f / 160f, result.density, 0.0001f)
        assertEquals(404f / 160f, result.readScaledDensity(), 0.0001f)
        assertEquals(720, result.widthPixels)
        assertEquals(1400, result.heightPixels)
    }

    @Test
    fun storedMetricsHonorFontTargetAndCurrentOwnerSuppressionOnRepeatedReads() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        putCompatViewport(prefs, 800)
        store.setTargetFontScalePercent(PACKAGE_NAME, 150)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.FIELD_REWRITE)
        val config = Configuration().apply {
            densityDpi = 404
            fontScale = 1.5f
        }
        val stored = DisplayMetrics().apply {
            densityDpi = 404
            density = 404f / 160f
            writeScaledDensity(density * 1.25f)
            widthPixels = 720
            heightPixels = 1400
        }
        val resources = StoredResources(StoredImplementation(stored))
        assertEquals(720, ResourcesImplStoredMetrics.snapshot(resources)?.widthPixels)
        val evidence = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false),
            1.5f, 3f, 4.5f, 1.5f, true,
        )
        ResourcesFontScheduler.observe(
            PACKAGE_NAME, "stored-owner", resources, evidence, 1.5f, 1.5f,
            System.currentTimeMillis(),
        )
        recordStoredTarget(
            targetFontPercent = 150,
            fontMode = FontApplyMode.FIELD_REWRITE,
        )
        val result = DisplayMetrics()

        ResourcesReadFallback.apply(
            resources, result, config, PACKAGE_NAME, true, store,
            metricsTargetFontOverrideEnabled = true,
        )
        assertEquals(404f / 160f * 1.5f, result.readScaledDensity(), 0.0001f)

        repeat(2) {
            ResourcesReadFallback.apply(resources, result, config, PACKAGE_NAME, true, store)
            assertEquals(404, result.densityDpi)
            assertEquals(404f / 160f, result.density, 0.0001f)
            assertEquals(404f / 160f, result.readScaledDensity(), 0.0001f)
            assertEquals(720, result.widthPixels)
            assertEquals(1400, result.heightPixels)
        }
    }

    private fun recordStoredTarget(
        targetFontPercent: Int? = null,
        fontMode: String = FontApplyMode.OFF,
    ) {
        val generation = ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(800),
            ViewportApplyMode.COMPAT,
            targetFontPercent,
            fontMode,
            viewportEnabled = true,
            systemHooksEnabled = false,
        )!!.generation
        SettledResourceState.recordSettledTarget(
            PACKAGE_NAME,
            generation,
            ViewportOverride.Result(428, 874, 428, 404),
        )
    }

    private class StoredResources(val mResourcesImpl: StoredImplementation)

    private class StoredImplementation(val mMetrics: DisplayMetrics)

    @Test
    fun fontOnlySystemEmulationPathDoesNotReenterViewportDecision() {
        assertTrue(
            ResourcesReadHooker.shouldUseFontOnlyMetricsPath(
                viewportReadHandlingEnabled = false,
                metricsTargetFontOverrideEnabled = true,
            ),
        )
        assertFalse(
            ResourcesReadHooker.shouldUseFontOnlyMetricsPath(
                viewportReadHandlingEnabled = true,
                metricsTargetFontOverrideEnabled = true,
            ),
        )
        assertFalse(
            ResourcesReadHooker.shouldUseFontOnlyMetricsPath(
                viewportReadHandlingEnabled = false,
                metricsTargetFontOverrideEnabled = false,
            ),
        )
    }

    @Before
    fun setUp() {
        ResourcesReadHooker.resetHotPathSamplerForTest()
    }

    @After
    fun tearDown() {
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        ResourcesReadHooker.resetHotPathSamplerForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ViewportConfigurationScope.resetReflectionCacheForTest()
        VirtualDisplayState.resetForHotReload()
        ResourcesFontScheduler.clearForTest()
        ResourcesMetricsReadReuse.clearForTest()
        SettledResourceState.clearForTest()
        ResourcesImplStoredMetrics.resetForTest()
    }

    @Test
    fun chromeResourcesReadConfigurationAppliesCompatViewport() {
        val config = Configuration()
        config.densityDpi = 374
        config.screenWidthDp = 1001
        config.screenHeightDp = 462
        config.smallestScreenWidthDp = 462
        config.fontScale = 1.15f
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        val targetSpec = ViewportTargetSpec.relativeScale(200000)
        store.setTargetViewportSpec(WebApkRuntimeOwnerBridge.CHROME_PACKAGE, targetSpec)
        store.setTargetViewportApplyMode(
            WebApkRuntimeOwnerBridge.CHROME_PACKAGE,
            ViewportApplyMode.COMPAT,
        )
        ProcessRuntimeSnapshotRegistry.installLegacy(
            WebApkRuntimeOwnerBridge.CHROME_PACKAGE,
            targetSpec,
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            viewportEnabled = true,
            systemHooksEnabled = false,
        )
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            1001,
            462,
            462,
            374,
            2340,
            1080,
        )
        VirtualDisplayState.publish(
            WebApkRuntimeOwnerBridge.CHROME_PACKAGE,
            targetSpec,
            source,
            ViewportOverride.Result(2002, 924, 924, 187),
            VirtualDisplayOverride.Result(2002, 924, 924, 187, 2340, 1080),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(WebApkRuntimeOwnerBridge.CHROME_PACKAGE),
        )

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            null,
            config,
            WebApkRuntimeOwnerBridge.CHROME_PACKAGE,
            store,
            "ResourcesRead(getConfiguration)",
            false,
            true,
            true,
            HookRuntimePolicy.fromStore(store),
        )

        assertEquals(2002, config.screenWidthDp)
        assertEquals(924, config.screenHeightDp)
        assertEquals(924, config.smallestScreenWidthDp)
        assertEquals(374, config.densityDpi)
    }

    @Test
    fun composeResourcesSuppressionDowngradesResourcesFontScale() {
        val plan = Arbitration.resolveDomainPlan(true, false)
        val evidence = ComposeResourcesFontEvidence.summarize(
            plan,
            1.5f,
            3.0f,
            4.5f,
            1.5f,
            true,
        )
        val config = Configuration()
        config.densityDpi = 480
        config.fontScale = 1.5f
        val prefs = FakePrefs()
        prefs.edit().putInt("font.$PACKAGE_NAME.scale_percent", 150).commit()
        val store = DpisConfigStore(prefs)

        val resources = Any()
        ResourcesFontScheduler.observe(
            PACKAGE_NAME,
            "root-a",
            resources,
            evidence,
            1.5f,
            1.5f,
            System.currentTimeMillis(),
        )

        ResourcesReadHooker.applyConfigurationOverride(
            resources,
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(1.0f, config.fontScale, 0.0001f)
    }

    @Test
    fun metricsUseSuppressedComposeResourcesFontScale() {
        val plan = Arbitration.resolveDomainPlan(true, false)
        val evidence = ComposeResourcesFontEvidence.summarize(
            plan,
            1.5f,
            3.0f,
            4.5f,
            1.5f,
            true,
        )
        val resources = Any()
        ResourcesFontScheduler.observe(
            PACKAGE_NAME,
            "root-a",
            resources,
            evidence,
            1.5f,
            1.5f,
            System.currentTimeMillis(),
        )
        val config = Configuration()
        config.densityDpi = 480
        config.fontScale = 1.5f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(4.5f)

        ResourcesReadHooker.applyMetricsOverride(resources, metrics, config, PACKAGE_NAME)

        assertEquals(3.0f, metrics.readScaledDensity(), 0.0001f)
    }

    @Test
    fun metricsResourcesFontConflictUsesEventGate() {
        val resources = Any()
        val store = DpisConfigStore(FakePrefs())
        store.setTargetFontScalePercent(PACKAGE_NAME, 140)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.FIELD_REWRITE)
        val baseConfig = Configuration()
        baseConfig.densityDpi = 480
        baseConfig.fontScale = 1.0f
        val baseMetrics = DisplayMetrics()
        baseMetrics.densityDpi = 480
        baseMetrics.density = 3.0f
        baseMetrics.writeScaledDensity(3.0f)
        val targetConfig = Configuration()
        targetConfig.densityDpi = 480
        targetConfig.fontScale = 1.4f
        val targetMetrics = DisplayMetrics()
        targetMetrics.densityDpi = 480
        targetMetrics.density = 3.0f
        targetMetrics.writeScaledDensity(4.2f)

        ResourcesReadHooker.applyMetricsOverride(
            resources,
            baseMetrics,
            baseConfig,
            PACKAGE_NAME,
            store,
        )
        ResourcesReadHooker.applyMetricsOverride(
            resources,
            targetMetrics,
            targetConfig,
            PACKAGE_NAME,
            store,
        )

        assertEquals(3.0f, baseMetrics.readScaledDensity(), 0.0001f)
        assertEquals(4.2f, targetMetrics.readScaledDensity(), 0.0001f)
    }

    @Test
    fun configurationReadUsesEventGatedTargetFontScale() {
        val resources = Any()
        val store = DpisConfigStore(FakePrefs())
        store.setTargetFontScalePercent(PACKAGE_NAME, 140)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.FIELD_REWRITE)
        val config = Configuration()
        config.densityDpi = 480
        config.fontScale = 1.0f

        ResourcesFontScheduler.observeResourcesFontScale(resources, PACKAGE_NAME, 1.0f, 1.4f)
        ResourcesFontScheduler.observeResourcesFontScale(resources, PACKAGE_NAME, 1.4f, 1.4f)
        ResourcesReadHooker.applyConfigurationOverride(
            resources,
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(1.4f, config.fontScale, 0.0001f)
    }

    @Test
    fun systemModeConfigurationReadDoesNotForceTargetFontScale() {
        val resources = Any()
        val store = DpisConfigStore(FakePrefs())
        store.setTargetFontScalePercent(PACKAGE_NAME, 140)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.SYSTEM_EMULATION)
        val config = Configuration()
        config.densityDpi = 480
        config.fontScale = 1.3f

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            resources,
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
            false,
            true,
            false,
            HookRuntimePolicy.fromStore(store),
        )

        assertEquals(1.3f, config.fontScale, 0.0001f)
    }

    @Test
    fun systemModeMetricsReadKeepsTargetScaledDensityWithoutConfigurationWrite() {
        val resources = Any()
        val store = DpisConfigStore(FakePrefs())
        store.setTargetFontScalePercent(PACKAGE_NAME, 140)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.SYSTEM_EMULATION)
        val config = Configuration()
        config.densityDpi = 480
        config.fontScale = 1.3f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(4.2f)

        ResourcesReadHooker.applyMetricsOverrideForTest(
            resources,
            metrics,
            config,
            PACKAGE_NAME,
            false,
            store,
            true,
            true,
        )

        assertEquals(1.3f, config.fontScale, 0.0001f)
        assertEquals(480, metrics.densityDpi)
        assertEquals(3.0f, metrics.density, 0.0001f)
        assertEquals(4.2f, metrics.readScaledDensity(), 0.0001f)
    }

    @Test
    fun configurationDensitySourceUsesEventGatedTargetFontScale() {
        val resources = Any()
        val store = DpisConfigStore(FakePrefs())
        store.setTargetFontScalePercent(PACKAGE_NAME, 140)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.FIELD_REWRITE)
        val config = Configuration()
        config.densityDpi = 480
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)

        ResourcesFontScheduler.observeResourcesFontScale(resources, PACKAGE_NAME, 1.0f, 1.4f)
        ResourcesFontScheduler.observeResourcesFontScale(resources, PACKAGE_NAME, 1.4f, 1.4f)
        ResourcesReadHooker.applyConfigurationOverride(
            resources,
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )
        ResourcesReadHooker.applyMetricsOverride(
            resources,
            metrics,
            config,
            PACKAGE_NAME,
            store,
        )

        assertEquals(1.4f, config.fontScale, 0.0001f)
        assertEquals(4.2f, metrics.readScaledDensity(), 0.0001f)
    }

    @Test
    fun fontOnlyConfigurationReadDoesNotApplyViewportTarget() {
        val resources = Any()
        val prefs = FakePrefs()
        putCompatViewport(prefs, 800)
        val store = DpisConfigStore(prefs)
        store.setTargetFontScalePercent(PACKAGE_NAME, 140)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.FIELD_REWRITE)
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            resources,
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
            false,
            false,
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(736, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
        assertEquals(1.4f, config.fontScale, 0.0001f)
        assertNull(stateFor(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(800)))
    }

    @Test
    fun fontOnlyMetricsReadDoesNotReuseVirtualDisplayState() {
        val resources = Any()
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(800),
            ViewportSourceSnapshot.systemDisplayInfo(800, 1636, 800, 480, 1080, 2209),
            ViewportOverride.Result(800, 1636, 800, 216),
            VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(PACKAGE_NAME),
        )
        val store = DpisConfigStore(FakePrefs())
        store.setTargetFontScalePercent(PACKAGE_NAME, 140)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.FIELD_REWRITE)
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 800
        config.screenHeightDp = 1636
        config.smallestScreenWidthDp = 800
        config.fontScale = 1.4f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208

        ResourcesReadHooker.applyMetricsOverrideForTest(
            resources,
            metrics,
            config,
            PACKAGE_NAME,
            false,
            store,
            false,
        )

        assertEquals(480, metrics.densityDpi)
        assertEquals(3.0f, metrics.density, 0.0001f)
        assertEquals(4.2f, metrics.readScaledDensity(), 0.0001f)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)
    }
    @Test
    fun offFontReadWithoutASelectedProcessRouteIsCountedAsSkip() {
        startDiagnosticCapture()
        try {
            ProcessRuntimeSnapshotRegistry.installFontOnly(
                "com.example.other",
                140,
                FontApplyMode.SYSTEM_EMULATION,
            )
            val store = DpisConfigStore(FakePrefs()).also {
                it.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.OFF)
            }
            assertEquals(0f, FontScaleOverride.targetFactorForResources(store, PACKAGE_NAME), 0f)
            val resourceScope = Any()
            val resolution = FontScaleOverride.resolveForResources(
                resourceScope,
                store,
                PACKAGE_NAME,
                1.4f,
            )
            assertFalse(resolution.changed)
            assertNull(ProcessRuntimeSnapshotRegistry.forPackage(PACKAGE_NAME))
            assertFalse(ResourcesFontScheduler.hasActiveMetricsSuppression(resourceScope, PACKAGE_NAME))

            val config = Configuration().apply {
                densityDpi = 480
                fontScale = 1.4f
            }
            val metrics = DisplayMetrics().apply {
                densityDpi = 480
                density = 3f
                writeScaledDensity(4.2f)
                widthPixels = 1080
                heightPixels = 2208
            }
            FontMetricsRead.apply(resourceScope, metrics, config, PACKAGE_NAME, store, true)

            assertEquals(480, metrics.densityDpi)
            assertEquals(3f, metrics.density, 0.0001f)
            assertEquals(4.2f, metrics.readScaledDensity(), 0.0001f)
            val routes = RuntimeHotPathEvents.performanceSnapshotForTest()
            assertEquals(1L, routes["font.resources.snapshot"]!!.pathCounts["route_snapshot_missing"])
            assertEquals(1L, routes["font.resources.resolve"]!!.pathCounts["store_fallback_same_value"])
            val apply = routes["font.resources.metrics.apply"]!!
            assertEquals(
                "calls=${apply.calls}, skipped=${apply.skipped}, kept=${apply.kept}, " +
                        "reasons=${apply.skipReasons}, paths=${apply.pathCounts}",
                1L,
                apply.skipped,
            )
            assertEquals(1L, apply.skipReasons["font_off"])
            assertEquals(1L, apply.pathCounts["skip_font_off"])
            assertNull(apply.pathCounts["write_attempt"])
        } finally {
            resetDiagnosticCapture()
        }
    }

    @Test
    fun fontOnlyMetricsWriteChanges486To480AndCountsTheSameValueReplay() {
        startDiagnosticCapture()
        try {
            val store = DpisConfigStore(FakePrefs()).also {
                it.setTargetFontScalePercent(PACKAGE_NAME, 120)
                it.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.SYSTEM_EMULATION)
            }
            ProcessRuntimeSnapshotRegistry.installFontOnly(
                PACKAGE_NAME,
                120,
                FontApplyMode.SYSTEM_EMULATION,
            )
            val config = Configuration().apply {
                densityDpi = 480
                fontScale = 1.2f
            }
            val metrics = DisplayMetrics().apply {
                densityDpi = 486
                density = 486f / DisplayMetrics.DENSITY_DEFAULT
                writeScaledDensity(density * 1.2f)
                widthPixels = 1080
                heightPixels = 2208
            }

            repeat(2) {
                FontMetricsRead.apply(null, metrics, config, PACKAGE_NAME, store, true)
            }

            assertEquals(480, metrics.densityDpi)
            assertEquals(3f, metrics.density, 0.0001f)
            assertEquals(3.6f, metrics.readScaledDensity(), 0.0001f)
            assertEquals(1080, metrics.widthPixels)
            assertEquals(2208, metrics.heightPixels)
            val route = RuntimeHotPathEvents.performanceSnapshotForTest()["font.resources.metrics.apply"]!!
            assertEquals(2L, route.calls)
            assertEquals(1L, route.applied)
            assertEquals(1L, route.kept)
            assertEquals(2L, route.pathCounts["write_attempt"])
            assertEquals(1L, route.pathCounts["changed"])
            assertEquals(1L, route.pathCounts["same_value_noop"])
        } finally {
            resetDiagnosticCapture()
        }
    }

    private fun startDiagnosticCapture() {
        resetDiagnosticCapture()
        RuntimeTransport.start(
            PACKAGE_NAME,
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
    }

    private fun resetDiagnosticCapture() {
        RuntimeEvents.cancel()
        RuntimeTransport.cancel { _ -> ShellResult(0, "") }
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeTransport.flushForTest()
        RuntimeBridgeEvents.flushForTest()
        RuntimeHotPathEvents.resetForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        ResourcesFontScheduler.clearForTest()
        ResourcesMetricsReadReuse.clearForTest()
    }
}
