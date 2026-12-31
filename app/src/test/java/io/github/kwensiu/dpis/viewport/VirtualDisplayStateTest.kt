package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualDisplayStateTest {
    @After
    fun tearDown() {
        VirtualDisplayState.resetForHotReload()
        ResourcesMetricsReadReuse.clearForTest()
    }

    @Test
    fun doesNotReplaceExistingStateWhenSourceConfigAlreadyMatchesTarget() {
        publishState(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))
        val inflated = VirtualDisplayOverride.Result(800, 1636, 800, 456, 2280, 4663)

        val changed = VirtualDisplayState.setUnlessDerivedFromTargetConfig(
            PACKAGE_NAME, TARGET_SPEC, inflated, 800, 800, ROUTE_GENERATION,
        )

        assertFalse(changed)
        assertEquals(1080, currentResult()!!.widthPx)
        assertEquals(216, currentResult()!!.densityDpi)
    }

    @Test
    fun doesNotReplaceExistingStateWithLowerDensityDerivedFromTargetConfig() {
        publishState(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))
        val appBrand = VirtualDisplayOverride.Result(800, 1636, 800, 160, 800, 1636)

        val changed = VirtualDisplayState.setUnlessDerivedFromTargetConfig(
            PACKAGE_NAME, TARGET_SPEC, appBrand, 800, 800, ROUTE_GENERATION,
        )

        assertFalse(changed)
        assertEquals(1080, currentResult()!!.widthPx)
        assertEquals(216, currentResult()!!.densityDpi)
    }

    @Test
    fun initializesStateWhenNoExistingStateIsAvailable() {
        val result = VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209)

        val changed = VirtualDisplayState.setUnlessDerivedFromTargetConfig(
            PACKAGE_NAME, TARGET_SPEC, result, 360, 800, ROUTE_GENERATION,
        )
        publishState(result)

        assertTrue(changed)
        assertEquals(1080, currentResult()!!.widthPx)
    }

    @Test
    fun exposesStableResultForAlreadyTargetConfig() {
        publishState(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))

        val result = VirtualDisplayState.getStableTargetResult(
            PACKAGE_NAME, TARGET_SPEC, 800, 800, ROUTE_GENERATION,
        )

        assertEquals(216, result!!.densityDpi)
        assertEquals(1080, result.widthPx)
    }

    @Test
    fun doesNotExposeStableResultForNonTargetConfig() {
        publishState(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))

        assertEquals(
            null,
            VirtualDisplayState.getStableTargetResult(
                PACKAGE_NAME, TARGET_SPEC, 360, 800, ROUTE_GENERATION,
            ),
        )
    }

    @Test
    fun republishingAnIdenticalResultKeepsTheMetricsReuseEntryValid() {
        val scope = Any()
        val result = VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209)
        publishState(result)
        ResourcesMetricsReadReuse.remember(scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_000L)

        // A repeat publication of the same six fields changes no published state, so the reuse
        // entry that was recorded against it is still correct.
        publishState(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))

        assertTrue(reusesMetrics(scope, 1_500L))
    }

    @Test
    fun republishingAChangedResultInvalidatesTheMetricsReuseEntry() {
        val scope = Any()
        publishState(VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209))
        ResourcesMetricsReadReuse.remember(scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_000L)

        publishState(VirtualDisplayOverride.Result(800, 1636, 800, 240, 1080, 2209))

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
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, ROUTE_GENERATION,
        )
        VirtualDisplayState.publish(
            "package.b", target, source,
            ViewportOverride.Result(540, 1104, 540, 320), resultB,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, ROUTE_GENERATION,
        )

        assertEquals(
            resultA,
            VirtualDisplayState.getForTarget("package.a", target, null, ROUTE_GENERATION),
        )
        assertEquals(
            resultB,
            VirtualDisplayState.getForTarget("package.b", target, null, ROUTE_GENERATION),
        )
        assertEquals(
            null,
            VirtualDisplayState.getForTarget("package.missing", target, null, ROUTE_GENERATION),
        )
    }

    @Test
    fun displayReadsMatchEquivalentTargetsOnlyWithinThePublishingGeneration() {
        val relative = VirtualDisplayOverride.Result(360, 792, 360, 480, 1080, 2376)
        val absolute = VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2376)
        publishState(relative, targetSpec = ViewportTargetSpec.relativeScale(120000))
        publishState(absolute, targetSpec = ViewportTargetSpec.absoluteDp(540))

        val query = ViewportTargetSpec.relativeScale(120000)
        assertEquals(relative, currentResult(targetSpec = query))
        assertEquals(absolute, currentResult(targetSpec = ViewportTargetSpec.absoluteDp(540)))
        assertNull(currentResult(targetSpec = ViewportTargetSpec.relativeScale(120001)))
        assertNull(currentResult(targetSpec = query, routeGeneration = ROUTE_GENERATION + 1))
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
        var latestTarget = ViewportTargetSpec.off()
        var latestSource = ViewportSourceSnapshot.systemDisplayInfo(1, 1, 1, 1, 1, 1)
        val oldestTarget = ViewportTargetSpec.relativeScale(800 * 100)
        val oldestSource = ViewportSourceSnapshot.systemDisplayInfo(400, 800, 400, 420, 1080, 2208)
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
            latestTarget = targetSpec
            latestSource = source
            val viewportResult = ViewportOverride.Result(360 + index, 720 + index, 360 + index, 472)
            VirtualDisplayState.publish(
                "com.example.app",
                targetSpec,
                source,
                viewportResult,
                null,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                ROUTE_GENERATION,
            )

        }
        // The cache is bounded: publishing more routes than it holds drops the oldest
        // entry instead of growing without limit or clearing the whole map.
        assertEquals(
            null,
            VirtualDisplayState.findForSource(
                "com.example.app", oldestTarget, oldestSource, ROUTE_GENERATION,
            ),
        )
        assertTrue(VirtualDisplayState.recordCountForTest() < 20 * 3)
        assertEquals(
            379,
            VirtualDisplayState.findForSource(
                "com.example.app", latestTarget, latestSource, ROUTE_GENERATION,
            )!!.effectiveSmallestWidthDp,
        )
    }

    @Test
    fun importedMarkerCanBeFoundByEffectiveSmallestWidth() {
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            canonicalSourceSignature(360, 792, 360, 480, 1080, 2376),
            518,
            "result",
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            1000L,
        )
        VirtualDisplayState.importMarker(
            "com.example.app",
            targetSpec,
            ViewportRuntimeMarkerBridge.ParseResult.hit(marker, 0L),
            ROUTE_GENERATION,
        )

        val record = VirtualDisplayState.findBySignature(
            "com.example.app",
            targetSpec,
            VirtualDisplayState.signatureForSmallestWidth(518),
            ROUTE_GENERATION,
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
            canonicalSourceSignature(540, 1104, 540, 288, 1080, 2208),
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
            ROUTE_GENERATION,
        )

        val record = VirtualDisplayState.findBySignature(
            "com.example.app",
            targetSpec,
            VirtualDisplayState.signatureForSmallestWidth(540),
            ROUTE_GENERATION,
        )

        assertNotNull(record)
        assertEquals(540, record!!.viewportResult!!.smallestWidthDp)
        assertEquals(320, record.viewportResult.densityDpi)
    }

    @Test
    fun importedSystemMarkerDoesNotReuseInsetWindowHeightAsDisplayPixels() {
        val targetSpec = ViewportTargetSpec.relativeScale(83000)
        publishState(
            VirtualDisplayOverride.Result(299, 611, 299, 578, 1080, 2208),
            "com.example.app", targetSpec,
        )
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            canonicalSourceSignature(299, 611, 299, 578, 1080, 2208),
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
            ROUTE_GENERATION,
        )

        assertNotNull(record)
        assertEquals(1080, record!!.virtualDisplayResult!!.widthPx)
        assertEquals(2377, record.virtualDisplayResult.heightPx)
        val current = VirtualDisplayState.getForTarget(
            "com.example.app", targetSpec, null, ROUTE_GENERATION,
        )
        assertEquals(1080, current!!.widthPx)
        assertEquals(2377, current.heightPx)
        assertTrue(
            VirtualDisplayState.isSystemServerOwned(
                "com.example.app",
                targetSpec,
                ROUTE_GENERATION
            ),
        )
    }

    @Test
    fun importedCompleteMarkerRefreshesMatchingVirtualDisplayDensity() {
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        publishState(
            VirtualDisplayOverride.Result(540, 1104, 540, 288, 1080, 2208),
            "com.example.app", targetSpec,
        )
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            canonicalSourceSignature(540, 1104, 540, 288, 1080, 2208),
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
            ROUTE_GENERATION,
        )

        assertNotNull(record)
        assertNotNull(record!!.virtualDisplayResult)
        assertEquals(320, record.virtualDisplayResult!!.densityDpi)
        val current = VirtualDisplayState.getForTarget(
            "com.example.app", targetSpec, null, ROUTE_GENERATION,
        )
        assertEquals(320, current!!.densityDpi)
        assertEquals(1080, current.widthPx)
        assertEquals(2208, current.heightPx)
    }

    @Test
    fun importedMarkerReplacesCompoundedRelativeDisplay() {
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        publishState(
            VirtualDisplayOverride.Result(518, 1138, 518, 334, 1080, 2376),
            "com.example.app", targetSpec,
        )
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            "package",
            targetSpec.fingerprint(),
            canonicalSourceSignature(518, 1138, 518, 334, 1080, 2376),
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
            ROUTE_GENERATION,
        )

        val current = VirtualDisplayState.getForTarget(
            "com.example.app", targetSpec, null, ROUTE_GENERATION,
        )
        assertEquals(432, current!!.smallestWidthDp)
        assertEquals(400, current.densityDpi)
        assertEquals(1080, current.widthPx)
        assertEquals(2376, current.heightPx)
    }

    @Test
    fun invalidatesStaleDisplayStateWhenFullscreenBoundsReturn() {
        val targetSpec = ViewportTargetSpec.absoluteDp(432)
        publishState(
            VirtualDisplayOverride.Result(432, 324, 432, 533, 1920, 1440),
            PACKAGE_NAME, targetSpec,
        )

        val invalidated = VirtualDisplayState.invalidateIfFullscreenBoundsConflict(
            PACKAGE_NAME, targetSpec, ROUTE_GENERATION, 0, 0, 1080, 2376,
        )

        assertNotNull(invalidated)
        assertEquals(1920, invalidated!!.widthPx)
        assertEquals(
            null,
            VirtualDisplayState.getForTarget(PACKAGE_NAME, targetSpec, null, ROUTE_GENERATION),
        )
        assertEquals(0, VirtualDisplayState.recordCountForTest())
    }

    @Test
    fun keepsDisplayStateForOffsetWindowBounds() {
        val targetSpec = ViewportTargetSpec.absoluteDp(432)
        publishState(
            VirtualDisplayOverride.Result(432, 324, 432, 533, 1920, 1440),
            PACKAGE_NAME, targetSpec,
        )

        val invalidated = VirtualDisplayState.invalidateIfFullscreenBoundsConflict(
            PACKAGE_NAME, targetSpec, ROUTE_GENERATION, 484, 144, 2404, 1584,
        )

        assertEquals(null, invalidated)
        assertNotNull(
            VirtualDisplayState.getForTarget(PACKAGE_NAME, targetSpec, null, ROUTE_GENERATION),
        )
    }

    /**
     * The signature a published [ViewportSourceSnapshot] would carry.
     *
     * A marker fixture that invents its own source signature cannot match the record
     * `VirtualDisplayState.publish` stored, so `importMarker` never sees the existing
     * display and silently stops exercising the reuse path the test is named for.
     */
    private fun canonicalSourceSignature(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
        widthPx: Int,
        heightPx: Int,
    ): String = ViewportSourceSnapshot.systemDisplayInfo(
        widthDp, heightDp, smallestWidthDp, densityDpi, widthPx, heightPx,
    ).sourceSignature()

    private fun publishState(
        result: VirtualDisplayOverride.Result,
        packageName: String = PACKAGE_NAME,
        targetSpec: ViewportTargetSpec = TARGET_SPEC,
        routeGeneration: Long = ROUTE_GENERATION,
    ) {
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            result.widthDp,
            result.heightDp,
            result.smallestWidthDp,
            result.densityDpi,
            result.widthPx,
            result.heightPx,
        )
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            source,
            ViewportOverride.Result(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
            ),
            result,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            routeGeneration,
        )
    }

    private fun currentResult(
        packageName: String = PACKAGE_NAME,
        targetSpec: ViewportTargetSpec = TARGET_SPEC,
        routeGeneration: Long = ROUTE_GENERATION,
    ): VirtualDisplayOverride.Result? = VirtualDisplayState.getForTarget(
        packageName, targetSpec, null, routeGeneration,
    )

    private companion object {
        const val PACKAGE_NAME = "com.example.state"
        const val ROUTE_GENERATION = 0L
        val TARGET_SPEC = ViewportTargetSpec.absoluteDp(800)
    }
}
