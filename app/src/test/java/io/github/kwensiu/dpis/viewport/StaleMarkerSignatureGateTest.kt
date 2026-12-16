package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pins how a stale marker is distinguished from a fresh one, and what the resolver does with
 * each.
 *
 * `TargetViewportWidthResolver` accepts a fresh marker only when its source or result
 * signature matches the configuration being resolved (`:201`), but the
 * `stale-system-marker` branch below it imports the record with no such comparison (`:205-216`).
 * The QQ 2026-11-09 trace capture resolved 98 of 256 override records through that unchecked
 * branch.
 *
 * Scope note: the JVM harness cannot write the system property that `publish` uses, so
 * `read` falls back to the process-local map, which parses without `allowStale` and reports
 * `empty` rather than `stale`. `isStaleSystemMarker` therefore never becomes true here, and
 * the unchecked adoption itself is not reachable from a unit test. These tests pin the parts
 * that are: the freshness boundary in the bridge, and the fact that a foreign-keyed marker is
 * rejected while it is fresh.
 */
class StaleMarkerSignatureGateTest {
    private lateinit var store: DpisConfigStore

    @Before
    fun setUp() {
        ViewportRuntimeMarkerBridge.clearForTest()
        VirtualDisplayState.resetForHotReload()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        store = DpisConfigStore(FakePrefs())
        store.setSystemServerHooksEnabled(true)
        store.setTargetViewportSpec(
            PACKAGE_NAME,
            ViewportTargetSpec.relativeScale(SCALE_MILLI_PERCENT),
        )
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.AUTO)
    }

    @After
    fun tearDown() {
        ViewportRuntimeMarkerBridge.clearForTest()
        VirtualDisplayState.resetForHotReload()
        TargetViewportWidthResolver.resetResolveCacheForTest()
    }

    /**
     * A fresh marker is rejected when its signatures do not describe the incoming source.
     */
    @Test
    fun freshMarkerWithUnrelatedSourceIsNotApplied() {
        publishMarker(markerPublishedAtMillis())

        val resolution = TargetViewportWidthResolver.resolve(store, PACKAGE_NAME, unrelatedSource())

        assertNotEquals(ViewportTargetResolution.REASON_SYSTEM_MARKER, resolution.reason)
        assertNotEquals(REASON_STALE_SYSTEM_MARKER, resolution.reason)
    }

    /**
     * Past the freshness window the bridge reports `stale`, which is what the resolver's
     * unchecked branch keys on. Only `readAllowingStale` exposes it during a JVM test.
     */
    @Test
    fun markerPastTheFreshnessWindowReportsStale() {
        publishMarker(staleMarkerPublishMillis())
        val now = RuntimeClock.crossProcessMarkerMillis()

        val fresh = ViewportRuntimeMarkerBridge.read(PACKAGE_NAME, null, now)
        val stale = ViewportRuntimeMarkerBridge.readAllowingStale(PACKAGE_NAME, null, now)

        assertFalse(fresh.hit)
        assertTrue("expected an expired marker to be readable", stale.hit)
        assertTrue("age should exceed the freshness window", stale.ageMillis > MARKER_MAX_AGE_MILLIS)
    }

    private fun publishMarker(publishedAtMillis: Long) {
        val record = ViewportRuntimeMarkerBridge.createRecord(
            PACKAGE_NAME,
            /* targetSmallestWidthDp = */ 428,
            /* sourceWidthDp = */ 428,
            /* sourceHeightDp = */ 941,
            /* sourceSmallestWidthDp = */ 428,
            /* sourceDensityDpi = */ 404,
            /* resultWidthDp = */ 428,
            /* resultHeightDp = */ 941,
            /* resultSmallestWidthDp = */ 428,
            /* resultDensityDpi = */ 404,
            /* provenance = */ ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            publishedAtMillis,
        )
        assertTrue(ViewportRuntimeMarkerBridge.publish(PACKAGE_NAME, record))
    }

    /** A source that encodes a different rung of the ladder (605dp at 286dpi). */
    private fun unrelatedSource(): ViewportSourceSnapshot = ViewportSourceSnapshot.systemDisplayInfo(
        605,
        1329,
        605,
        286,
        1080,
        2376,
    )

    private fun markerPublishedAtMillis(): Long = RuntimeClock.crossProcessMarkerMillis()

    /** Past the freshness window, so `parseAllowingStale` still returns it. */
    private fun staleMarkerPublishMillis(): Long =
        RuntimeClock.crossProcessMarkerMillis() - MARKER_MAX_AGE_MILLIS - 1_000L

    private companion object {
        const val PACKAGE_NAME = "com.example.dpis.stale"
        const val SCALE_MILLI_PERCENT = 119_000
        const val REASON_STALE_SYSTEM_MARKER = "stale-system-marker"

        /**
         * Mirrors `ViewportRuntimeMarkerBridge`'s private freshness window so this test states
         * the boundary it depends on instead of hiding it behind a magic offset.
         */
        const val MARKER_MAX_AGE_MILLIS = 30_000L
    }
}
