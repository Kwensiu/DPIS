package io.github.kwensiu.dpis.viewport

import android.util.DisplayMetrics
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportLaneResolverTest {
    @After
    fun tearDown() {
        WindowBoundsState.clearForTest()
        VirtualDisplayState.resetForHotReload()
    }

    @Test
    fun systemMarkerOnlyOwnsMatchingDisplayPixels() {
        publishDisplay()
        val record = ViewportRuntimeRecord(
            "pkg", ViewportTargetSpec.relativeScale(80000), "source", 299,
            ViewportOverride.Result(299, 658, 299, 578),
            VirtualDisplayOverride.Result(299, 658, 299, 578, 1080, 2377),
            "result", ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER, 1L,
            ViewportSourceSnapshot.SCOPE_DISPLAY, ROUTE_GENERATION,
        )
        val config = android.content.res.Configuration().apply {
            densityDpi = 578
            screenWidthDp = 360
            screenHeightDp = 736
        }
        val inset = DisplayMetrics().apply { widthPixels = 1080; heightPixels = 2208 }
        val decision = ViewportLaneResolver.resolve("pkg", config, inset, record)
        assertFalse(decision.allowsDisplayResult)
        assertEquals(ViewportLaneResolver.Lane.UNKNOWN, decision.lane)
    }

    @Test
    fun markerPixelsWithinTwoPixelsUseDisplayLane() {
        publishDisplay()
        val record = ViewportRuntimeRecord(
            "pkg", ViewportTargetSpec.relativeScale(80000), "source", 299,
            ViewportOverride.Result(299, 658, 299, 578),
            VirtualDisplayOverride.Result(299, 658, 299, 578, 1080, 2377),
            "result", ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER, 1L,
            ViewportSourceSnapshot.SCOPE_DISPLAY, ROUTE_GENERATION,
        )
        val metrics = DisplayMetrics().apply { widthPixels = 1082; heightPixels = 2375 }

        val decision = ViewportLaneResolver.resolve("pkg", null, metrics, record)

        assertTrue(decision.markerDisplayPixelsMatch)
        assertTrue(decision.allowsDisplayResult)
        assertEquals(ViewportLaneResolver.Lane.DISPLAY, decision.lane)
    }

    @Test
    fun missingMeasurementsAndMarkerRemainUnknown() {
        val decision = ViewportLaneResolver.resolve("pkg", null, null, null as ViewportRuntimeRecord?)

        assertFalse(decision.markerDisplayPixelsMatch)
        assertFalse(decision.allowsDisplayResult)
        assertEquals(ViewportLaneResolver.Lane.UNKNOWN, decision.lane)
        assertEquals("insufficient_evidence", decision.reason)
    }

    @Test
    fun matchingMarkerPixelsUseDisplayLane() {
        publishDisplay()
        val record = ViewportRuntimeRecord(
            "pkg", ViewportTargetSpec.relativeScale(80000), "source", 299,
            ViewportOverride.Result(299, 658, 299, 578),
            VirtualDisplayOverride.Result(299, 658, 299, 578, 1080, 2377),
            "result", ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER, 1L,
            ViewportSourceSnapshot.SCOPE_DISPLAY, ROUTE_GENERATION,
        )
        val metrics = DisplayMetrics().apply { widthPixels = 1080; heightPixels = 2377 }
        val decision = ViewportLaneResolver.resolve("pkg", null, metrics, record)
        assertTrue(decision.allowsDisplayResult)
        assertEquals(ViewportLaneResolver.Lane.DISPLAY, decision.lane)
    }

    private fun publishDisplay() {
        val target = ViewportTargetSpec.relativeScale(80000)
        val result = VirtualDisplayOverride.Result(299, 658, 299, 578, 1080, 2377)
        val source = ViewportSourceSnapshot.systemDisplayInfo(299, 658, 299, 578, 1080, 2377)
        VirtualDisplayState.publish(
            "pkg",
            target,
            source,
            ViewportOverride.Result(299, 658, 299, 578),
            result,
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            ROUTE_GENERATION,
        )
    }

    private companion object {
        const val ROUTE_GENERATION = 0L
    }
}
