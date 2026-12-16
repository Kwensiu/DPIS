package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.runtime.resources.ResourceProjectionCoordinator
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
