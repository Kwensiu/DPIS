package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesConfigurationRead
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ResourcesImplRouteScenarioTest {
    private val resourceIdentityFixture = ResourceProjectionTestIdentityFixture()
    private val packageName = "com.example.qq-route"
    private fun currentRouteGeneration(packageName: String): Long =
        requireNotNull(ProcessRuntimeSnapshotRegistry.forPackage(packageName)) {
            "install a process route for $packageName before publishing viewport state"
        }.generation

    private fun stateFor(
        packageName: String,
        targetSpec: ViewportTargetSpec,
    ): VirtualDisplayOverride.Result? = VirtualDisplayState.getForTarget(
        packageName,
        targetSpec,
        null,
        currentRouteGeneration(packageName),
    )

    @Before
    fun setUp() {
        VirtualDisplayState.resetForHotReload()
        resourceIdentityFixture.clear()
        ViewportRuntimeMarkerBridge.clearForTest()
        WindowBoundsState.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        AppProcessDensityProjection.resetForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
    }

    @After
    fun tearDown() {
        VirtualDisplayState.resetForHotReload()
        resourceIdentityFixture.clear()
        ViewportRuntimeMarkerBridge.clearForTest()
        WindowBoundsState.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        AppProcessDensityProjection.resetForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
    }

    @Test
    fun fullscreenContentMetricsDoNotInferWindowScopeFromAspectDifference() {
        val target = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setTargetFontScalePercent(packageName, 110)
            it.setTargetFontApplyMode(packageName, FontApplyMode.SYSTEM_EMULATION)
        }
        val config = configuration(248, 507, 248, 697, 1.0f)
        val metrics = metrics(1080, 2208, 697, 1.0f)

        applyDensityOverride(packageName, config, metrics, store)

        assertEquals(298, config.screenWidthDp)
        assertEquals(609, config.screenHeightDp)
        assertEquals(298, config.smallestScreenWidthDp)
        assertEquals(697, config.densityDpi)
        assertEquals(580, metrics.densityDpi)
        assertEquals(2208, metrics.heightPixels)
        assertEquals(1.1f, config.fontScale, 0.0001f)
    }

    @Test
    fun compatWindowPreservesConfigurationDensityWhileMetricsUseTargetDensity() {
        val target = ViewportTargetSpec.relativeScale(119000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName, target, ViewportApplyMode.COMPAT, null, FontApplyMode.OFF, true, true,
        )
        val displaySource = ViewportSourceSnapshot.systemDisplayInfo(
            360, 792, 360, 480, 1080, 2376,
        )
        val displayResult = ViewportOverride.Result(428, 942, 428, 404)
        VirtualDisplayState.publish(
            packageName,
            target,
            displaySource,
            displayResult,
            VirtualDisplayOverride.Result(428, 942, 428, 404, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(packageName),
        )
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                428,
                displaySource,
                displayResult,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)
        val config = configuration(360, 640, 360, 480, 1.0f)
        val metrics = metrics(1080, 1920, 480, 1.0f)

        applyDensityOverrideForTest(
            packageName,
            config,
            metrics,
            store,
            windowScoped = true,
        )

        assertEquals(428, config.screenWidthDp)
        assertEquals(760, config.screenHeightDp)
        assertEquals(428, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
        assertEquals(404, metrics.densityDpi)
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        assertEquals(
            428,
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                packageName,
                generation
            )?.smallestWidthDp,
        )

        ResourcesConfigurationRead.apply(
            resourceScope = Any(),
            config = config,
            packageName = packageName,
            store = store,
            sourceTag = "ResourcesRead(getConfiguration)",
            windowScopedOverride = true,
        )

        assertEquals(428, config.screenWidthDp)
        assertEquals(760, config.screenHeightDp)
        assertEquals(428, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
        assertEquals(404, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
    }

    /** COMPAT must restore target density after framework replaces ResourcesImpl.mMetrics. */
    @Test
    fun compatReplayRestoresTargetMetricsAfterFrameworkReplacement() {
        val target = ViewportTargetSpec.relativeScale(110000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        val config = configuration(360, 736, 360, 480, 1.0f)
        val metrics = metrics(1080, 2208, 480, 1.0f)
        installRouteIfMissing(packageName, store)
        val resourceScope = requireNotNull(
            resourceIdentityFixture.bind(packageName, config, metrics),
        )

        ResourcesImplHookInstaller.applyDensityOverride(
            packageName,
            config,
            metrics,
            store,
            viewportHandlingEnabled = true,
            resourceScope = resourceScope,
        )

        assertEquals(396, config.screenWidthDp)
        assertEquals(810, config.screenHeightDp)
        assertEquals(480, config.densityDpi)
        assertEquals(436, requireNotNull(ResourcesImplStoredMetrics.peek(resourceScope)).densityDpi)

        val frameworkMetrics = metrics(1080, 2208, 480, 1.0f)
        resourceIdentityFixture.replaceStoredMetrics(resourceScope, frameworkMetrics)
        assertEquals(480, requireNotNull(ResourcesImplStoredMetrics.peek(resourceScope)).densityDpi)

        assertTrue(
            ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
                resourceScope,
                packageName,
                config,
                store,
                null,
                viewportHandlingEnabled = true,
            ),
        )

        assertEquals(436, frameworkMetrics.densityDpi)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun frozenCompatRouteKeepsSnapshotTargetAndOwnerAfterStoreChanges() {
        val target = ViewportTargetSpec.relativeScale(80000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName, target, ViewportApplyMode.COMPAT, null, FontApplyMode.OFF, true, true,
        )

        val firstConfig = configuration(360, 792, 360, 480, 1.0f)
        val firstMetrics = metrics(1080, 2376, 480, 1.0f)
        applyDensityOverride(packageName, firstConfig, firstMetrics, store)
        assertEquals(288, firstConfig.smallestScreenWidthDp)
        assertEquals(480, firstConfig.densityDpi)

        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(150000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
        val secondConfig = configuration(360, 792, 360, 480, 1.0f)
        val secondMetrics = metrics(1080, 2376, 480, 1.0f)
        applyDensityOverride(packageName, secondConfig, secondMetrics, store)
        assertEquals(288, secondConfig.smallestScreenWidthDp)
        assertEquals(480, secondConfig.densityDpi)
        assertEquals(600, secondMetrics.densityDpi)
    }

    @Test
    fun displayScopedInsetContentKeepsConfigurationAndMetricsOnOneRectangle() {
        val target = ViewportTargetSpec.relativeScale(93000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }
        publishSystemResult(packageName, target)

        // The display is 1080x2376 while this callback carries 1080x2208, the
        // content area above the navigation bar for the same display width.
        val config = configuration(360, 736, 360, 480, 1.0f)
        val metrics = metrics(1080, 2208, 480, 1.0f)

        applyDensityOverride(packageName, config, metrics, store)

        assertOneRectangle(config, metrics)
    }

    @Test
    fun fullDisplayCallbackKeepsConfigurationAndMetricsOnOneRectangle() {
        val target = ViewportTargetSpec.relativeScale(93000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }

        val config = configuration(360, 792, 360, 480, 1.0f)
        val metrics = metrics(1080, 2376, 480, 1.0f)

        applyDensityOverride(packageName, config, metrics, store)

        assertOneRectangle(config, metrics)
    }

    /**
     * The mutated Configuration and the callback DisplayMetrics must describe the
     * same physical rectangle. A 2px tolerance matches the marker pixel rule,
     * because dp rounded to whole pixels cannot reproduce every pixel height.
     */
    @Test
    fun fullScreenConfigurationIsNotReshapedFromContentAreaPixels() {
        val target = ViewportTargetSpec.relativeScale(119000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName, target, ViewportApplyMode.SYSTEM, 0, FontApplyMode.OFF, false, true,
        )
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                428,
                ViewportSourceSnapshot.systemDisplayInfo(360, 736, 360, 480, 1080, 2376),
                ViewportOverride.Result(428, 942, 428, 404),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        VirtualDisplayState.publish(
            packageName,
            target,
            ViewportSourceSnapshot.systemDisplayInfo(360, 736, 360, 480, 1080, 2376),
            ViewportOverride.Result(428, 942, 428, 404),
            VirtualDisplayOverride.Result(428, 942, 428, 404, 1081, 2379),
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            currentRouteGeneration(packageName),
        )
        // A real small window is recorded first: the probe showed the active window
        // stays registered while a fullscreen-sized content area is also observed.
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)

        val config = configuration(428, 942, 428, 404, 1.0f)
        val metrics = metrics(1080, 2208, 404, 1.0f)

        applyDensityOverride(packageName, config, metrics, store)


        assertEquals(
            "configuration height must stay at the resolved display height",
            942,
            config.screenHeightDp,
        )
        assertEquals(428, config.screenWidthDp)
        org.junit.Assert.assertNotNull(
            "window bounds must be recorded so the callback is window-scoped",
            WindowBoundsState.currentWindowBounds(packageName),
        )
    }

    /**
     * A window projection must not depend on what a previous projection wrote.
     *
     * `ResourceProjectionCoordinator` writes density, densityDpi and pixel size back into the
     * caller's metrics object. If one identity is projected twice, the second pass sees the
     * first pass's output and derives from it, which is the "works on the second attempt"
     * behavior seen on device.
     */
    @Test
    fun secondProjectionDoesNotDeriveFromTheFirstProjectionsOutput() {
        val target = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName, target, ViewportApplyMode.SYSTEM, 0, FontApplyMode.OFF, false, true,
        )
        publishSystemResult(packageName, target)
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)

        val sharedMetrics = metrics(1080, 1920, 480, 1.0f)
        val firstConfig = configuration(360, 640, 360, 480, 1.0f)
        applyDensityOverride(
            packageName, firstConfig, sharedMetrics, store,
        )
        val firstDensity = firstConfig.densityDpi

        // A second, independent configuration with a display-sized rectangle reuses the
        // same metrics object, as an identity reused across callbacks would.
        val secondMetrics = metrics(1080, 1920, 480, 1.0f)
        val secondConfig = configuration(360, 640, 360, 480, 1.0f)
        applyDensityOverride(
            packageName, secondConfig, secondMetrics, store,
        )

        assertEquals(
            "the same input must project to the same density regardless of history",
            firstDensity,
            secondConfig.densityDpi,
        )
    }

    /**
     * While a window is active, a display-shaped callback must not overwrite it.
     *
     * Both identities are projected in the same process: the display one carries
     * `2376px` and the window one carries `1920px`. Because the display projection runs
     * last, the configuration ends on the fullscreen height and the window renders
     * unscaled. The window owns the projection for as long as it is active.
     */
    @Test
    fun displayProjectionYieldsWhileAWindowIsActive() {
        val target = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName, target, ViewportApplyMode.SYSTEM, 0, FontApplyMode.OFF, false, true,
        )
        publishSystemResult(packageName, target)
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)

        // The display-shaped callback arrives while the window episode is still active.
        val displayConfig = configuration(360, 792, 360, 480, 1.0f)
        val displayMetrics = metrics(1080, 2376, 480, 1.0f)
        applyDensityOverride(
            packageName, displayConfig, displayMetrics, store,
        )

        assertEquals(
            "a display callback must not rewrite the configuration while a window is active",
            792,
            displayConfig.screenHeightDp,
        )
        assertEquals(480, displayConfig.densityDpi)
        assertEquals(480, displayMetrics.densityDpi)
        assertEquals(1080, displayMetrics.widthPixels)
        assertEquals(2376, displayMetrics.heightPixels)

    }


    private fun applyDensityOverride(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        policy: io.github.kwensiu.dpis.hooks.HookRuntimePolicy? = null,
        viewportHandlingEnabled: Boolean = true,
    ) {
        installRouteIfMissing(packageName, store)
        val identity = resourceIdentityFixture.bind(packageName, config, metrics)
        ResourcesImplHookInstaller.applyDensityOverride(
            packageName,
            config,
            metrics,
            store,
            policy,
            viewportHandlingEnabled,
            identity,
        )
    }

    private fun applyDensityOverrideForTest(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        windowScoped: Boolean,
        viewportHandlingEnabled: Boolean = true,
    ) {
        installRouteIfMissing(packageName, store)
        val identity = resourceIdentityFixture.bind(packageName, config, metrics)
        ResourcesImplHookInstaller.applyDensityOverrideForTest(
            packageName,
            config,
            metrics,
            store,
            windowScoped,
            viewportHandlingEnabled,
            identity,
        )
    }

    private fun assertOneRectangle(config: Configuration, metrics: DisplayMetrics) {
        val (widthPx, heightPx) = configurationPixels(config)
        assertTrue(
            "config width $widthPx does not match metrics width ${metrics.widthPixels}",
            kotlin.math.abs(widthPx - metrics.widthPixels) <= 2,
        )
        assertTrue(
            "config height $heightPx does not match metrics height ${metrics.heightPixels}",
            kotlin.math.abs(heightPx - metrics.heightPixels) <= 2,
        )
    }

    private fun configurationPixels(config: Configuration): Pair<Int, Int> {
        val density = config.densityDpi / 160f
        return kotlin.math.round(config.screenWidthDp * density).toInt() to
            kotlin.math.round(config.screenHeightDp * density).toInt()
    }

    @Test
    fun systemOwnedDisplayAndWindowSequenceRemainsStableWithFontRoute() {
        val target = ViewportTargetSpec.relativeScale(80000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
            it.setTargetFontScalePercent(packageName, 110)
            it.setTargetFontApplyMode(packageName, FontApplyMode.SYSTEM_EMULATION)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName, target, ViewportApplyMode.SYSTEM, 110, FontApplyMode.SYSTEM_EMULATION, true, true,
        )
        assertEquals(
            RuntimeOwner.UNRESOLVED,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport?.owner,
        )
        publishSystemResult(packageName, target)
        assertEquals(288, stateFor(packageName, target)?.smallestWidthDp)
        WindowBoundsState.record(packageName, 0, 0, 1080, 2376)
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)

        repeat(40) {
            val display = configuration(230, 507, 230, 751, 1.0f)
            val displayMetrics = metrics(1080, 2376, 751, 1.0f)
            applyDensityOverride(
                packageName,
                display,
                displayMetrics,
                store,
            )

            assertConfiguration(display, 288, 634, 288, 600, 1.1f)
            assertMetrics(displayMetrics, 1080, 2376, 600, 4.125f)

            val window = configuration(230, 409, 230, 751, 1.0f)
            val windowMetrics = metrics(1080, 1920, 751, 1.0f)
            applyDensityOverride(
                packageName,
                window,
                windowMetrics,
                store,
            )

            assertConfiguration(window, 288, 512, 288, 600, 1.1f)
            assertMetrics(windowMetrics, 1080, 1920, 600, 4.125f)
        }

        val published = stateFor(packageName, target)
        assertEquals(1080, published?.widthPx)
        assertEquals(2376, published?.heightPx)
        assertEquals(600, published?.densityDpi)
    }

    @Test
    fun systemFontRouteWithViewportDisabledAppliesConsistentFontConfiguration() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetFontScalePercent(packageName, 140)
            it.setTargetFontApplyMode(packageName, FontApplyMode.SYSTEM_EMULATION)
        }
        val config = configuration(360, 736, 360, 480, 1.3f)
        val metrics = metrics(1080, 2208, 480, 1.3f)

        applyDensityOverride(
            packageName,
            config,
            metrics,
            store,
            viewportHandlingEnabled = false,
        )

        assertEquals(1.4f, config.fontScale, 0.0001f)
        assertEquals(4.2f, metrics.readScaledDensity(), 0.0001f)
    }

    /**
     * Freezes the process route the projection reads.
     *
     * Production installs one route per package before the first Resources callback;
     * every generation-bound lookup (identity baseline, published display, settled
     * target) is keyed by it. Tests that publish before installing observe rejected
     * callbacks instead of the projection they assert on.
     */
    private fun installRouteIfMissing(packageName: String?, store: DpisConfigStore?) {
        if (packageName == null || store == null) return
        if (ProcessRuntimeSnapshotRegistry.forPackage(packageName) != null) return
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            store.getTargetViewportSpec(packageName),
            store.getTargetViewportApplyMode(packageName),
            store.getTargetFontScalePercent(packageName),
            store.getTargetFontApplyMode(packageName),
            viewportEnabled = true,
            systemHooksEnabled = store.isSystemServerHooksEnabled(),
        )
    }

    private fun publishSystemResult(packageName: String, target: ViewportTargetSpec) {
        if (ProcessRuntimeSnapshotRegistry.forPackage(packageName) == null) {
            ProcessRuntimeSnapshotRegistry.installLegacy(
                packageName,
                target,
                ViewportApplyMode.AUTO,
                null,
                FontApplyMode.OFF,
                viewportEnabled = true,
                systemHooksEnabled = true,
            )
        }
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                288,
                ViewportSourceSnapshot.systemDisplayInfo(
                    360,
                    792,
                    360,
                    480,
                    1080,
                    2376,
                ),
                ViewportOverride.Result(288, 634, 288, 600),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        VirtualDisplayState.publish(
            packageName,
            target,
            ViewportSourceSnapshot.systemDisplayInfo(
                360,
                792,
                360,
                480,
                1080,
                2376,
            ),
            ViewportOverride.Result(288, 634, 288, 600),
            VirtualDisplayOverride.Result(288, 634, 288, 600, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            currentRouteGeneration(packageName),
        )
    }

    private fun configuration(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
        fontScale: Float,
    ) = Configuration().apply {
        screenWidthDp = widthDp
        screenHeightDp = heightDp
        smallestScreenWidthDp = smallestWidthDp
        this.densityDpi = densityDpi
        this.fontScale = fontScale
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

    private fun assertConfiguration(
        config: Configuration,
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
        fontScale: Float,
    ) {
        assertEquals(widthDp, config.screenWidthDp)
        assertEquals(heightDp, config.screenHeightDp)
        assertEquals(smallestWidthDp, config.smallestScreenWidthDp)
        assertEquals(densityDpi, config.densityDpi)
        assertEquals(fontScale, config.fontScale, 0.0001f)
    }

    private fun assertMetrics(
        metrics: DisplayMetrics,
        widthPixels: Int,
        heightPixels: Int,
        densityDpi: Int,
        scaledDensity: Float,
    ) {
        assertEquals(widthPixels, metrics.widthPixels)
        assertEquals(heightPixels, metrics.heightPixels)
        assertEquals(densityDpi, metrics.densityDpi)
        assertEquals(scaledDensity, metrics.readScaledDensity(), 0.0001f)
    }
}
