package com.dpis.module

import com.dpis.module.resources.state.ResourcesMetricsReadReuse
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualDisplayStateTest {
    @After
    fun tearDown() {
        VirtualDisplayState.set(null)
        ResourcesMetricsReadReuse.clearForTest()
    }

    @Test
    fun doesNotReplaceExistingStateWhenSourceConfigAlreadyMatchesTarget() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))
        val inflated = VirtualDisplayOverride.Result(800, 1636, 800, 456, 2280, 4663)

        val changed = VirtualDisplayState.setUnlessDerivedFromTargetConfig(inflated, 800, 800)

        assertFalse(changed)
        assertEquals(1080, VirtualDisplayState.get()!!.widthPx)
        assertEquals(216, VirtualDisplayState.get()!!.densityDpi)
    }

    @Test
    fun doesNotReplaceExistingStateWithLowerDensityDerivedFromTargetConfig() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))
        val appBrand = VirtualDisplayOverride.Result(800, 1636, 800, 160, 800, 1636)

        val changed = VirtualDisplayState.setUnlessDerivedFromTargetConfig(appBrand, 800, 800)

        assertFalse(changed)
        assertEquals(1080, VirtualDisplayState.get()!!.widthPx)
        assertEquals(216, VirtualDisplayState.get()!!.densityDpi)
    }

    @Test
    fun initializesStateWhenNoExistingStateIsAvailable() {
        val result = VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209)

        val changed = VirtualDisplayState.setUnlessDerivedFromTargetConfig(result, 360, 800)

        assertTrue(changed)
        assertEquals(1080, VirtualDisplayState.get()!!.widthPx)
    }

    @Test
    fun exposesStableResultForAlreadyTargetConfig() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))

        val result = VirtualDisplayState.getStableTargetResult(800, 800)

        assertEquals(216, result!!.densityDpi)
        assertEquals(1080, result.widthPx)
    }

    @Test
    fun doesNotExposeStableResultForNonTargetConfig() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))

        assertEquals(null, VirtualDisplayState.getStableTargetResult(360, 800))
    }

    @Test
    fun republishingAnIdenticalResultKeepsTheMetricsReuseEntryValid() {
        val scope = Any()
        val result = VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209)
        VirtualDisplayState.set(result)
        ResourcesMetricsReadReuse.remember(scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_000L)

        // A repeat publication of the same six fields changes no published state, so the reuse
        // entry that was recorded against it is still correct.
        VirtualDisplayState.set(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))

        assertTrue(reusesMetrics(scope, 1_500L))
    }

    @Test
    fun republishingAChangedResultInvalidatesTheMetricsReuseEntry() {
        val scope = Any()
        VirtualDisplayState.set(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))
        ResourcesMetricsReadReuse.remember(scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_000L)

        VirtualDisplayState.set(VirtualDisplayOverride.Result(800, 1636, 800, 240, 1080, 2209))

        assertFalse(reusesMetrics(scope, 1_500L))
    }

    @Test
    fun packageAwareDisplayReadsDoNotCrossContaminatePackages() {
        val target = ViewportTargetSpec.relativeScale(120000)
        val source = ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376)
        val resultA = VirtualDisplayOverride.Result(360, 792, 360, 480, 1080, 2376)
        val resultB = VirtualDisplayOverride.Result(540, 1104, 540, 320, 1080, 2376)

        VirtualDisplayState.publish(
            "package.a", target, source,
            ViewportOverride.Result(360, 792, 360, 480), resultA,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
        )
        VirtualDisplayState.publish(
            "package.b", target, source,
            ViewportOverride.Result(540, 1104, 540, 320), resultB,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
        )

        assertEquals(resultA, VirtualDisplayState.getForPackage("package.a"))
        assertEquals(resultB, VirtualDisplayState.getForPackage("package.b"))
        assertEquals(null, VirtualDisplayState.getForPackage("package.missing"))
    }

    @Test
    fun recordsRequireMatchingRouteGeneration() {
        val target = ViewportTargetSpec.relativeScale(120000)
        val source = ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376)
        VirtualDisplayState.publish(
            "package.generation", target, source,
            ViewportOverride.Result(360, 792, 360, 480), null,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, 11L,
        )

        assertTrue(
            VirtualDisplayState.findForSource("package.generation", target, source, 11L) != null,
        )
        assertEquals(
            null,
            VirtualDisplayState.findForSource("package.generation", target, source, 12L),
        )
    }

    private fun reusesMetrics(scope: Any, nowNanos: Long): Boolean =
        ResourcesMetricsReadReuse.matchesDisplayMetrics(
            scope,
            480,
            3.0f.toBits(),
            3.0f.toBits(),
            1080,
            2208,
            nowNanos,
        )

    @Test
    fun recordCacheEvictsOldEntriesWithoutClearingFreshEntries() {
        for (index in 0 until 20) {
            val targetSpec = ViewportTargetSpec.relativeScale((800 + index) * 100)
            val source = ViewportSourceSnapshot.systemDisplayInfo(
                400 + index,
                800 + index,
                400 + index,
                420,
                1080,
                2208,
            )
            val viewportResult = ViewportOverride.Result(360 + index, 720 + index, 360 + index, 472)
            VirtualDisplayState.publish(
                "com.example.app",
                targetSpec,
                source,
                viewportResult,
                null,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            )
        }

        val latestTarget = ViewportTargetSpec.relativeScale(81900)
        val latestSource = ViewportSourceSnapshot.systemDisplayInfo(419, 819, 419, 420, 1080, 2208)

        assertTrue(VirtualDisplayState.recordCountForTest() <= 24)
        assertEquals(
            379,
            VirtualDisplayState.findForSource("com.example.app", latestTarget, latestSource)!!
                .effectiveSmallestWidthDp,
        )
    }

    @Test
    fun importedMarkerCanBeFoundByEffectiveSmallestWidth() {
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            "source",
            518,
            "result",
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            1000L,
        )
        VirtualDisplayState.importMarker(
            "com.example.app",
            targetSpec,
            ViewportRuntimeMarkerBridge.ParseResult.hit(marker, 0L),
        )

        val record = VirtualDisplayState.findBySignature(
            "com.example.app",
            targetSpec,
            VirtualDisplayState.signatureForSmallestWidth(518),
        )

        assertNotNull(record)
        assertEquals(518, record!!.effectiveSmallestWidthDp)
    }

    @Test
    fun importedCompleteMarkerPreservesSystemServerResultDensity() {
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            "source",
            540,
            "result",
            540,
            1104,
            540,
            320,
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            1000L,
        )
        VirtualDisplayState.importMarker(
            "com.example.app",
            targetSpec,
            ViewportRuntimeMarkerBridge.ParseResult.hit(marker, 0L),
        )

        val record = VirtualDisplayState.findBySignature(
            "com.example.app",
            targetSpec,
            VirtualDisplayState.signatureForSmallestWidth(540),
        )

        assertNotNull(record)
        assertEquals(540, record!!.viewportResult!!.smallestWidthDp)
        assertEquals(320, record.viewportResult.densityDpi)
    }

    @Test
    fun importedSystemMarkerDoesNotReuseInsetWindowHeightAsDisplayPixels() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(299, 611, 299, 578, 1080, 2208))
        val targetSpec = ViewportTargetSpec.relativeScale(83000)
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            "source",
            299,
            "result",
            299,
            658,
            299,
            578,
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            1000L,
        )

        val record = VirtualDisplayState.importMarker(
            "com.example.app",
            targetSpec,
            ViewportRuntimeMarkerBridge.ParseResult.hit(marker, 0L),
        )

        assertNotNull(record)
        assertEquals(1080, record!!.virtualDisplayResult!!.widthPx)
        assertEquals(2377, record.virtualDisplayResult.heightPx)
        assertEquals(1080, VirtualDisplayState.get()!!.widthPx)
        assertEquals(2377, VirtualDisplayState.get()!!.heightPx)
        assertTrue(VirtualDisplayState.currentIsSystemServerOwned())
    }

    @Test
    fun importedCompleteMarkerRefreshesMatchingVirtualDisplayDensity() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(540, 1104, 540, 288, 1080, 2208))
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            "source",
            540,
            "result",
            540,
            1104,
            540,
            320,
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            1000L,
        )

        val record = VirtualDisplayState.importMarker(
            "com.example.app",
            targetSpec,
            ViewportRuntimeMarkerBridge.ParseResult.hit(marker, 0L),
        )

        assertNotNull(record)
        assertNotNull(record!!.virtualDisplayResult)
        assertEquals(320, record.virtualDisplayResult!!.densityDpi)
        assertEquals(320, VirtualDisplayState.get()!!.densityDpi)
        assertEquals(1080, VirtualDisplayState.get()!!.widthPx)
        assertEquals(2208, VirtualDisplayState.get()!!.heightPx)
    }

    @Test
    fun importedMarkerReplacesCompoundedRelativeDisplay() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(518, 1138, 518, 334, 1080, 2376))
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            "source",
            432,
            "result",
            432,
            950,
            432,
            400,
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            1000L,
        )

        VirtualDisplayState.importMarker(
            "com.example.app",
            targetSpec,
            ViewportRuntimeMarkerBridge.ParseResult.hit(marker, 0L),
        )

        assertEquals(432, VirtualDisplayState.get()!!.smallestWidthDp)
        assertEquals(400, VirtualDisplayState.get()!!.densityDpi)
        assertEquals(1080, VirtualDisplayState.get()!!.widthPx)
        assertEquals(2376, VirtualDisplayState.get()!!.heightPx)
    }

    @Test
    fun invalidatesStaleDisplayStateWhenFullscreenBoundsReturn() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(432, 324, 432, 533, 1920, 1440))

        val invalidated = VirtualDisplayState.invalidateIfFullscreenBoundsConflict(0, 0, 1080, 2376)

        assertNotNull(invalidated)
        assertEquals(1920, invalidated!!.widthPx)
        assertEquals(null, VirtualDisplayState.get())
        assertEquals(0, VirtualDisplayState.recordCountForTest())
    }

    @Test
    fun keepsDisplayStateForOffsetWindowBounds() {
        VirtualDisplayState.set(VirtualDisplayOverride.Result(432, 324, 432, 533, 1920, 1440))

        val invalidated =
            VirtualDisplayState.invalidateIfFullscreenBoundsConflict(484, 144, 2404, 1584)

        assertEquals(null, invalidated)
        assertNotNull(VirtualDisplayState.get())
    }
}
