package io.github.kwensiu.dpis.viewport

import android.graphics.Rect
import io.github.kwensiu.dpis.viewport.window.WindowMode
import io.github.kwensiu.dpis.viewport.window.WindowScopeDecision
import io.github.kwensiu.dpis.viewport.window.WindowScopeDetector
import io.github.kwensiu.dpis.viewport.window.WindowScopeEvidence
import io.github.kwensiu.dpis.viewport.window.WindowScopeInput
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind
import io.github.kwensiu.dpis.viewport.window.WindowScopeResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowScopeResolverTest {
    @Test
    fun registeringAnOlderDetectorAgainKeepsTheNewestDetectorFirst() {
        val older = object : WindowScopeDetector {
            override fun detect(input: WindowScopeInput): WindowScopeDecision =
                WindowScopeDecision(WindowScopeKind.DISPLAY)
        }
        try {
            WindowScopeResolver.register(older)
            WindowScopeResolver.register(object : WindowScopeDetector {
                override fun detect(input: WindowScopeInput): WindowScopeDecision =
                    WindowScopeDecision(WindowScopeKind.WINDOW, WindowScopeEvidence.PLATFORM_BOUNDS)
            })
            WindowScopeResolver.register(older)

            val decision = WindowScopeResolver.resolve(null)

            assertEquals(WindowScopeKind.WINDOW, decision.kind)
            assertEquals(WindowScopeEvidence.PLATFORM_BOUNDS, decision.evidence)
        } finally {
            WindowScopeResolver.resetForTest()
        }
    }

    @Test
    fun resetDuringDetectionOnlyAffectsTheNextResolution() {
        val task = ColorOsTask()
        try {
            WindowScopeResolver.register(object : WindowScopeDetector {
                private var firstPass = true

                override fun detect(input: WindowScopeInput): WindowScopeDecision? {
                    if (firstPass) {
                        firstPass = false
                        WindowScopeResolver.resetForTest()
                        return null
                    }
                    return WindowScopeDecision(WindowScopeKind.DISPLAY)
                }
            })

            assertEquals(WindowScopeKind.DISPLAY, WindowScopeResolver.resolve(null, task).kind)
            assertEquals(WindowScopeEvidence.COLOROS_TASK_UTILS, WindowScopeResolver.resolve(null, task).evidence)
        } finally {
            WindowScopeResolver.resetForTest()
        }
    }

    @Test
    fun colorOsTaskEvidenceIsPreferredWhenAvailable() {
        val decision = WindowScopeResolver.resolve(null, ColorOsTask())

        assertEquals(WindowScopeKind.WINDOW, decision.kind)
        assertEquals(WindowScopeEvidence.COLOROS_TASK_UTILS, decision.evidence)
        assertEquals(WindowMode.FREEFORM, decision.mode)
        assertTrue(ViewportConfigurationScope.isWindowScoped(null, ColorOsTask()))
    }

    @Test
    fun inconclusiveActualBoundsKeepVendorTaskEvidence() {
        val bounds = Rect().apply {
            left = 0
            top = 0
            right = 1080
            bottom = 2376
        }
        val decision = WindowScopeResolver.resolve(
            android.content.res.Configuration().apply {
                screenWidthDp = 360
                screenHeightDp = 792
                smallestScreenWidthDp = 360
                densityDpi = 480
            },
            ColorOsTask(),
            bounds,
        )

        // Bounds that prove neither a smaller window nor a display match must not
        // suppress the ordered detector chain.
        assertEquals(WindowScopeKind.WINDOW, decision.kind)
        assertEquals(WindowScopeEvidence.COLOROS_TASK_UTILS, decision.evidence)
        assertEquals(WindowMode.FREEFORM, decision.mode)
    }

    @Test
    fun actualBoundsThatProveANarrowerWindowWinOverVendorTaskEvidence() {
        try {
            // Configuration-based bounds are unavailable in the JVM harness, so a
            // detector stands in for the platform evidence that would classify a
            // narrower surface as a window.
            WindowScopeResolver.register(object : WindowScopeDetector {
                override fun detect(input: WindowScopeInput): WindowScopeDecision? =
                    input.actualWindowBounds?.let {
                        WindowScopeDecision(
                            WindowScopeKind.WINDOW,
                            WindowScopeEvidence.ACTUAL_WINDOW_BOUNDS,
                        )
                    }
            })
            val bounds = Rect().apply {
                left = 0
                top = 0
                right = 640
                bottom = 1200
            }

            val decision = WindowScopeResolver.resolve(null, ColorOsTask(), bounds)

            assertEquals(WindowScopeKind.WINDOW, decision.kind)
            assertEquals(WindowScopeEvidence.ACTUAL_WINDOW_BOUNDS, decision.evidence)
        } finally {
            WindowScopeResolver.resetForTest()
        }
    }

    @Test
    fun actualWindowBoundsArePassedToScopeDetector() {
        try {
            WindowScopeResolver.register(object : WindowScopeDetector {
                override fun detect(input: WindowScopeInput): WindowScopeDecision {
                    val bounds = input.actualWindowBounds
                    assertEquals(104, bounds?.left)
                    assertEquals(274, bounds?.top)
                    assertEquals(1184, bounds?.right)
                    assertEquals(2194, bounds?.bottom)
                    return WindowScopeDecision(
                        WindowScopeKind.WINDOW,
                        WindowScopeEvidence.ACTUAL_WINDOW_BOUNDS,
                    )
                }
            })

            val actualBounds = Rect().apply {
                left = 104
                top = 274
                right = 1184
                bottom = 2194
            }
            val decision = WindowScopeResolver.resolve(
                android.content.res.Configuration(),
                null,
                actualBounds,
            )

            assertEquals(WindowScopeKind.WINDOW, decision.kind)
            assertEquals(WindowScopeEvidence.ACTUAL_WINDOW_BOUNDS, decision.evidence)
        } finally {
            WindowScopeResolver.resetForTest()
        }
    }

    @Test
    fun sourceSnapshotPreservesUnknownScopeInsteadOfAssumingDisplay() {
        val snapshot = ViewportSourceSnapshot.fromConfiguration(
            "test",
            android.content.res.Configuration(),
            null,
        )

        assertEquals(ViewportSourceSnapshot.SCOPE_UNKNOWN, snapshot?.scope)
    }

    @Test
    fun missingConfigurationAndTaskRemainUnknown() {
        val decision = WindowScopeResolver.resolve(null)

        assertEquals(WindowScopeKind.UNKNOWN, decision.kind)
        assertEquals(null, decision.evidence)
    }

    private class ColorOsTask {
        @Suppress("unused")
        fun getWindowingMode(): Int = 5
    }
}
