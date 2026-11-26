package com.dpis.module.runtime.resources

import com.dpis.module.resources.projection.ResourceProjectionCoordinator

import com.dpis.module.viewport.ViewportOverride
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourcesImplDisplayLaneGateTest {
    private val fullscreen = ViewportOverride.Result(
        widthDp = 335,
        heightDp = 737,
        smallestWidthDp = 335,
        densityDpi = 516,
    )

    @Test
    fun systemMarkerDisplayResultCannotLandOnInsetMetrics() {
        assertFalse(
            ResourceProjectionCoordinator.shouldAcceptDisplayResultForMetricsForTest(
                fullscreen, 1080, 2208,
            )
        )
        assertTrue(
            ResourceProjectionCoordinator.shouldAcceptDisplayResultForMetricsForTest(
                fullscreen, 1080, 2377,
            )
        )
    }

    @Test
    fun appProcessBorrowDisplayResultUsesTheSamePhysicalGate() {
        assertFalse(
            ResourceProjectionCoordinator.shouldAcceptDisplayResultForMetricsForTest(
                fullscreen, 1080, 2208,
            )
        )
    }
}
