package io.github.kwensiu.dpis.runtime.systemserver

import android.content.res.Configuration
import io.github.kwensiu.dpis.config.PerAppDisplayConfig
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchViewportMarkerToleranceTest {
    @After
    fun clearMarkers() {
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    /** Integer dp/density reconstruction may differ by the bounded width tolerance, but one more pixel must invalidate reuse. */
    @Test
    fun widthDifferenceAtToleranceReusesMarkerAndNextPixelRecalculates() {
        assertWidthBoundary(acceptedDelta = WIDTH_TOLERANCE, expectedReuse = true)
        assertWidthBoundary(acceptedDelta = WIDTH_TOLERANCE + 1, expectedReuse = false)
    }

    /** Integer dp/density reconstruction may differ by the bounded height tolerance, but one more pixel must invalidate reuse. */
    @Test
    fun heightDifferenceAtToleranceReusesMarkerAndNextPixelRecalculates() {
        assertHeightBoundary(acceptedDelta = HEIGHT_TOLERANCE, expectedReuse = true)
        assertHeightBoundary(acceptedDelta = HEIGHT_TOLERANCE + 1, expectedReuse = false)
    }

    /** A valid 658x1448dp@262dpi result reconstructs 1077x2371px, so it must still match its 1080x2376px display. */
    @Test
    fun integerRoundedSystemResultStillMatchesOriginalDisplayPixels() {
        val packageName = "com.example.marker.quantized-display"
        val (config, result) = publishResult(
            packageName,
            scaleMilliPercent = 160_000,
            widthDp = 658,
            heightDp = 1448,
            densityDpi = 262,
        )

        val environment = resolve(packageName, config, result, 1080, 2376)

        assertNotNull(environment)
        assertEquals(658, environment!!.widthDp)
        assertEquals(1448, environment.heightDp)
        assertEquals(658, environment.smallestWidthDp)
        assertEquals(262, environment.densityDpi)
    }

    private fun assertWidthBoundary(acceptedDelta: Int, expectedReuse: Boolean) {
        val packageName = "com.example.marker.width.$acceptedDelta"
        val (config, result) = publishResult(packageName)
        val environment = resolve(packageName, config, result, WIDTH_PX + acceptedDelta, HEIGHT_PX)

        assertNotNull(environment)
        assertEquals(expectedReuse, environment!!.widthDp == RESULT_WIDTH_DP)
        if (expectedReuse) {
            assertEquals(RESULT_HEIGHT_DP, environment.heightDp)
            assertEquals(RESULT_DENSITY_DPI, environment.densityDpi)
        } else {
            assertTrue("N+1 width pixels must trigger fresh relative scaling", environment.widthDp != RESULT_WIDTH_DP)
        }
    }

    private fun assertHeightBoundary(acceptedDelta: Int, expectedReuse: Boolean) {
        val packageName = "com.example.marker.height.$acceptedDelta"
        val (config, result) = publishResult(packageName)
        val environment = resolve(packageName, config, result, WIDTH_PX, HEIGHT_PX + acceptedDelta)

        assertNotNull(environment)
        assertEquals(expectedReuse, environment!!.heightDp == RESULT_HEIGHT_DP)
        if (expectedReuse) {
            assertEquals(RESULT_WIDTH_DP, environment.widthDp)
            assertEquals(RESULT_DENSITY_DPI, environment.densityDpi)
        } else {
            assertTrue("N+1 height pixels must trigger fresh relative scaling", environment.heightDp != RESULT_HEIGHT_DP)
        }
    }

    private fun publishResult(
        packageName: String,
        scaleMilliPercent: Int = 150_000,
        widthDp: Int = RESULT_WIDTH_DP,
        heightDp: Int = RESULT_HEIGHT_DP,
        densityDpi: Int = RESULT_DENSITY_DPI,
    ): Pair<PerAppDisplayConfig, Configuration> {
        ViewportRuntimeMarkerBridge.clearForTest()
        val target = ViewportTargetSpec.relativeScale(scaleMilliPercent)
        val config = PerAppDisplayConfig(
            packageName,
            target,
            ViewportApplyMode.SYSTEM,
            0,
            FontApplyMode.OFF,
            true,
            HookDomainOverride.automatic(),
        )
        val result = Configuration().apply {
            screenWidthDp = widthDp
            screenHeightDp = heightDp
            smallestScreenWidthDp = widthDp
            this.densityDpi = densityDpi
            fontScale = 1f
        }
        val now = RuntimeClock.crossProcessMarkerMillis()
        assertTrue(
            "test marker must publish",
            ViewportRuntimeMarkerBridge.publishSystemServerRecord(
                packageName,
                target,
                result.asMarkerConfiguration(),
                result.asMarkerConfiguration(),
                ViewportSourceSnapshot.SCOPE_DISPLAY,
                now,
                USER_ID,
            ),
        )
        return config to result
    }

    private fun resolve(
        packageName: String,
        config: PerAppDisplayConfig,
        result: Configuration,
        widthPx: Int,
        heightPx: Int,
    ) = HookInstaller.resolveLaunchViewportEnvironment(
        packageName,
        result,
        widthPx,
        heightPx,
        config,
        USER_ID,
    )

    private fun Configuration.asMarkerConfiguration(): ViewportRuntimeMarkerBridge.ConfigurationLike =
        object : ViewportRuntimeMarkerBridge.ConfigurationLike {
            override fun widthDp(): Int = this@asMarkerConfiguration.screenWidthDp
            override fun heightDp(): Int = this@asMarkerConfiguration.screenHeightDp
            override fun smallestWidthDp(): Int = this@asMarkerConfiguration.smallestScreenWidthDp
            override fun densityDpi(): Int = this@asMarkerConfiguration.densityDpi
        }

    private companion object {
        const val USER_ID = 23
        const val WIDTH_PX = 1050
        const val HEIGHT_PX = 2310
        const val RESULT_WIDTH_DP = 600
        const val RESULT_HEIGHT_DP = 1320
        const val RESULT_DENSITY_DPI = 280
        const val WIDTH_TOLERANCE = 4
        const val HEIGHT_TOLERANCE = 6
    }
}
