package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.hooks.DebugFontOverride
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppProcessDensityProjectionTest {
    @After
    fun tearDown() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
        AppProcessDensityProjection.resetForTest()
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.clearForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
        io.github.kwensiu.dpis.viewport.window.WindowBoundsState.clearForTest()
    }

    /**
     * Display APIs consume only a DISPLAY-scoped density from their own process generation.
     *
     * A WINDOW result must not become the default Display density, and a newer generation
     * must wait for its own display projection.
     *
     * When Display and Resources share one metrics object, this cross-surface slot is
     * redundant and should be removed with its consumer.
     */
    @Test
    fun qqWidthLookupUsesSettledTargetThenDisplayBaseline() {
        val packageName = "com.tencent.mobileqq"
        val spec = ViewportTargetSpec.relativeScale(119000)
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 640
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 1920
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }
        AppProcessDensityProjection.registerDisplayBaseline(
            packageName,
            7L,
            spec,
            config,
            metrics,
        )

        assertEquals(
            428,
            AppProcessDensityProjection.targetSmallestWidthDpFor(packageName, 7L),
        )
        assertEquals(
            null,
            AppProcessDensityProjection.targetSmallestWidthDpFor(packageName, 8L),
        )

        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            packageName,
            7L,
            ViewportOverride.Result(420, 760, 420, 412),
        )
        assertEquals(
            420,
            AppProcessDensityProjection.targetSmallestWidthDpFor(packageName, 7L),
        )
    }

    @Test
    fun targetSmallestWidthUsesSharedRelativeAndAbsoluteRules() {
        assertEquals(
            428,
            AppProcessDensityProjection.targetSmallestWidthDp(
                ViewportTargetSpec.relativeScale(119000),
                360,
            ),
        )
        assertEquals(
            428,
            AppProcessDensityProjection.targetSmallestWidthDp(
                ViewportTargetSpec.absoluteDp(428),
                360,
            ),
        )
        org.junit.Assert.assertNull(
            AppProcessDensityProjection.targetSmallestWidthDp(
                ViewportTargetSpec.relativeScale(119000),
                0,
            ),
        )
    }

    @Test
    fun settledDisplayDensityRequiresDisplayScopeAndMatchingGeneration() {
        val packageName = "com.example.display-density"

        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledDisplayDensity(
            packageName, 1L, 404, ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledDisplayDensity(
            packageName, 1L, 380, ViewportSourceSnapshot.SCOPE_WINDOW,
        )

        assertEquals(
            404,
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledDisplayDensityFor(
                packageName,
                1L
            )
        )
        org.junit.Assert.assertNull(
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledDisplayDensityFor(
                packageName,
                2L
            ),
        )
        org.junit.Assert.assertNull(
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledDisplayDensityFor(
                "com.example.other",
                1L
            ),
        )
    }

    /**
     * A generation publishes one settled projection and the read route consumes it.
     *
     * On device four `ResourcesImpl` identities projected the same generation and every
     * one of them settled on `428x760@404` (`viewport.target/gen1_win_428x760_dpi404 = 1`
     * on 2026-11-17), while `Resources.getDisplayMetrics()` ran 42 times and obtained
     * nothing. The settled slot is how the read route obtains that value without
     * repeating ownership, marker and lane resolution per read.
     */
    @Test
    fun settledTargetIsScopedToOneGeneration() {
        val packageName = "com.example.settled"
        val result = ViewportOverride.Result(428, 760, 428, 404)

        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            packageName,
            1L,
            result
        )

        assertEquals(
            404,
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                packageName,
                1L
            )?.densityDpi
        )
        assertEquals(
            760,
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                packageName,
                1L
            )?.heightDp
        )
        org.junit.Assert.assertNull(
            "a new generation must not inherit the previous settled target",
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(packageName, 2L),
        )
    }

    /**
     * An unusable rectangle must not be published as the settled target.
     *
     * The read route writes whatever is settled straight into `DisplayMetrics`, so a
     * zero or negative extent would poison every later read of that generation.
     */
    @Test
    fun unusableSettledTargetIsNotRecorded() {
        val packageName = "com.example.settled.invalid"

        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            packageName,
            1L,
            ViewportOverride.Result(0, 760, 0, 404),
        )
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            packageName,
            1L,
            ViewportOverride.Result(428, 760, 428, 0),
        )

        org.junit.Assert.assertNull(
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                packageName,
                1L
            )
        )
    }

    /**
     * A projected configuration must not be scaled a second time.
     *
     * QQ read 480 from the baseline, then 432 after the first projection, then 486
     * after a second pass over the already-scaled value, and killed the process in
     * `GlobalDisplayMetricsManager.checkDensity` because consecutive reads disagreed.
     */
    @Test
    fun projectedConfigurationExposesTheImmutableSourceDensity() {
        val packageName = "com.example.projected-baseline"
        val spec = ViewportTargetSpec.relativeScale(119000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, spec)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            spec,
            ViewportApplyMode.COMPAT,
            0,
            FontApplyMode.OFF,
            false,
            true,
        )
        val baselineConfig = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 736
            smallestScreenWidthDp = 360
            densityDpi = 480
            fontScale = 1.0f
        }
        val baselineMetrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3.0f
            scaledDensity = 3.0f
        }
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        AppProcessDensityProjection.registerDisplayBaseline(
            packageName,
            generation,
            spec,
            baselineConfig,
            baselineMetrics,
        )

        assertEquals(480, AppProcessDensityProjection.sourceDensityDpiFor(packageName))
        baselineConfig.densityDpi = 432
        assertEquals(480, AppProcessDensityProjection.sourceDensityDpiFor(packageName))
    }

    @Test
    fun processSnapshotKeepsViewportRouteStableAfterStoreChanges() {
        val packageName = "com.example.snapshot"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(80000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            ViewportTargetSpec.relativeScale(80000),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            true,
            true,
        )

        store.setTargetViewportSpec(packageName, ViewportTargetSpec.off())
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.OFF)
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }

        assertTrue(AppProcessDensityProjection.applyConfiguration(config, packageName, store))
        assertEquals(288, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun frozenCompatRouteKeepsOwnerAndTargetAfterStoreChanges() {
        val packageName = "com.example.frozen-route"
        val initialTarget = ViewportTargetSpec.relativeScale(80000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setTargetViewportSpec(packageName, initialTarget)
        }
        val route = requireNotNull(AppProcessDensityProjection.freezeRoute(store, packageName))

        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.off())
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }

        assertTrue(
            AppProcessDensityProjection.applyConfiguration(
                config, packageName, store, scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                scopeIdentity = Any(), frozenRoute = route,
            ),
        )
        assertEquals(288, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun confirmedSystemOwnerFailsClosedWhenSystemResultIsMissing() {
        val packageName = "com.example.system.missing"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        val target = ViewportTargetSpec.relativeScale(80000)
        store.setTargetViewportSpec(packageName, target)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            packageName = packageName,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.SYSTEM,
            fontScaleActive = true,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))
        ProcessRuntimeSnapshotRegistry.install(
            packageName,
            target,
            null,
            plan,
            systemViewportOwned = true,
        )
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }

        // The configuration of a system-owned display is not rewritten by the app
        // process; the metrics are. system_server never applied the density itself, so
        // declining here left getDisplayMetrics() at the physical density.
        assertFalse(AppProcessDensityProjection.applyConfiguration(config, packageName, store))
        assertEquals(360, config.smallestScreenWidthDp)
    }

    @Test
    fun systemServerResultIsNotProjectedAgainWhenMarkerMatches() {
        val packageName = "com.example.system"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        val target = ViewportTargetSpec.relativeScale(80000)
        store.setTargetViewportSpec(packageName, target)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                288,
                ViewportSourceSnapshot.systemDisplayInfo(
                    360, 792, 360, 480, 1080, 2376,
                ),
                ViewportOverride.Result(288, 634, 288, 600),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        val config = Configuration().apply {
            screenWidthDp = 288
            screenHeightDp = 634
            smallestScreenWidthDp = 288
            densityDpi = 600
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 600
            density = 3.75f
            scaledDensity = 3.75f
        }

        assertFalse(AppProcessDensityProjection.applyConfiguration(config, packageName, store))
        assertFalse(AppProcessDensityProjection.applyMetrics(metrics, packageName, store))
        assertEquals(288, config.smallestScreenWidthDp)
        assertEquals(600, config.densityDpi)
        assertEquals(600, metrics.densityDpi)
    }

    @Test
    fun systemOwnedWindowMetricsAreNotRewrittenByAppProcess() {
        val packageName = "com.example.system.window"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        val target = ViewportTargetSpec.relativeScale(80000)
        store.setTargetViewportSpec(packageName, target)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                288,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(288, 634, 288, 600),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        io.github.kwensiu.dpis.viewport.window.WindowBoundsState.record(
            packageName,
            0,
            0,
            1080,
            2208,
        )
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2208
            densityDpi = 582
            density = 3.6375f
            scaledDensity = 3.6375f
        }

        // The app process now applies the resolved metrics for a system route: the process
        // that reads getDisplayMetrics() has to see the projection, and on device
        // system_server never applied it. The published marker still owns the target.
        assertTrue(AppProcessDensityProjection.applyMetrics(metrics, packageName, store, 1.1f))
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)
    }

    @Test
    fun compatWindowConfigurationKeepsSourceDensityAndCachesTargetGeometry() {
        val packageName = "com.example.compat.window.configuration"
        val target = ViewportTargetSpec.relativeScale(119000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            target,
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            true,
            true,
        )
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 640
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        val scopeIdentity = Any()

        assertTrue(
            AppProcessDensityProjection.applyConfiguration(
                config,
                packageName,
                store,
                scope = ViewportSourceSnapshot.SCOPE_WINDOW,
                scopeIdentity = scopeIdentity,
            ),
        )
        assertEquals(428, config.screenWidthDp)
        assertEquals(760, config.screenHeightDp)
        assertEquals(428, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)

        assertTrue(
            AppProcessDensityProjection.applyConfiguration(
                config,
                packageName,
                store,
                scope = ViewportSourceSnapshot.SCOPE_WINDOW,
                scopeIdentity = scopeIdentity,
            ),
        )
        assertEquals(428, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun systemOwnedWindowScopeAllowsLocalConfigurationProjection() {
        val packageName = "com.example.system.window.configuration"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(80000))
        }
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            packageName = packageName,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.SYSTEM,
            fontScaleActive = true,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))
        ProcessRuntimeSnapshotRegistry.install(
            packageName,
            ViewportTargetSpec.relativeScale(80000),
            null,
            plan,
            systemViewportOwned = true,
        )
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 640
            smallestScreenWidthDp = 360
            densityDpi = 480
        }

        assertTrue(
            AppProcessDensityProjection.applyConfiguration(
                config,
                packageName,
                store,
                scope = ViewportSourceSnapshot.SCOPE_WINDOW,
                scopeIdentity = Any(),
            ),
        )
        assertEquals(288, config.smallestScreenWidthDp)
        assertEquals(600, config.densityDpi)
    }

    @Test
    fun disabledViewportDoesNotModifyConfiguration() {
        val packageName = "com.example.off"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.off())
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }

        assertFalse(AppProcessDensityProjection.applyConfiguration(config, packageName, store))
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun invalidMetricsAreRejectedWithoutMutation() {
        val packageName = "com.example.invalid"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(128000))
        val metrics = DisplayMetrics().apply {
            widthPixels = 0
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3.6f
        }

        assertFalse(AppProcessDensityProjection.applyMetrics(metrics, packageName, store))
        assertEquals(480, metrics.densityDpi)
    }

    @Test
    fun invalidMetricsDoNotPoisonTheNextValidBaseline() {
        val packageName = "com.example.invalid.recovery"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(128000))
        }
        val firstValid = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }
        assertTrue(AppProcessDensityProjection.applyMetrics(firstValid, packageName, store))
        assertEquals(375, firstValid.densityDpi)

        val invalidNan = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = Float.NaN
            scaledDensity = 3f
        }
        assertFalse(AppProcessDensityProjection.applyMetrics(invalidNan, packageName, store))
        assertEquals(480, invalidNan.densityDpi)

        val invalidZero = DisplayMetrics().apply {
            widthPixels = 0
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }
        assertFalse(AppProcessDensityProjection.applyMetrics(invalidZero, packageName, store))

        val originalSource = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }
        assertTrue(AppProcessDensityProjection.applyMetrics(originalSource, packageName, store))
        assertEquals(375, originalSource.densityDpi)
        assertEquals(2.34375f, originalSource.density, 0.001f)
    }

    @Test
    fun explicitFontScaleWinsOverIncomingMetricsRatio() {
        val packageName = "com.example.font"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(128000))
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3.6f
        }

        assertTrue(AppProcessDensityProjection.applyMetrics(metrics, packageName, store, 1.25f))
        assertEquals(2.34375f * 1.25f, metrics.scaledDensity, 0.001f)
    }

    @Test
    fun projectionUpdatesFontScaledDensityWhenViewportDensityAlreadyMatches() {
        val packageName = "com.example.font.same-density"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.absoluteDp(360))
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }

        assertTrue(
            AppProcessDensityProjection.applyMetrics(
                metrics,
                packageName,
                store,
                1.25f,
            )
        )

        assertEquals(480, metrics.densityDpi)
        assertEquals(3.75f, metrics.scaledDensity, 0.001f)
    }

    @Test
    fun projectionIsIdempotentWhenTheSameMetricsObjectIsReadAgain() {
        val packageName = "com.example.target"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(128000))
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3.6f
        }

        AppProcessDensityProjection.applyMetrics(metrics, packageName, store)
        AppProcessDensityProjection.applyMetrics(metrics, packageName, store)

        assertEquals(375, metrics.densityDpi)
        assertEquals(2.34375f, metrics.density, 0.001f)
    }

    @Test
    fun distinctScopeIdentitiesDoNotShareProjectedOutput() {
        val packageName = "com.example.scope.identity"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(128000))
        }
        val firstScope = Any()
        val secondScope = Any()
        val first = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }
        val second = DisplayMetrics().apply {
            widthPixels = 1440
            heightPixels = 2560
            densityDpi = 560
            density = 3.5f
            scaledDensity = 3.5f
        }

        assertTrue(AppProcessDensityProjection.applyMetrics(
            first, packageName, store, scopeIdentity = firstScope,
        ))
        assertTrue(AppProcessDensityProjection.applyMetrics(
            second, packageName, store, scopeIdentity = secondScope,
        ))
        assertEquals(375, first.densityDpi)
        assertEquals(438, second.densityDpi)
    }

    @Test
    fun projectsAbsoluteWidthUsingTheSameDensityBoundary() {
        val packageName = "com.example.target"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.absoluteDp(540))
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }

        AppProcessDensityProjection.applyMetrics(metrics, packageName, store)

        assertEquals(320, metrics.densityDpi)
        assertEquals(2f, metrics.density, 0.001f)
    }

    @Test
    fun projectsRelativeScaleWithoutChangingPhysicalPixels() {
        val packageName = "com.example.target"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(128000))

        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3.6f
        }

        assertEquals(true, AppProcessDensityProjection.applyConfiguration(config, packageName, store))
        assertEquals(true, AppProcessDensityProjection.applyMetrics(metrics, packageName, store))
        assertEquals(461, config.smallestScreenWidthDp)
        assertEquals(1014, config.screenHeightDp)
        assertEquals(480, config.densityDpi)
        assertEquals(375, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2376, metrics.heightPixels)
        assertEquals(2.34375f, metrics.density, 0.001f)
        assertEquals(2.8125f, metrics.scaledDensity, 0.001f)
    }

    @Test
    fun compatViewportDensityAndResolvedFontScaleComposeInDisplayMetrics() {
        val packageName = "com.example.cross.feature.compat"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(128000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }

        assertTrue(AppProcessDensityProjection.applyConfiguration(config, packageName, store))
        assertTrue(AppProcessDensityProjection.applyMetrics(metrics, packageName, store, 1.5f))

        assertEquals(461, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
        assertEquals(1.0f, config.fontScale, 0.001f)
        assertEquals(375, metrics.densityDpi)
        assertEquals(2.34375f, metrics.density, 0.001f)
        assertEquals(3.515625f, metrics.scaledDensity, 0.001f)
    }

    /**
     * Feeding a previous projection back as the next source caused the observed QQ density ladder.
     */
    @Test
    fun changingStoreTargetDoesNotSwitchFrozenFallbackRoute() {
        val packageName = "com.example.reapply"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(119000))

        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }

        repeat(3) {
            assertTrue(AppProcessDensityProjection.applyConfiguration(config, packageName, store))
            assertEquals(428, config.smallestScreenWidthDp)
            assertEquals(480, config.densityDpi)
        }

        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        assertTrue(AppProcessDensityProjection.applyConfiguration(config, packageName, store))
        assertEquals(428, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun newConfigurationBaselineIsProjectedWithoutReusingOldDpValues() {
        val packageName = "com.example.new-baseline"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(119000))

        val first = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        val resized = Configuration().apply {
            screenWidthDp = 320
            screenHeightDp = 704
            smallestScreenWidthDp = 320
            densityDpi = 480
        }

        assertTrue(AppProcessDensityProjection.applyConfiguration(first, packageName, store))
        assertTrue(AppProcessDensityProjection.applyConfiguration(resized, packageName, store))

        assertEquals(428, first.smallestScreenWidthDp)
        assertEquals(480, first.densityDpi)
        assertEquals(381, resized.smallestScreenWidthDp)
        assertEquals(480, resized.densityDpi)
    }

    @Test
    fun identicalUnrecognizedConfigurationInputIsAuditedOnlyOnce() {
        val packageName = "com.example.repeated-source-change"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(119000))
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        val scopeIdentity = Any()
        val source = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        assertTrue(
            AppProcessDensityProjection.applyConfiguration(
                source,
                packageName,
                store,
                scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                scopeIdentity = scopeIdentity,
            ),
        )
        val foreign = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 436
        }
        RuntimeHotPathEvents.resetForTest()
        RuntimeTransport.start(
            packageName,
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
        try {
            assertFalse(
                AppProcessDensityProjection.applyConfiguration(
                    foreign,
                    packageName,
                    store,
                    scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                    scopeIdentity = scopeIdentity,
                ),
            )
            val routeCounter = "viewport_audit/SOURCE_INVARIANT_FAILURE/configuration_source_changed"
            assertEquals(1L, RuntimeHotPathEvents.counterSnapshot()[routeCounter])

            assertFalse(
                AppProcessDensityProjection.applyConfiguration(
                    foreign,
                    packageName,
                    store,
                    scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                    scopeIdentity = scopeIdentity,
                ),
            )
            assertEquals(1L, RuntimeHotPathEvents.counterSnapshot()[routeCounter])

            foreign.screenWidthDp = 361
            assertFalse(
                AppProcessDensityProjection.applyConfiguration(
                    foreign,
                    packageName,
                    store,
                    scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                    scopeIdentity = scopeIdentity,
                ),
            )
            assertEquals(2L, RuntimeHotPathEvents.counterSnapshot()[routeCounter])
        } finally {
            RuntimeTransport.cancel { ShellResult(0, "") }
            RuntimeHotPathEvents.resetForTest()
        }
    }

    @Test
    fun identicalUnrecognizedMetricsInputIsAuditedOnlyOnce() {
        val packageName = "com.example.repeated-metrics-source-change"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(119000))
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        val scopeIdentity = Any()
        val source = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }
        assertTrue(
            AppProcessDensityProjection.applyMetrics(
                source,
                packageName,
                store,
                scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                scopeIdentity = scopeIdentity,
            ),
        )
        val secondScopeIdentity = Any()
        val secondSource = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }
        assertTrue(
            AppProcessDensityProjection.applyMetrics(
                secondSource,
                packageName,
                store,
                scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                scopeIdentity = secondScopeIdentity,
            ),
        )
        val foreign = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            scaledDensity = density
        }
        RuntimeHotPathEvents.resetForTest()
        RuntimeTransport.start(
            packageName,
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
        try {
            assertFalse(
                AppProcessDensityProjection.applyMetrics(
                    foreign,
                    packageName,
                    store,
                    scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                    scopeIdentity = scopeIdentity,
                ),
            )
            val counter = "viewport_audit/SOURCE_INVARIANT_FAILURE/metrics_source_changed"
            assertEquals(1L, RuntimeHotPathEvents.counterSnapshot()[counter])

            foreign.widthPixels = 1081
            foreign.heightPixels = 2377
            assertFalse(
                AppProcessDensityProjection.applyMetrics(
                    foreign,
                    packageName,
                    store,
                    scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                    scopeIdentity = secondScopeIdentity,
                ),
            )
            assertEquals(2L, RuntimeHotPathEvents.counterSnapshot()[counter])

            assertFalse(
                AppProcessDensityProjection.applyMetrics(
                    foreign,
                    packageName,
                    store,
                    scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                    scopeIdentity = scopeIdentity,
                ),
            )
            assertEquals(2L, RuntimeHotPathEvents.counterSnapshot()[counter])

            foreign.densityDpi = 437
            foreign.density = 437f / DisplayMetrics.DENSITY_DEFAULT
            foreign.scaledDensity = foreign.density
            assertFalse(
                AppProcessDensityProjection.applyMetrics(
                    foreign,
                    packageName,
                    store,
                    scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
                    scopeIdentity = scopeIdentity,
                ),
            )
            assertEquals(3L, RuntimeHotPathEvents.counterSnapshot()[counter])
        } finally {
            RuntimeTransport.cancel { ShellResult(0, "") }
            RuntimeHotPathEvents.resetForTest()
        }
    }

    @Test
    fun projectedConfigurationWithNewWindowGeometryIsRejectedAsUnknownSource() {
        val packageName = "com.example.projected-window"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(119000))
        }
        val initial = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        val resizedAtProjectedDensity = Configuration().apply {
            screenWidthDp = 380
            screenHeightDp = 837
            smallestScreenWidthDp = 380
            densityDpi = 404
        }

        assertTrue(AppProcessDensityProjection.applyConfiguration(initial, packageName, store))
        assertFalse(AppProcessDensityProjection.applyConfiguration(resizedAtProjectedDensity, packageName, store))

        assertEquals(428, initial.smallestScreenWidthDp)
        assertEquals(480, initial.densityDpi)
        assertEquals(380, resizedAtProjectedDensity.smallestScreenWidthDp)
        assertEquals(404, resizedAtProjectedDensity.densityDpi)
    }

    @Test
    fun projectedMetricsWithNewPixelGeometryAreRejectedAsUnknownSource() {
        val packageName = "com.example.metrics-baseline"
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(119000))
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3f
            scaledDensity = 3f
        }

        repeat(3) {
            assertTrue(AppProcessDensityProjection.applyMetrics(metrics, packageName, store))
            assertEquals(404, metrics.densityDpi)
        }

        val resizedMetrics = DisplayMetrics().apply {
            widthPixels = 960
            heightPixels = 2376
            densityDpi = 404
            density = 404 / 160f
            scaledDensity = density
        }
        assertFalse(AppProcessDensityProjection.applyMetrics(resizedMetrics, packageName, store))
        assertEquals(404, resizedMetrics.densityDpi)
    }
}
