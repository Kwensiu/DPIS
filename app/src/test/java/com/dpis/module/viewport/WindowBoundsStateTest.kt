package com.dpis.module.viewport

import android.content.res.Configuration
import android.graphics.Rect
import com.dpis.module.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowBoundsStateTest {
    @After
    fun tearDown() {
        WindowBoundsState.clearForTest()
        VirtualDisplayState.set(null)
        ResourcesMetricsReadReuse.clearForTest()
    }

    @Test
    fun recentPhysicalWindowContradictsDisplayBaseline() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 0, 0, 1080, 1440)

        assertTrue(
            WindowBoundsState.isRecentWindow(
                "package",
                ViewportOverride.Result(432, 950, 432, 400),
            ),
        )
    }

    @Test
    fun fullscreenPhysicalWindowDoesNotContradictDisplayBaseline() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 0, 0, 1080, 2376)

        assertFalse(
            WindowBoundsState.isRecentWindow(
                "package",
                ViewportOverride.Result(432, 950, 432, 400),
            ),
        )
    }

    @Test
    fun matchingFullscreenObservationEndsWindowEvidence() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 759, 144, 1839, 2064)
        WindowBoundsState.record("package", 0, 0, 1080, 2376)
        WindowBoundsState.record("package", 0, 0, 1080, 2376)

        assertFalse(
            WindowBoundsState.isRecentWindow(
                "package",
                ViewportOverride.Result(432, 950, 432, 400),
            ),
        )
    }

    @Test
    fun matchesConfigurationAspectForWideSplitWindow() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 278, 144, 2196, 1223)
        val config = Configuration().apply {
            screenWidthDp = 639
            screenHeightDp = 360
        }

        assertTrue(WindowBoundsState.matchesWindowConfiguration("package", config))
    }

    @Test
    fun metricsShapeCanIdentifyInsetWindowBeforeConfigurationCatchesUp() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 0, 84, 1080, 2292)

        assertTrue(WindowBoundsState.matchesWindowMetrics("package", 1080, 2208))
        assertFalse(WindowBoundsState.matchesWindowMetrics("package", 1080, 2376))
    }

    @Test
    fun doesNotTreatFullscreenConfigurationAsWindowFromFullscreenSnapshot() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 0, 0, 1080, 2376)
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
        }

        assertFalse(WindowBoundsState.matchesWindowConfiguration("package", config))
    }

    @Test
    fun copiedDisplayConfigurationStopsBeingWindowEvidenceAfterFullscreenTransitionStarts() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 759, 144, 1839, 2064)
        val copiedDisplay = Configuration().apply {
            screenWidthDp = 432
            screenHeightDp = 950
            smallestScreenWidthDp = 432
            densityDpi = 400
        }

        assertTrue(
            WindowBoundsState.isWindowScopedForConfiguration("package", copiedDisplay),
        )

        WindowBoundsState.record("package", 0, 0, 1080, 2376)

        assertFalse(
            WindowBoundsState.isWindowScopedForConfiguration("package", copiedDisplay),
        )
        assertTrue(WindowBoundsState.hasActiveWindow("package"))
    }

    @Test
    fun systemBarExcludedFullscreenConfigurationIsNotWindowScoped() {
        publishSystemServerDisplay()
        val contentConfiguration = configuration(widthDp = 360, heightDp = 736, densityDpi = 480)

        assertFalse(
            WindowBoundsState.isWindowScopedForConfiguration("package", contentConfiguration),
        )
    }

    @Test
    fun smallerShareConfigurationWithoutWindowMetricsRemainsWindowScoped() {
        publishSystemServerDisplay()
        val shareConfiguration = configuration(widthDp = 360, heightDp = 640, densityDpi = 480)

        assertTrue(
            WindowBoundsState.isWindowScopedForConfiguration("package", shareConfiguration),
        )
    }

    @Test
    fun windowEpisodeInvalidatesMetricsReuseOnlyWhenBoundsChange() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        val scope = Any()
        rememberFullscreenMetrics(scope)
        assertTrue(matchesFullscreenMetrics(scope))

        WindowBoundsState.record("package", 759, 144, 1839, 2064)
        assertFalse(matchesFullscreenMetrics(scope))

        rememberFullscreenMetrics(scope)
        WindowBoundsState.record("package", 759, 144, 1839, 2064)
        assertTrue(matchesFullscreenMetrics(scope))

        WindowBoundsState.record("package", 0, 0, 1080, 2376)
        WindowBoundsState.record("package", 0, 0, 1080, 2376)
        assertFalse(matchesFullscreenMetrics(scope))
    }

    @Test
    fun callbackPixelsReplaceLatchedWindowWhenTheyDifferFromTheDisplay() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 759, 144, 1839, 2064)

        val adopted = WindowBoundsState.pixelsForCallback("package", 1080, 1440)

        assertTrue(adopted == WindowBoundsState.PhysicalBounds(1080, 1440))
        assertTrue(
            WindowBoundsState.currentWindowBounds("package") ==
                    WindowBoundsState.PhysicalBounds(1080, 1440),
        )
    }

    @Test
    fun displaySizedCallbackKeepsTheLatchedWindow() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 759, 144, 1839, 2064)

        val adopted = WindowBoundsState.pixelsForCallback("package", 1080, 2376)

        assertTrue(adopted == WindowBoundsState.PhysicalBounds(1080, 1920))
        assertTrue(WindowBoundsState.hasActiveWindow("package"))
    }

    @Test
    fun landscapeDisplayPixelsDoNotReuseAPortraitWindow() {
        publishDisplay(VirtualDisplayOverride.Result(832, 468, 468, 369, 1921, 1081))
        WindowBoundsState.record("package", 759, 144, 1839, 2064)

        val adopted = WindowBoundsState.pixelsForCallback("package", 1921, 1081)

        assertTrue(adopted == null)
        assertTrue(
            WindowBoundsState.currentWindowBounds("package") ==
                    WindowBoundsState.PhysicalBounds(1080, 1920),
        )
    }

    @Test
    fun interleavedFullscreenObservationDoesNotDropActiveWindow() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 0, 0, 1080, 2376)
        WindowBoundsState.record("package", 759, 144, 1839, 2064)
        VirtualDisplayState.set(null)

        WindowBoundsState.record("package", 0, 0, 1080, 2376)

        assertTrue(WindowBoundsState.hasActiveWindow("package"))
        assertTrue(
            WindowBoundsState.currentWindowBounds("package") ==
                    WindowBoundsState.PhysicalBounds(1080, 1920)
        )

        WindowBoundsState.record("package", 0, 0, 1080, 2376)
        assertFalse(WindowBoundsState.hasActiveWindow("package"))
    }

    @Test
    fun fullscreenFromUnrelatedMetricsSourceDoesNotEndWindowEpisode() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        val windowSource = Any()
        val displaySource = Any()
        WindowBoundsState.record("package", rect(759, 144, 1839, 2064), windowSource)

        assertFalse(
            WindowBoundsState.recordAndShouldInvalidateDisplay(
                "package",
                rect(0, 0, 1080, 2376),
                displaySource,
            ),
        )
        assertTrue(WindowBoundsState.hasActiveWindow("package"))
        assertTrue(
            WindowBoundsState.recordAndShouldInvalidateDisplay(
                "package",
                rect(0, 0, 1080, 2376),
                displaySource,
            ),
        )

        assertFalse(WindowBoundsState.hasActiveWindow("package"))
    }

    @Test
    fun fullscreenFromSameMetricsSourceEndsWindowEpisodeAfterConfirmation() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        val windowSource = Any()
        WindowBoundsState.record("package", rect(759, 144, 1839, 2064), windowSource)
        assertTrue(WindowBoundsState.hasActiveWindow("package"))

        assertFalse(
            WindowBoundsState.recordAndShouldInvalidateDisplay(
                "package",
                rect(0, 0, 1080, 2376),
                windowSource,
            ),
        )
        assertTrue(WindowBoundsState.hasActiveWindow("package"))

        assertTrue(
            WindowBoundsState.recordAndShouldInvalidateDisplay(
                "package",
                rect(0, 0, 1080, 2376),
                windowSource,
            ),
        )

        assertFalse(WindowBoundsState.hasActiveWindow("package"))
    }

    @Test
    fun originAlignedSplitDoesNotClearTheDisplay() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))

        assertFalse(
            WindowBoundsState.recordAndShouldInvalidateDisplay(
                "package",
                rect(0, 0, 1080, 1116),
                Any(),
            ),
        )

        assertTrue(VirtualDisplayState.get() != null)
        assertTrue(
            WindowBoundsState.currentWindowBounds("package") ==
                    WindowBoundsState.PhysicalBounds(1080, 1116),
        )
    }

    @Test
    fun largerOriginRectBecomesTheDisplayAfterStoredWindowPixels() {
        publishDisplay(VirtualDisplayOverride.Result(432, 324, 432, 533, 1920, 1440))

        assertTrue(
            WindowBoundsState.recordAndShouldInvalidateDisplay(
                "package",
                rect(0, 0, 1080, 2376),
                Any(),
            ),
        )
        assertFalse(WindowBoundsState.hasActiveWindow("package"))

        VirtualDisplayState.set(null)
        WindowBoundsState.record("package", 759, 144, 1839, 2064)
        WindowBoundsState.record("package", 0, 0, 1080, 2376)
        WindowBoundsState.record("package", 0, 0, 1080, 2376)

        assertFalse(WindowBoundsState.hasActiveWindow("package"))
    }

    @Test
    fun hotReloadDropsTheRememberedWindow() {
        publishDisplay(VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376))
        WindowBoundsState.record("package", 759, 144, 1839, 2064)

        WindowBoundsState.resetForHotReload()

        assertFalse(WindowBoundsState.hasActiveWindow("package"))
    }

    private fun publishDisplay(result: VirtualDisplayOverride.Result) {
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            result.widthDp,
            result.heightDp,
            result.smallestWidthDp,
            result.densityDpi,
            result.widthPx,
            result.heightPx,
        )
        VirtualDisplayState.publish(
            "package",
            ViewportTargetSpec.absoluteDp(result.smallestWidthDp),
            source,
            ViewportOverride.Result(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
            ),
            result,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
        )
    }

    private fun rememberFullscreenMetrics(scope: Any) {
        ResourcesMetricsReadReuse.remember(
            scope,
            400,
            2.5f.toBits(),
            2.5f.toBits(),
            1080,
            2376,
            1_000L,
        )
    }

    private fun publishSystemServerDisplay() {
        val target = ViewportTargetSpec.absoluteDp(299)
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            432,
            950,
            432,
            400,
            1080,
            2376,
        )
        val result = ViewportOverride.Result(299, 658, 299, 578)
        val display = VirtualDisplayOverride.Result(299, 658, 299, 578, 1080, 2376)
        VirtualDisplayState.publish(
            "package",
            target,
            source,
            result,
            display,
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
        )
    }

    private fun configuration(widthDp: Int, heightDp: Int, densityDpi: Int) =
        Configuration().apply {
            screenWidthDp = widthDp
            screenHeightDp = heightDp
            smallestScreenWidthDp = minOf(widthDp, heightDp)
            this.densityDpi = densityDpi
        }

    private fun rect(left: Int, top: Int, right: Int, bottom: Int): Rect {
        return Rect().apply {
            this.left = left
            this.top = top
            this.right = right
            this.bottom = bottom
        }
    }

    private fun matchesFullscreenMetrics(scope: Any): Boolean {
        return ResourcesMetricsReadReuse.matchesDisplayMetrics(
            scope,
            400,
            2.5f.toBits(),
            2.5f.toBits(),
            1080,
            2376,
            1_001L,
        )
    }
}
