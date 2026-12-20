package io.github.kwensiu.dpis.runtime.systemserver

import android.content.res.Configuration
import android.graphics.Rect
import io.github.kwensiu.dpis.config.PerAppDisplayConfig
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.policy.ConfigurationTransientPolicy
import io.github.kwensiu.dpis.viewport.window.GenericWindowScopeDetector
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind
import io.github.kwensiu.dpis.viewport.window.WindowScopeResolver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportResolverNumericOracleTest {
    @After
    fun clearRuntimeMarkers() {
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    /** The launch resolver must match fixed physical-pixel arithmetic at both supported scale limits and a midpoint. */
    @Test
    fun relativeScaleLimitsAndMidpointMatchIndependentDisplayMath() {
        assertRelativeResult(30_000, 120, 264, 120, 1400)
        assertRelativeResult(150_000, 600, 1320, 600, 280)
        assertRelativeResult(300_000, 1200, 2640, 1200, 140)
    }

    /** Absolute dp is a logical-width target and must preserve the source pixel rectangle. */
    @Test
    fun absoluteWidthMatchesIndependentDisplayMath() {
        ViewportRuntimeMarkerBridge.clearForTest()
        val environment = resolve("absolute", ViewportTargetSpec.absoluteDp(600))

        assertNotNull(environment)
        assertEquals(600, environment!!.widthDp)
        assertEquals(1320, environment.heightDp)
        assertEquals(600, environment.smallestWidthDp)
        assertEquals(280, environment.densityDpi)
        assertEquals(1050, environment.widthPx)
        assertEquals(2310, environment.heightPx)
    }

    /** Re-resolving unchanged physical input after the first mutation must preserve the oracle result and perform no further writes. */
    @Test
    fun repeatedLaunchResolutionConvergesToFixedResultWithoutFurtherWrites() {
        ViewportRuntimeMarkerBridge.clearForTest()
        val packageName = "com.example.numeric.oracle.steady"
        val target = ViewportTargetSpec.relativeScale(150_000)
        val config = PerAppDisplayConfig(
            packageName,
            target,
            ViewportApplyMode.SYSTEM,
            0,
            FontApplyMode.OFF,
            true,
            HookDomainOverride.automatic(),
        )
        val configuration = Configuration().apply {
            screenWidthDp = 400
            screenHeightDp = 880
            smallestScreenWidthDp = 400
            densityDpi = BASELINE_DENSITY_DPI
        }
        val first = HookInstaller.resolveLaunchViewportEnvironment(
            packageName, configuration, WIDTH_PX, HEIGHT_PX, config, 0,
        )
        assertNotNull(first)
        assertEquals(600, first!!.widthDp)
        assertEquals(1320, first.heightDp)
        assertEquals(600, first.smallestWidthDp)
        assertEquals(280, first.densityDpi)
        assertTrue(EnvironmentWrite.apply("launch-activity-item", configuration, null, null, first, config, 0))

        repeat(STEADY_REPEATS) { iteration ->
            val resolved = HookInstaller.resolveLaunchViewportEnvironment(
                packageName, configuration, WIDTH_PX, HEIGHT_PX, config, 0,
            )
            assertNotNull("iteration=$iteration", resolved)
            assertEquals("iteration=$iteration width", 600, resolved!!.widthDp)
            assertEquals("iteration=$iteration height", 1320, resolved.heightDp)
            assertEquals("iteration=$iteration smallest", 600, resolved.smallestWidthDp)
            assertEquals("iteration=$iteration density", 280, resolved.densityDpi)
            assertFalse(
                "iteration=$iteration must not write a converged configuration",
                EnvironmentWrite.apply("launch-activity-item", configuration, null, null, resolved, config, 0),
            )
        }
    }

    /** Density above the platform bucket remains usable when its pixel-derived dp surface is plausible. */
    @Test
    fun highDensityWithConsistentPixelsUsesRebasedGeometry() {
        ViewportRuntimeMarkerBridge.clearForTest()
        val source = Configuration().apply {
            screenWidthDp = 140
            screenHeightDp = 308
            smallestScreenWidthDp = 140
            densityDpi = 1200
        }
        assertFalse(ConfigurationTransientPolicy.isTransient(source))
        val environment = HookInstaller.resolveLaunchViewportEnvironment(
            "com.example.numeric.oracle.high-density",
            source,
            WIDTH_PX,
            HEIGHT_PX,
            PerAppDisplayConfig(
                "com.example.numeric.oracle.high-density",
                ViewportTargetSpec.relativeScale(150_000),
                ViewportApplyMode.SYSTEM,
                0,
                FontApplyMode.OFF,
                true,
                HookDomainOverride.automatic(),
            ),
            0,
        )

        assertNotNull(environment)
        assertEquals(210, environment!!.widthDp)
        assertEquals(462, environment.heightDp)
        assertEquals(210, environment.smallestWidthDp)
        assertEquals(800, environment.densityDpi)
        assertEquals(WIDTH_PX, environment.widthPx)
        assertEquals(HEIGHT_PX, environment.heightPx)
    }

    /** Tiny-window geometry qualifies as window, but missing JVM hidden-window evidence must not become a display baseline. */
    @Test
    fun tinyWindowWithLargeScaleDoesNotPublishDisplayBaseline() {
        ViewportRuntimeMarkerBridge.clearForTest()
        WindowScopeResolver.resetForTest()
        val packageName = "com.example.numeric.oracle.tiny-window"
        val config = PerAppDisplayConfig(
            packageName,
            ViewportTargetSpec.relativeScale(200_000),
            ViewportApplyMode.SYSTEM,
            0,
            FontApplyMode.OFF,
            true,
            HookDomainOverride.automatic(),
        )
        val source = Configuration().apply {
            screenWidthDp = 400
            screenHeightDp = 880
            smallestScreenWidthDp = 400
            densityDpi = BASELINE_DENSITY_DPI
        }
        val bounds = Rect().apply { right = 200; bottom = 400 }
        assertTrue(GenericWindowScopeDetector.isWindowBounds(200, 400, WIDTH_PX, HEIGHT_PX))
        assertEquals(WindowScopeKind.UNKNOWN, WindowScopeResolver.resolve(source, null, bounds).kind)

        val localEnvironment = HookInstaller.resolveLaunchViewportEnvironment(
            packageName,
            source,
            WIDTH_PX,
            HEIGHT_PX,
            config,
            0,
            bounds,
        )
        assertNotNull(localEnvironment)
        assertEquals(800, localEnvironment!!.widthDp)
        assertEquals(1760, localEnvironment.heightDp)
        assertEquals(800, localEnvironment.smallestWidthDp)
        assertEquals(210, localEnvironment.densityDpi)
        assertEquals(WIDTH_PX, localEnvironment.widthPx)
        assertEquals(HEIGHT_PX, localEnvironment.heightPx)
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            config.targetViewportSpec.fingerprint(),
            io.github.kwensiu.dpis.runtime.probe.RuntimeClock.crossProcessMarkerMillis(),
            0,
        )
        assertEquals("empty", marker.reason)
    }

    /** Out-of-contract target values normalize to OFF and invalid source geometry is rejected. */
    @Test
    fun invalidTargetsPixelsAndDensityAreRejected() {
        for (scale in listOf(-1, 0, 29_999, 300_001)) {
            ViewportRuntimeMarkerBridge.clearForTest()
            assertNull("scale=$scale must normalize to OFF", resolve("invalid-scale-$scale", ViewportTargetSpec.relativeScale(scale)))
        }
        assertNull(resolve("invalid-absolute-zero", ViewportTargetSpec.absoluteDp(0)))
        assertNull(resolve("invalid-absolute-negative", ViewportTargetSpec.absoluteDp(-1)))
        assertNull(resolve("invalid-width-pixels", ViewportTargetSpec.relativeScale(150_000), widthPx = 0))
        assertNull(resolve("invalid-height-pixels", ViewportTargetSpec.relativeScale(150_000), heightPx = -1))
        assertNull(resolve("invalid-source-density", ViewportTargetSpec.relativeScale(150_000), densityDpi = 0))
        assertNull(resolve("negative-source-density", ViewportTargetSpec.relativeScale(150_000), densityDpi = -1))
    }

    /** Physical pixels and density, not stale incoming dp fields, define the launch source rectangle. */
    @Test
    fun inconsistentIncomingDpFieldsAreRebasedFromPhysicalPixels() {
        ViewportRuntimeMarkerBridge.clearForTest()
        val environment = resolve(
            "inconsistent-source",
            ViewportTargetSpec.relativeScale(150_000),
            sourceWidthDp = 777,
            sourceHeightDp = 999,
            sourceSmallestWidthDp = 700,
        )

        assertNotNull(environment)
        assertEquals(600, environment!!.widthDp)
        assertEquals(1320, environment.heightDp)
        assertEquals(600, environment.smallestWidthDp)
        assertEquals(280, environment.densityDpi)
        assertEquals(1050, environment.widthPx)
        assertEquals(2310, environment.heightPx)
    }

    private fun assertRelativeResult(
        scaleMilliPercent: Int,
        expectedWidthDp: Int,
        expectedHeightDp: Int,
        expectedSmallestWidthDp: Int,
        expectedDensityDpi: Int,
    ) {
        ViewportRuntimeMarkerBridge.clearForTest()
        val environment = resolve("relative-$scaleMilliPercent", ViewportTargetSpec.relativeScale(scaleMilliPercent))

        assertNotNull("scale=$scaleMilliPercent must resolve", environment)
        assertEquals("scale=$scaleMilliPercent width", expectedWidthDp, environment!!.widthDp)
        assertEquals("scale=$scaleMilliPercent height", expectedHeightDp, environment.heightDp)
        assertEquals("scale=$scaleMilliPercent smallest", expectedSmallestWidthDp, environment.smallestWidthDp)
        assertEquals("scale=$scaleMilliPercent density", expectedDensityDpi, environment.densityDpi)
        assertEquals("scale=$scaleMilliPercent physical width", WIDTH_PX, environment.widthPx)
        assertEquals("scale=$scaleMilliPercent physical height", HEIGHT_PX, environment.heightPx)
    }

    private fun resolve(
        suffix: String,
        target: ViewportTargetSpec,
        widthPx: Int = WIDTH_PX,
        heightPx: Int = HEIGHT_PX,
        densityDpi: Int = BASELINE_DENSITY_DPI,
        sourceWidthDp: Int = 400,
        sourceHeightDp: Int = 880,
        sourceSmallestWidthDp: Int = 400,
    ) = HookInstaller.resolveLaunchViewportEnvironment(
        packageName = "com.example.numeric.oracle.$suffix",
        baseConfiguration = Configuration().apply {
            screenWidthDp = sourceWidthDp
            screenHeightDp = sourceHeightDp
            smallestScreenWidthDp = sourceSmallestWidthDp
            this.densityDpi = densityDpi
        },
        widthPx = widthPx,
        heightPx = heightPx,
        config = PerAppDisplayConfig(
            "com.example.numeric.oracle.$suffix",
            target,
            ViewportApplyMode.SYSTEM,
            0,
            FontApplyMode.OFF,
            true,
            HookDomainOverride.automatic(),
        ),
        userId = 0,
    )

    private companion object {
        const val WIDTH_PX = 1050
        const val HEIGHT_PX = 2310
        const val BASELINE_DENSITY_DPI = 420
        const val STEADY_REPEATS = 10
    }
}
