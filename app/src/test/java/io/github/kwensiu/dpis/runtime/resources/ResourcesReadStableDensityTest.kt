package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.putCompatViewport
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.request
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadFallback
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ResourcesReadStableDensityTest {
    /**
     * Installs the frozen route a real process has before its first Resources callback.
     *
     * WHY. Publication, settled targets and lookup are generation bound; a test that skips
     * the install observes rejected callbacks instead of the behavior it asserts on.
     */
    private fun installRoute(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        requestedMode: String = ViewportApplyMode.COMPAT,
        systemHooksEnabled: Boolean = false,
    ): Long = requireNotNull(
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            targetSpec,
            requestedMode,
            null,
            null,
            viewportEnabled = true,
            systemHooksEnabled = systemHooksEnabled,
        ),
    ).generation

    private fun installTestRoute(
        targetSpec: ViewportTargetSpec,
        requestedMode: String = ViewportApplyMode.COMPAT,
        systemHooksEnabled: Boolean = false,
    ): Long = installRoute(PACKAGE_NAME, targetSpec, requestedMode, systemHooksEnabled)

    private fun currentRouteGeneration(packageName: String): Long =
        requireNotNull(ProcessRuntimeSnapshotRegistry.forPackage(packageName)) {
            "install a process route for $packageName before publishing viewport state"
        }.generation

    private fun publishState(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        result: VirtualDisplayOverride.Result,
        provenance: String = io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
    ) {
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
                result.widthPx,
                result.heightPx,
            ),
            ViewportOverride.Result(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
            ),
            result,
            provenance,
            currentRouteGeneration(packageName),
        )
    }

    private fun stateFor(
        packageName: String,
        targetSpec: ViewportTargetSpec,
    ): VirtualDisplayOverride.Result? {
        // Records are generation bound. With no installed route no record of this
        // package can exist, so the honest answer is "no state" rather than
        // generation 0 (which would also mask a rejected callback).
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            ?: return null
        return VirtualDisplayState.getForTarget(packageName, targetSpec, null, generation)
    }
    @Before
    fun setUp() {
        ResourcesReadHooker.resetHotPathSamplerForTest()
    }

    @After
    fun tearDown() {
        DensityOverride.resetProcessBitmapDensityForTest()
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        ResourcesReadHooker.resetHotPathSamplerForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ViewportConfigurationScope.resetReflectionCacheForTest()
        VirtualDisplayState.resetForHotReload()
        WindowBoundsState.clearForTest()
        ResourcesFontScheduler.clearForTest()
        ResourcesMetricsReadReuse.clearForTest()
        AppProcessDensityProjection.resetForTest()
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.clearForTest()
    }

    @Test
    fun physicalConfigurationReadKeepsTheViewportBitmapDensity() {
        DensityOverride.resetProcessBitmapDensityForTest()
        DensityOverride.alignProcessBitmapDensity(540)
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 540
        metrics.density = 3.375f
        metrics.writeScaledDensity(3.375f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 2376

        ResourcesReadHooker.applyMetricsOverride(metrics, config, PACKAGE_NAME)

        assertEquals(540, DensityOverride.processBitmapDensityDpi())
    }

    @Test
    fun resolvedViewportDensityBecomesTheProcessBitmapDensity() {
        DensityOverride.resetProcessBitmapDensityForTest()
        // Publication is generation bound: freeze the route before publishing.
        val generation = installTestRoute(ViewportTargetSpec.absoluteDp(320))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(320),
            VirtualDisplayOverride.Result(320, 704, 320, 540, 1080, 2376),
        )
        val config = Configuration()
        config.densityDpi = 540
        config.screenWidthDp = 320
        config.screenHeightDp = 704
        config.smallestScreenWidthDp = 320
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 2376
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(320))
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        }
        // Settled targets are keyed by the frozen route generation.
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            PACKAGE_NAME,
            generation,
            ViewportOverride.Result(320, 704, 320, 540),
        )
        ResourcesReadFallback.apply(
            Any(), metrics, config, PACKAGE_NAME, false, store, true, false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertEquals(540, metrics.densityDpi)
        assertEquals(540, DensityOverride.processBitmapDensityDpi())
    }

    @Test
    fun compatReadFallbackRestoresThePublishedDensityAfterForeignReplacement() {
        val resources = Any()
        installTestRoute(ViewportTargetSpec.absoluteDp(428))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(428),
            VirtualDisplayOverride.Result(428, 874, 428, 404, 1080, 2208),
        )
        val config = Configuration().apply {
            densityDpi = 404
            screenWidthDp = 428
            screenHeightDp = 874
            smallestScreenWidthDp = 428
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 436
            density = 2.73375f
            writeScaledDensity(2.73375f)
            widthPixels = 1080
            heightPixels = 2208
        }

        ResourcesReadHooker.applyMetricsOverrideForTest(
            resources,
            metrics,
            config,
            PACKAGE_NAME,
            false,
            DpisConfigStore(FakePrefs()),
            true,
        )

        assertEquals(404, metrics.densityDpi)
        assertEquals(2.525f, metrics.density, 0f)
        assertEquals(404, config.densityDpi)
    }

    @Test
    fun displayScopedFallbackUsesPublishedDensityWhenQqChangesSmallestWidth() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
        AppProcessDensityProjection.resetForTest()
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
            it.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.relativeScale(119000))
        }
        val generation = ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            ViewportTargetSpec.relativeScale(119000),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            viewportEnabled = true,
            systemHooksEnabled = false,
        )!!.generation
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.relativeScale(119000),
            VirtualDisplayOverride.Result(428, 874, 428, 404, 1080, 2208),
        )
        val displayConfig = Configuration().apply {
            densityDpi = 436
            screenWidthDp = 508
            screenHeightDp = 1040
            smallestScreenWidthDp = 508
            fontScale = 1f
        }
        val displayMetrics = DisplayMetrics().apply {
            densityDpi = 436
            density = 2.73375f
            writeScaledDensity(2.73375f)
            widthPixels = 1080
            heightPixels = 2208
        }

        ResourcesReadFallback.apply(
            Any(),
            displayMetrics,
            displayConfig,
            PACKAGE_NAME,
            false,
            store,
            true,
            false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertEquals(404, displayMetrics.densityDpi)
        assertEquals(2.525f, displayMetrics.density, 0f)
        assertEquals(
            404,
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledDisplayDensityFor(
                PACKAGE_NAME,
                generation,
            )
        )

        val windowMetrics = DisplayMetrics().apply {
            densityDpi = 436
            density = 2.73375f
            writeScaledDensity(2.73375f)
            widthPixels = 540
            heightPixels = 1104
        }
        ResourcesReadFallback.apply(
            Any(),
            windowMetrics,
            displayConfig,
            PACKAGE_NAME,
            true,
            store,
            true,
            false,
            viewportScope = ViewportSourceSnapshot.SCOPE_WINDOW,
        )
        assertEquals(436, windowMetrics.densityDpi)
    }

    @Test
    fun settledDisplayReadFastPathRequiresExactConfigurationMetricsAndPixels() {
        val target = ViewportOverride.Result(428, 874, 428, 404)
        val display = VirtualDisplayOverride.Result(428, 874, 428, 404, 1080, 2208)
        val config = Configuration().apply {
            densityDpi = 404
            screenWidthDp = 428
            screenHeightDp = 874
            smallestScreenWidthDp = 428
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 404
            density = 404f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density)
            widthPixels = 1080
            heightPixels = 2208
        }

        assertTrue(
            ResourcesReadHooker.canSkipSettledDisplayMetricsRead(
                metrics,
                config,
                target,
                display
            )
        )

        metrics.densityDpi = 436
        metrics.density = 436f / DisplayMetrics.DENSITY_DEFAULT
        metrics.writeScaledDensity(metrics.density)
        assertFalse(
            ResourcesReadHooker.canSkipSettledDisplayMetricsRead(
                metrics,
                config,
                target,
                display
            )
        )

        metrics.densityDpi = 404
        metrics.density = 404f / DisplayMetrics.DENSITY_DEFAULT
        metrics.writeScaledDensity(metrics.density)
        metrics.heightPixels = 1104
        assertFalse(
            ResourcesReadHooker.canSkipSettledDisplayMetricsRead(
                metrics,
                config,
                target,
                display
            )
        )

        metrics.heightPixels = 2208
        config.screenHeightDp = 760
        assertFalse(
            ResourcesReadHooker.canSkipSettledDisplayMetricsRead(
                metrics,
                config,
                target,
                display
            )
        )
    }

    @Test
    fun settledDisplayDensityRequiresViewportGateAndStore() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(320))
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        }
        val generation = installTestRoute(ViewportTargetSpec.absoluteDp(320))
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            PACKAGE_NAME,
            generation,
            ViewportOverride.Result(320, 704, 320, 540),
        )

        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1f
        }
        val viewportDisabledMetrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3f
            writeScaledDensity(3f)
            widthPixels = 1080
            heightPixels = 2376
        }
        ResourcesReadFallback.apply(
            Any(), viewportDisabledMetrics, config, PACKAGE_NAME, false, store,
            viewportHandlingEnabled = false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
        assertEquals(480, viewportDisabledMetrics.densityDpi)

        val storelessMetrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3f
            writeScaledDensity(3f)
            widthPixels = 1080
            heightPixels = 2376
        }
        ResourcesReadFallback.apply(
            Any(), storelessMetrics, config, PACKAGE_NAME, false, null,
            viewportHandlingEnabled = true,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
        assertEquals(480, storelessMetrics.densityDpi)
    }

    @Test
    fun stableMetricsReadRecordsFeedbackDiagnosticSkip() {
        RuntimeEvents.start(PACKAGE_NAME, request())
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 540
        metrics.density = DensityOverride.densityFromDpi(540)
        metrics.writeScaledDensity(DensityOverride.densityFromDpi(540))
        metrics.widthPixels = 1080
        metrics.heightPixels = 2376
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(320))
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        }
        val generation = installTestRoute(ViewportTargetSpec.absoluteDp(320))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(320),
            VirtualDisplayOverride.Result(320, 704, 320, 540, 1080, 2376),
        )
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            PACKAGE_NAME,
            generation,
            ViewportOverride.Result(320, 704, 320, 540),
        )
        ResourcesReadFallback.apply(
            Any(), metrics, config, PACKAGE_NAME, false, store, true, false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.toString(),
            events.any { event ->
                event.contains("route=viewport") &&
                        event.contains("stage=skipped") &&
                        event.contains("resources_read_display_metrics_override") &&
                        event.contains("settled_generation_target")
            },
        )
    }

    @Test
    fun restoresStableDensityWhenTargetConfigWasReDerivedFromStaleDensity() {
        installTestRoute(ViewportTargetSpec.absoluteDp(800))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(800),
            VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209),
        )
        val config = Configuration()
        config.densityDpi = 456
        config.screenWidthDp = 800
        config.screenHeightDp = 1636
        config.smallestScreenWidthDp = 800
        config.fontScale = 1.0f
        val prefs = FakePrefs()
        putCompatViewport(prefs, 800)
        val store = DpisConfigStore(prefs)

        ResourcesReadHooker.applyConfigurationOverride(
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(456, config.densityDpi)
        assertEquals(216, stateFor(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(800))!!.densityDpi)
    }

    @Test
    fun metricsUseStableDensityAfterConfigurationRestoration() {
        val generation = installTestRoute(ViewportTargetSpec.absoluteDp(800))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(800),
            VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209),
        )
        val config = Configuration()
        config.densityDpi = 216
        config.screenWidthDp = 800
        config.screenHeightDp = 1636
        config.smallestScreenWidthDp = 800
        config.fontScale = 0.5f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 456
        metrics.density = 2.85f
        metrics.writeScaledDensity(2.85f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208

        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(800))
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        }
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            PACKAGE_NAME,
            generation,
            ViewportOverride.Result(800, 1636, 800, 216),
        )
        ResourcesReadFallback.apply(
            Any(), metrics, config, PACKAGE_NAME, false, store, true, false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertEquals(216, metrics.densityDpi)
        assertEquals(DensityOverride.densityFromDpi(216), metrics.density, 0.0001f)
        assertEquals(
            DensityOverride.scaledDensityFrom(216, 0.5f),
            metrics.readScaledDensity(),
            0.0001f,
        )
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2209, metrics.heightPixels)
    }

    @Test
    fun metricsIgnoreStaleVirtualDisplayStateForDifferentTarget() {
        installTestRoute(ViewportTargetSpec.absoluteDp(360))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(360),
            VirtualDisplayOverride.Result(360, 736, 360, 480, 1080, 2208),
        )
        val config = Configuration()
        config.densityDpi = 346
        config.screenWidthDp = 500
        config.screenHeightDp = 1022
        config.smallestScreenWidthDp = 500
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = 0
        metrics.heightPixels = 0

        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(500))
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        }
        val generation = ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(500),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            viewportEnabled = true,
            systemHooksEnabled = false,
        )!!.generation
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            PACKAGE_NAME,
            generation,
            ViewportOverride.Result(500, 1022, 500, 346),
        )
        ResourcesReadFallback.apply(
            Any(), metrics, config, PACKAGE_NAME, false, store, true, false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertEquals(346, metrics.densityDpi)
        assertEquals(DensityOverride.densityFromDpi(346), metrics.density, 0.0001f)
        assertEquals(0, metrics.widthPixels)
        assertEquals(0, metrics.heightPixels)
    }

    @Test
    fun displayConfigurationDoesNotReplaceUnscopedShortWindowMetrics() {
        installTestRoute(ViewportTargetSpec.absoluteDp(720))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(720),
            VirtualDisplayOverride.Result(720, 1584, 720, 240, 1080, 2376),
        )
        val config = Configuration().apply {
            densityDpi = 240
            screenWidthDp = 720
            screenHeightDp = 1584
            smallestScreenWidthDp = 720
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 240
            density = 1.5f
            writeScaledDensity(1.5f)
            widthPixels = 1080
            heightPixels = 2208
        }

        ResourcesReadHooker.applyMetricsOverride(
            null,
            metrics,
            config,
            PACKAGE_NAME,
        )

        assertEquals(240, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)
    }

    @Test
    fun windowScopedMetricsDoNotReuseDisplayVirtualPixels() {
        installTestRoute(ViewportTargetSpec.absoluteDp(540))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(540),
            VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2376),
        )
        val config = Configuration()
        config.densityDpi = 320
        config.screenWidthDp = 540
        config.screenHeightDp = 960
        config.smallestScreenWidthDp = 540
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 320
        metrics.density = 2.0f
        metrics.writeScaledDensity(2.0f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920

        ResourcesReadHooker.applyMetricsOverrideForTest(
            null,
            metrics,
            config,
            PACKAGE_NAME,
            true,
        )

        assertEquals(320, metrics.densityDpi)
        assertEquals(DensityOverride.densityFromDpi(320), metrics.density, 0.0001f)
        assertEquals(
            DensityOverride.scaledDensityFrom(320, 1.0f),
            metrics.readScaledDensity(),
            0.0001f,
        )
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
    }

    @Test
    fun wideSplitBoundsPreventDisplayPixelReuseWhenConfigurationLooksDisplayLike() {
        installTestRoute(ViewportTargetSpec.absoluteDp(432))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(432),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
        )
        WindowBoundsState.record(PACKAGE_NAME, 278, 144, 2196, 1223)
        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 639
            screenHeightDp = 360
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3.0f
            writeScaledDensity(3.0f)
            widthPixels = 1918
            heightPixels = 1079
        }

        ResourcesReadHooker.applyMetricsOverride(
            null,
            metrics,
            config,
            PACKAGE_NAME,
        )

        assertEquals(1918, metrics.widthPixels)
        assertEquals(1079, metrics.heightPixels)
        assertEquals(480, metrics.densityDpi)
    }

    @Test
    fun displaySizedMetricsStayFullWhileAWindowIsActive() {
        installTestRoute(ViewportTargetSpec.absoluteDp(432))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(432),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
        )
        WindowBoundsState.record(PACKAGE_NAME, 0, 0, 1079, 1439)
        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3.0f
            writeScaledDensity(3.0f)
            widthPixels = 1080
            heightPixels = 2376
        }

        ResourcesReadHooker.applyMetricsOverride(
            null,
            metrics,
            config,
            PACKAGE_NAME,
        )

        assertEquals(1080, metrics.widthPixels)
        assertEquals(2376, metrics.heightPixels)
        assertTrue(WindowBoundsState.hasActiveWindow(PACKAGE_NAME))
    }

    @Test
    fun reportedDisplayHeightStaysWhileASmallerWindowIsActive() {
        installTestRoute(ViewportTargetSpec.absoluteDp(288))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(288),
            VirtualDisplayOverride.Result(288, 589, 288, 600, 1080, 2208),
        )
        WindowBoundsState.record(PACKAGE_NAME, 0, 0, 1079, 2200)
        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3.0f
            writeScaledDensity(3.0f)
            widthPixels = 1080
            heightPixels = 2376
        }

        ResourcesReadHooker.applyMetricsOverride(
            null,
            metrics,
            config,
            PACKAGE_NAME,
        )

        assertEquals(1080, metrics.widthPixels)
        assertEquals(2376, metrics.heightPixels)
    }

    @Test
    fun reportedDisplayHeightStaysBeforeAWindowIsKnown() {
        installTestRoute(ViewportTargetSpec.absoluteDp(288))
        publishState(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(288),
            VirtualDisplayOverride.Result(288, 589, 288, 600, 1080, 2208),
        )
        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3.0f
            writeScaledDensity(3.0f)
            widthPixels = 1080
            heightPixels = 2376
        }

        ResourcesReadHooker.applyMetricsOverride(
            null,
            metrics,
            config,
            PACKAGE_NAME,
        )

        assertEquals(1080, metrics.widthPixels)
        assertEquals(2376, metrics.heightPixels)
    }

    @Test
    fun transientMetricsConfigurationIsLeftUntouched() {
        val config = Configuration().apply {
            densityDpi = 1011
            screenWidthDp = 171
            screenHeightDp = 377
            smallestScreenWidthDp = 171
            fontScale = 1.09f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 1011
            density = 1011f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density)
            widthPixels = 1080
            heightPixels = 2208
        }

        ResourcesReadHooker.applyMetricsOverride(
            null,
            metrics,
            config,
            PACKAGE_NAME,
        )

        assertEquals(1011, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)
    }

    @Test
    fun targetMatchingSmallestWidthDoesNotRewriteWindowConfiguration() {
        val config = Configuration()
        config.densityDpi = 420
        config.screenWidthDp = 448
        config.screenHeightDp = 970
        config.smallestScreenWidthDp = 411
        config.fontScale = 1.0f
        val prefs = FakePrefs()
        putCompatViewport(prefs, 411)
        val store = DpisConfigStore(prefs)

        ResourcesReadHooker.applyConfigurationOverride(
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(448, config.screenWidthDp)
        assertEquals(970, config.screenHeightDp)
        assertEquals(411, config.smallestScreenWidthDp)
        assertEquals(420, config.densityDpi)
        assertNull(stateFor(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(411)))
    }

    @Test
    fun unknownDensityDoesNotPublishMdpiVirtualDisplayState() {
        val config = Configuration()
        config.densityDpi = 0
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val prefs = FakePrefs()
        putCompatViewport(prefs, 360)
        val store = DpisConfigStore(prefs)

        ResourcesReadHooker.applyConfigurationOverride(
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(736, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(0, config.densityDpi)
        assertNull(stateFor(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(360)))
    }
}
