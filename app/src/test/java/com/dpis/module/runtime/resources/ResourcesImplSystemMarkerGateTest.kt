package com.dpis.module.runtime.resources

import com.dpis.module.resources.projection.ResourceProjectionCoordinator

import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportTargetResolution
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourcesImplSystemMarkerGateTest {
    @Test
    fun mismatchedSystemMarkerCannotLandAsDisplayOnInsetMetrics() {
        val display = ViewportOverride.Result(335, 737, 335, 516)
        listOf(
            ViewportTargetResolution.REASON_SYSTEM_MARKER,
            "system-marker-source",
            "system-marker-result",
        ).forEach { reason ->
            assertTrue(
                ResourceProjectionCoordinator.shouldRejectSystemMarkerForMetricsForTest(
                    reason, display, 1080, 2208, 1080, 2377,
                )
            )
        }
        assertFalse(
            ResourceProjectionCoordinator.shouldRejectSystemMarkerForMetricsForTest(
                ViewportTargetResolution.REASON_SYSTEM_MARKER,
                display,
                1080,
                2377,
                1080,
                2377,
            )
        )
    }

    @Test
    fun markerPhysicalRectangleWinsOverDerivedResultPixels() {
        val derivedFromInset = ViewportOverride.Result(335, 685, 335, 516)
        assertTrue(
            ResourceProjectionCoordinator.shouldRejectSystemMarkerForMetricsForTest(
                ViewportTargetResolution.REASON_SYSTEM_MARKER,
                derivedFromInset,
                1080,
                2208,
                1080,
                2377,
            )
        )
        assertFalse(
            ResourceProjectionCoordinator.shouldRejectSystemMarkerForMetricsForTest(
                ViewportTargetResolution.REASON_SYSTEM_MARKER,
                derivedFromInset,
                1080,
                2377,
                1080,
                2377,
            )
        )
    }
}
