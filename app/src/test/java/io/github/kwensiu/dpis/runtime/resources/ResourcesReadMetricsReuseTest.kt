package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.request
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.stableConfig
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.stableMetrics
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ResourcesReadMetricsReuseTest {
    @Before
    fun setUp() {
        ResourcesReadHooker.resetHotPathSamplerForTest()
    }

    @After
    fun tearDown() {
        AppProcessDensityProjection.resetForTest()
        RuntimeTransport.cancel { _ -> ShellResult(0, "") }
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        ResourcesReadHooker.resetHotPathSamplerForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ViewportConfigurationScope.resetReflectionCacheForTest()
        VirtualDisplayState.resetForHotReload()
        WindowBoundsState.clearForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
        ResourcesFontScheduler.clearForTest()
        ResourcesMetricsReadReuse.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @Test
    fun knownCurrentMetricsRequiresFreshMatchingConfigurationAndScope() {
        val scope = Any()
        val cached = DisplayMetrics().apply {
            densityDpi = 480
            density = 3f
            writeScaledDensity(3f)
            widthPixels = 1080
            heightPixels = 1920
        }
        ResourcesMetricsReadReuse.remember(
            scope,
            densityDpi = cached.densityDpi,
            densityBits = cached.density.toBits(),
            scaledDensityBits = cached.readScaledDensity().toBits(),
            widthPx = cached.widthPixels,
            heightPx = cached.heightPixels,
            nowNanos = 1_000L,
            configurationWidthDp = 360,
            configurationHeightDp = 640,
            configurationSmallestWidthDp = 360,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertTrue(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                scope, cached, 360, 640, 360,
                ViewportSourceSnapshot.SCOPE_DISPLAY, 2_000L,
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                scope,
                DisplayMetrics().apply {
                    densityDpi = 480
                    density = 3f
                    writeScaledDensity(3f)
                    widthPixels = 1081
                    heightPixels = 1920
                },
                360,
                640,
                360,
                ViewportSourceSnapshot.SCOPE_DISPLAY,
                2_000L,
            ),
        )

        assertFalse(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                scope, cached, 360, 641, 360,
                ViewportSourceSnapshot.SCOPE_DISPLAY, 2_000L,
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                scope, cached, 360, 640, 360,
                ViewportSourceSnapshot.SCOPE_WINDOW, 2_000L,
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                scope, cached, 360, 640, 360,
                ViewportSourceSnapshot.SCOPE_UNKNOWN, 2_000L,
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                scope, cached, 360, 640, 360,
                ViewportSourceSnapshot.SCOPE_DISPLAY,
                1_000L + ResourcesMetricsReadReuse.REUSE_TTL_NANOS,
            ),
        )
    }

    @Test
    fun equalButDistinctResourceScopesCannotShareCachedMetrics() {
        class EqualScope {
            override fun equals(other: Any?): Boolean = other is EqualScope
            override fun hashCode(): Int = 0
        }
        val firstScope = EqualScope()
        val otherScope = EqualScope()
        val cached = stableMetrics()
        ResourcesMetricsReadReuse.remember(
            firstScope,
            cached.densityDpi,
            cached.density.toBits(),
            cached.readScaledDensity().toBits(),
            cached.widthPixels,
            cached.heightPixels,
            nowNanos = 1_000L,
            configurationWidthDp = 360,
            configurationHeightDp = 640,
            configurationSmallestWidthDp = 360,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertFalse(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                otherScope,
                cached,
                360,
                640,
                360,
                ViewportSourceSnapshot.SCOPE_DISPLAY,
                2_000L,
            ),
        )
    }

    @Test
    fun rememberedWindowMetricsRemainWindowScopedForInvalidReadFallback() {
        val scope = Any()
        val metrics = stableMetrics()
        ResourcesReadFallback.rememberResolvedMetrics(
            scope,
            metrics,
            viewportScope = ViewportSourceSnapshot.SCOPE_WINDOW,
        )

        assertTrue(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                scope,
                metrics,
                0,
                0,
                0,
                ViewportSourceSnapshot.SCOPE_WINDOW,
                System.nanoTime(),
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                scope,
                metrics,
                0,
                0,
                0,
                ViewportSourceSnapshot.SCOPE_DISPLAY,
                System.nanoTime(),
            ),
        )
        assertTrue(
            ResourcesMetricsReadReuse.applyCachedConfiguration(
                scope,
                0,
                0,
                0,
                1f,
                metrics,
                System.nanoTime(),
                viewportScope = ViewportSourceSnapshot.SCOPE_WINDOW,
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.applyCachedConfiguration(
                scope,
                0,
                0,
                0,
                1f,
                metrics,
                System.nanoTime(),
                viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
            ),
        )
    }

    @Test
    fun cachedSourceMetricsRestoreTheResolvedOutputWithoutResolvingAgain() {
        val scope = Any()
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3f
            writeScaledDensity(3f)
            widthPixels = 1080
            heightPixels = 2376
        }
        ResourcesMetricsReadReuse.remember(
            scope,
            densityDpi = 578,
            densityBits = DensityOverride.densityFromDpi(578).toBits(),
            scaledDensityBits = DensityOverride.densityFromDpi(578).toBits(),
            widthPx = 1080,
            heightPx = 2376,
            nowNanos = 1L,
            sourceDensityDpi = 480,
            sourceDensityBits = 3f.toBits(),
            sourceScaledDensityBits = 3f.toBits(),
            sourceWidthPx = 1080,
            sourceHeightPx = 2376,
        )

        assertTrue(
            ResourcesMetricsReadReuse.applyCachedSource(
                scope,
                480,
                3f.toBits(),
                3f.toBits(),
                1080,
                2376,
                metrics,
                2L,
            ),
        )
        assertEquals(578, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
    }
    @Test
    fun configurationStableCacheAcceptsChangedSourceDensity() {
        val scope = Any()
        val metrics = DisplayMetrics().apply {
            densityDpi = 650
            density = 650f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density)
            widthPixels = 1080
            heightPixels = 2376
        }
        ResourcesMetricsReadReuse.remember(
            scope,
            densityDpi = 578,
            densityBits = DensityOverride.densityFromDpi(578).toBits(),
            scaledDensityBits = DensityOverride.scaledDensityFrom(578, 1.09f).toBits(),
            widthPx = 1080,
            heightPx = 2376,
            nowNanos = 1L,
            configurationWidthDp = 299,
            configurationHeightDp = 658,
            configurationSmallestWidthDp = 299,
        )

        assertTrue(
            ResourcesMetricsReadReuse.applyCachedConfiguration(
                scope,
                299,
                658,
                299,
                1.09f,
                metrics,
                2L,
            ),
        )
        assertEquals(578, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
    }

    @Test
    fun configurationCacheDoesNotReuseAcrossInsetAndFullscreenPixels() {
        val scope = Any()
        val cachedMetrics = DisplayMetrics().apply {
            densityDpi = 578
            density = DensityOverride.densityFromDpi(578)
            writeScaledDensity(DensityOverride.scaledDensityFrom(578, 1.09f))
            widthPixels = 1080
            heightPixels = 2208
        }
        ResourcesMetricsReadReuse.remember(
            scope,
            densityDpi = cachedMetrics.densityDpi,
            densityBits = cachedMetrics.density.toBits(),
            scaledDensityBits = cachedMetrics.readScaledDensity().toBits(),
            widthPx = cachedMetrics.widthPixels,
            heightPx = cachedMetrics.heightPixels,
            nowNanos = 1L,
            configurationWidthDp = 299,
            configurationHeightDp = 611,
            configurationSmallestWidthDp = 299,
        )

        val fullscreenMetrics = DisplayMetrics().apply {
            densityDpi = 578
            density = DensityOverride.densityFromDpi(578)
            writeScaledDensity(DensityOverride.scaledDensityFrom(578, 1.09f))
            widthPixels = 1080
            heightPixels = 2376
        }

        assertFalse(
            ResourcesMetricsReadReuse.applyCachedConfiguration(
                scope,
                299,
                611,
                299,
                1.09f,
                fullscreenMetrics,
                2L,
                sourceDensityDpi = fullscreenMetrics.densityDpi,
                sourceDensityBits = fullscreenMetrics.density.toBits(),
                sourceScaledDensityBits = fullscreenMetrics.readScaledDensity().toBits(),
                sourceWidthPx = fullscreenMetrics.widthPixels,
                sourceHeightPx = fullscreenMetrics.heightPixels,
            ),
        )
    }
    @Test
    fun reusedDisplayMetricsSkipWaitsForTheSampleStride() {
        for (call in 0 until RuntimeHotPathEvents.BODY_SAMPLE_STRIDE) {
            ResourcesReadHooker.recordReusedDisplayMetricsSkip(PACKAGE_NAME)
        }
        assertTrue(RuntimeEvents.snapshotForTest().isEmpty())

        RuntimeTransport.start(
            PACKAGE_NAME,
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
        RuntimeEvents.start(PACKAGE_NAME, request())
        for (call in 1 until RuntimeHotPathEvents.BODY_SAMPLE_STRIDE) {
            ResourcesReadHooker.recordReusedDisplayMetricsSkip(PACKAGE_NAME)
        }
        assertTrue(RuntimeEvents.snapshotForTest().isEmpty())

        ResourcesReadHooker.recordReusedDisplayMetricsSkip(PACKAGE_NAME)
        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.toString(),
            events.any { event ->
                event.contains("reason=reused_stable_metrics") &&
                        event.contains("hitCount=" + RuntimeHotPathEvents.BODY_SAMPLE_STRIDE)
            },
        )
    }

    @Test
    fun invalidViewportMetricsPassThroughWithoutProjection() {
        val packageName = "com.example.invalid-metrics"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.absoluteDp(400))
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 0
            heightPixels = 2398
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density)
        }
        val config = Configuration().apply {
            screenWidthDp = 400
            screenHeightDp = 880
            smallestScreenWidthDp = 400
            densityDpi = 436
        }

        ResourcesReadHooker.applyMetricsOverrideForTest(
            Any(),
            metrics,
            config,
            packageName,
            false,
            store,
        )

        assertEquals(436, metrics.densityDpi)
        assertEquals(0, metrics.widthPixels)
        assertTrue(RuntimeEvents.snapshotForTest().isEmpty())
    }

    @Test
    fun invalidViewportMetricsDoNotReplaceAValidCachedSource() {
        val scope = Any()
        val valid = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2398
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density)
        }
        ResourcesMetricsReadReuse.remember(
            scope,
            valid.densityDpi,
            valid.density.toBits(),
            valid.readScaledDensity().toBits(),
            valid.widthPixels,
            valid.heightPixels,
            1L,
        )
        val invalid = DisplayMetrics().apply {
            widthPixels = 0
            heightPixels = 2398
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density)
        }

        assertFalse(
            ResourcesMetricsReadReuse.applyCachedSource(
                scope,
                invalid.densityDpi,
                invalid.density.toBits(),
                invalid.readScaledDensity().toBits(),
                invalid.widthPixels,
                invalid.heightPixels,
                invalid,
                2L,
            ),
        )
        assertEquals(0, invalid.widthPixels)
    }

    @Test
    fun repeatedStableMetricsReadReusesTheResolvedRead() {
        RuntimeEvents.start(PACKAGE_NAME, request())
        val resources = Any()
        val config = stableConfig()
        val metrics = stableMetrics()

        ResourcesReadHooker.applyMetricsOverride(resources, metrics, config, PACKAGE_NAME)
        ResourcesReadHooker.applyMetricsOverride(resources, metrics, config, PACKAGE_NAME)

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.toString(),
            events.any { event ->
                event.contains("reason=reused_stable_metrics")
            },
        )
        assertEquals(480, metrics.densityDpi)
    }

    @Test
    fun reusedMetricsReadAppliesALaterFontTarget() {
        val resources = Any()
        val store = DpisConfigStore(FakePrefs())
        store.setTargetFontScalePercent(PACKAGE_NAME, 100)
        store.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.FIELD_REWRITE)
        val config = stableConfig()
        val metrics = stableMetrics()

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
        store.setTargetFontScalePercent(PACKAGE_NAME, 94)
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

        assertEquals(
            DensityOverride.scaledDensityFrom(480, 0.94f),
            metrics.readScaledDensity(),
            0.0001f,
        )
    }

    @Test
    fun systemOwnedMetricsAreResolvedBeforeAnyCachedProjectionIsReused() {
        val packageName = "com.example.system-owned"
        val target = ViewportTargetSpec.relativeScale(80000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
            it.setSystemServerHooksEnabled(true)
        }
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                299,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(299, 658, 299, 578),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        RuntimeEvents.start(packageName, request())
        val scope = Any()

        // A window-scoped read is not covered by the display-defer guard, so only the
        // metrics-ownership guard can stop it.
        val windowConfig = configuration(230, 409, 230, 751)
        val now = System.nanoTime()
        // A stale projection entry is already cached for this exact window configuration.
        ResourcesMetricsReadReuse.remember(
            scope,
            densityDpi = 650,
            densityBits = DensityOverride.densityFromDpi(650).toBits(),
            scaledDensityBits = DensityOverride.scaledDensityFrom(650, 1.0f).toBits(),
            widthPx = 1080,
            heightPx = 2377,
            nowNanos = now,
            configurationWidthDp = 230,
            configurationHeightDp = 409,
            configurationSmallestWidthDp = 230,
            sourceDensityDpi = 578,
            sourceDensityBits = DensityOverride.densityFromDpi(578).toBits(),
            sourceScaledDensityBits = DensityOverride.scaledDensityFrom(578, 1.0f).toBits(),
            sourceWidthPx = 1080,
            sourceHeightPx = 2377,
        )

        // These metrics already carry the published system_server result. Ownership has
        // to win over the cached projection, otherwise the stale 650dpi replaces it.
        val metrics = metrics(1080, 2377, 578, 1.0f)
        ResourcesReadHooker.applyMetricsOverrideForTest(
            scope,
            metrics,
            windowConfig,
            packageName,
            true,
            store,
        )

        val events = RuntimeEvents.stopSnapshot().toString()
        assertTrue(events, events.contains("system_server_owns_relative_viewport"))
        assertEquals(578, metrics.densityDpi)
    }

    @Test
    fun insetMetricsRejectDisplayScopedMarkerPixels() {
        val packageName = "com.example.inset-marker"
        val target = ViewportTargetSpec.relativeScale(80000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
            it.setSystemServerHooksEnabled(true)
        }
        // SYSTEM route: display publication and marker import are generation bound.
        val generation = ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            target,
            ViewportApplyMode.SYSTEM,
            null,
            FontApplyMode.OFF,
            viewportEnabled = true,
            systemHooksEnabled = true,
        )!!.generation
        VirtualDisplayState.publish(
            packageName,
            target,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(299, 658, 299, 578),
            VirtualDisplayOverride.Result(299, 658, 299, 578, 1080, 2377),
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            generation,
        )
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                299,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(299, 658, 299, 578),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )

        val config = configuration(360, 736, 360, 578)
        val metrics = metrics(1080, 2208, 554, 1.0f)
        ResourcesReadHooker.applyMetricsOverrideForTest(
            Any(), metrics, config, packageName, false, store, true, true,
        )

        assertEquals(2208, metrics.heightPixels)
    }

    @Test
    fun alreadyProjectedMetricsRememberEffectiveWindowScope() {
        val target = ViewportTargetSpec.absoluteDp(300)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, target)
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        }
        val generation = ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            target,
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            viewportEnabled = true,
            systemHooksEnabled = false,
        )!!.generation
        AppProcessDensityProjection.registerDisplayBaseline(
            PACKAGE_NAME,
            generation,
            target,
            configuration(300, 600, 300, 320),
            metrics(600, 1200, 320, 1f),
        )

        val resourceScope = Any()
        val config = configuration(300, 600, 300, 480)
        val currentMetrics = metrics(900, 1800, 480, 1f)
        WindowBoundsState.record(PACKAGE_NAME, 0, 0, 900, 1800)
        io.github.kwensiu.dpis.runtime.resources.read.ViewportMetricsRead.apply(
            resourceScope,
            currentMetrics,
            config,
            PACKAGE_NAME,
            windowScoped = false,
            store = store,
            metricsTargetFontOverrideEnabled = false,
            policy = null,
        )

        assertTrue(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                resourceScope,
                currentMetrics,
                0,
                0,
                0,
                ViewportSourceSnapshot.SCOPE_WINDOW,
                System.nanoTime(),
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                resourceScope,
                currentMetrics,
                0,
                0,
                0,
                ViewportSourceSnapshot.SCOPE_DISPLAY,
                System.nanoTime(),
            ),
        )
    }

    @Test
    fun reusedMetricsReadAppliesALaterVirtualDisplay() {
        val resources = Any()
        val config = stableConfig()
        val metrics = stableMetrics()
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(360))
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        }
        // Display records are generation bound: publish against this route's generation so
        // the settled read can consume them.
        val generation = ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(360),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            viewportEnabled = true,
            systemHooksEnabled = false,
        )!!.generation
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(360),
            ViewportSourceSnapshot.systemDisplayInfo(360, 736, 360, 320, 720, 1472),
            ViewportOverride.Result(360, 736, 360, 320),
            VirtualDisplayOverride.Result(360, 736, 360, 320, 720, 1472),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            generation,
        )

        ResourcesReadFallback.apply(
            resources, metrics, config, PACKAGE_NAME, false, store, true, false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
        assertEquals(320, metrics.densityDpi)
        ResourcesReadFallback.apply(
            resources, metrics, config, PACKAGE_NAME, false, store, true, false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(360),
            ViewportSourceSnapshot.systemDisplayInfo(360, 736, 360, 280, 630, 1288),
            ViewportOverride.Result(360, 736, 360, 280),
            VirtualDisplayOverride.Result(360, 736, 360, 280, 630, 1288),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            generation,
        )
        ResourcesReadFallback.apply(
            resources, metrics, config, PACKAGE_NAME, false, store, true, false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertEquals(280, metrics.densityDpi)
    }

    private fun configuration(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
    ) = Configuration().apply {
        screenWidthDp = widthDp
        screenHeightDp = heightDp
        smallestScreenWidthDp = smallestWidthDp
        this.densityDpi = densityDpi
        fontScale = 1.0f
    }

    private fun metrics(
        widthPixels: Int,
        heightPixels: Int,
        densityDpi: Int,
        fontScale: Float,
    ) = DisplayMetrics().apply {
        this.widthPixels = widthPixels
        this.heightPixels = heightPixels
        this.densityDpi = densityDpi
        density = densityDpi / 160f
        writeScaledDensity(density * fontScale)
    }
}
