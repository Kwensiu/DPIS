package com.dpis.module.viewport

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.probe.RuntimeClock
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
        ViewportRuntimeMarkerBridge.clearForTest()
        com.dpis.module.viewport.window.WindowBoundsState.clearForTest()
    }

    @Test
    fun processSnapshotKeepsViewportRouteStableAfterStoreChanges() {
        val packageName = "com.example.snapshot"
        val store = DpisConfigStore(FakePrefs())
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
        assertEquals(600, config.densityDpi)
    }

    @Test
    fun systemServerResultIsNotProjectedAgainWhenMarkerMatches() {
        val packageName = "com.example.system"
        val store = DpisConfigStore(FakePrefs())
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
    fun systemOwnedWindowMetricsNormalizeDensityWithoutChangingWindowPixels() {
        val packageName = "com.example.system.window"
        val store = DpisConfigStore(FakePrefs())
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
        com.dpis.module.viewport.window.WindowBoundsState.record(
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

        assertTrue(AppProcessDensityProjection.applyMetrics(metrics, packageName, store, 1.1f))
        assertEquals(600, metrics.densityDpi)
        assertEquals(3.75f, metrics.density, 0.001f)
        assertEquals(4.125f, metrics.scaledDensity, 0.001f)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)
    }

    @Test
    fun disabledViewportDoesNotModifyConfiguration() {
        val packageName = "com.example.off"
        val store = DpisConfigStore(FakePrefs())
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
        val store = DpisConfigStore(FakePrefs())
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
    fun explicitFontScaleWinsOverIncomingMetricsRatio() {
        val packageName = "com.example.font"
        val store = DpisConfigStore(FakePrefs())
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
        val store = DpisConfigStore(FakePrefs())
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
        val store = DpisConfigStore(FakePrefs())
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
    fun projectsAbsoluteWidthUsingTheSameDensityBoundary() {
        val packageName = "com.example.target"
        val store = DpisConfigStore(FakePrefs())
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
        val store = DpisConfigStore(FakePrefs())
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
        assertEquals(375, config.densityDpi)
        assertEquals(375, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2376, metrics.heightPixels)
        assertEquals(2.34375f, metrics.density, 0.001f)
        assertEquals(2.8125f, metrics.scaledDensity, 0.001f)
    }

    /**
     * Pins the defect behind the QQ 2026-11-09 ladder capture.
     *
     * `applyConfiguration` derives its target from the configuration it is handed, so feeding its
     * own output back in divides the density by the scale again instead of converging. A capture
     * showed the resulting ladder (404, 340, 286, 240, 202, 170, ...) as real `config.densityDpi`
     * values. The physical pixel width stays constant on every rung, which is why the
     * `ResourcesImplOverrideEngine` rectangle invariant cannot reject them.
     *
     * This test documents current behaviour, not desired behaviour. When the projection gains a
     * fixed point, the second and later assertions here must change to expect 404 throughout.
     */
    @Test
    fun reapplyRelativeScaleDividesDensityAgainInsteadOfConverging() {
        val packageName = "com.example.reapply"
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(119000))

        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
        }

        val widths = mutableListOf<Int>()
        val densities = mutableListOf<Int>()
        repeat(3) {
            assertTrue(AppProcessDensityProjection.applyConfiguration(config, packageName, store))
            widths += config.smallestScreenWidthDp
            densities += config.densityDpi
            // Every rung describes the same physical rectangle, up to integer rounding.
            val widthPx = config.smallestScreenWidthDp * config.densityDpi / 160
            assertTrue("widthPx was $widthPx, expected 1080 +- 2", kotlin.math.abs(widthPx - 1080) <= 2)
        }

        assertEquals(listOf(428, 509, 605), widths)
        assertEquals(listOf(404, 340, 286), densities)
    }
}
