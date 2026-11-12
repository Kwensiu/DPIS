package com.dpis.module.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ResourcesImplRouteScenarioTest {
    private val packageName = "com.example.qq-route"

    @Before
    fun setUp() {
        VirtualDisplayState.set(null)
        ViewportRuntimeMarkerBridge.clearForTest()
        WindowBoundsState.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @After
    fun tearDown() {
        VirtualDisplayState.set(null)
        ViewportRuntimeMarkerBridge.clearForTest()
        WindowBoundsState.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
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

        ResourcesImplHookInstaller.applyDensityOverride(packageName, config, metrics, store)

        assertEquals(298, config.screenWidthDp)
        assertEquals(609, config.screenHeightDp)
        assertEquals(298, config.smallestScreenWidthDp)
        assertEquals(580, config.densityDpi)
        assertEquals(580, metrics.densityDpi)
        assertEquals(2208, metrics.heightPixels)
        assertEquals(1.1f, config.fontScale, 0.0001f)
    }

    @Test
    fun frozenCompatOwnerSurvivesStoreModeChanges() {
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
        ResourcesImplHookInstaller.applyDensityOverride(packageName, firstConfig, firstMetrics, store)
        assertEquals(288, firstConfig.smallestScreenWidthDp)
        assertEquals(600, firstConfig.densityDpi)

        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
        val secondConfig = configuration(360, 792, 360, 480, 1.0f)
        val secondMetrics = metrics(1080, 2376, 480, 1.0f)
        ResourcesImplHookInstaller.applyDensityOverride(packageName, secondConfig, secondMetrics, store)
        assertEquals(288, secondConfig.smallestScreenWidthDp)
        assertEquals(600, secondConfig.densityDpi)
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

        ResourcesImplHookInstaller.applyDensityOverride(packageName, config, metrics, store)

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

        ResourcesImplHookInstaller.applyDensityOverride(packageName, config, metrics, store)

        assertOneRectangle(config, metrics)
    }

    /**
     * The mutated Configuration and the callback DisplayMetrics must describe the
     * same physical rectangle. A 2px tolerance matches the marker pixel rule,
     * because dp rounded to whole pixels cannot reproduce every pixel height.
     */
    private fun assertOneRectangle(config: Configuration, metrics: DisplayMetrics) {
        val (widthPx, heightPx) = configurationPixels(config)
        org.junit.Assert.assertTrue(
            "config width $widthPx does not match metrics width ${metrics.widthPixels}",
            kotlin.math.abs(widthPx - metrics.widthPixels) <= 2,
        )
        org.junit.Assert.assertTrue(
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
            RuntimeOwner.SYSTEM_SERVER,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport?.owner,
        )
        publishSystemResult(packageName, target)
        assertEquals(288, VirtualDisplayState.getForPackage(packageName)?.smallestWidthDp)
        WindowBoundsState.record(packageName, 0, 0, 1080, 2376)
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)

        repeat(40) {
            val display = configuration(230, 507, 230, 751, 1.0f)
            val displayMetrics = metrics(1080, 2376, 751, 1.0f)
            ResourcesImplHookInstaller.applyDensityOverride(
                packageName,
                display,
                displayMetrics,
                store,
            )

            assertConfiguration(display, 288, 634, 288, 600, 1.1f)
            assertMetrics(displayMetrics, 1080, 2376, 600, 4.125f)

            val window = configuration(230, 409, 230, 751, 1.0f)
            val windowMetrics = metrics(1080, 1920, 751, 1.0f)
            ResourcesImplHookInstaller.applyDensityOverride(
                packageName,
                window,
                windowMetrics,
                store,
            )

            assertConfiguration(window, 288, 512, 288, 600, 1.1f)
            assertMetrics(windowMetrics, 1080, 1920, 600, 4.125f)
        }

        val published = VirtualDisplayState.get()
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

        ResourcesImplHookInstaller.applyDensityOverride(
            packageName,
            config,
            metrics,
            store,
            viewportHandlingEnabled = false,
        )

        assertEquals(1.4f, config.fontScale, 0.0001f)
        assertEquals(4.2f, metrics.scaledDensity, 0.0001f)
    }

    private fun publishSystemResult(packageName: String, target: ViewportTargetSpec) {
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
        scaledDensity = density * fontScale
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
        assertEquals(scaledDensity, metrics.scaledDensity, 0.0001f)
    }
}
