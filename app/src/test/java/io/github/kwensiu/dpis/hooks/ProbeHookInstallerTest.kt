package io.github.kwensiu.dpis.hooks

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.runtime.window.ViewRootProbeHookInstaller
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.runtime.resources.ResourcesProbeHookInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class ProbeHookInstallerTest {
    @Test
    fun buildsResourcesDisplayMetricsLog() {
        val metrics = DisplayMetrics()
        metrics.widthPixels = 900
        metrics.heightPixels = 1840
        metrics.densityDpi = 576
        metrics.density = 3.6f
        metrics.writeScaledDensity(3.6f)

        assertEquals(
            "Resources probe(getDisplayMetrics): widthPx=900, heightPx=1840, densityDpi=576, density=3.6, scaledDensity=3.6",
            ResourcesProbeHookInstaller.buildDisplayMetricsLog(metrics),
        )
    }

    @Test
    fun buildsResourcesConfigurationLog() {
        val configuration = Configuration()
        configuration.screenWidthDp = 300
        configuration.screenHeightDp = 613
        configuration.smallestScreenWidthDp = 300
        configuration.densityDpi = 576

        assertEquals(
            "Resources probe(getConfiguration): widthDp=300, heightDp=613, smallestWidthDp=300, densityDpi=576",
            ResourcesProbeHookInstaller.buildConfigurationLog(configuration),
        )
    }

    @Test
    fun buildsViewRootProbeLog() {
        val root = FakeViewRoot(900, 1840)

        assertEquals(
            "ViewRoot probe(performTraversals): width=900, height=1840",
            ViewRootProbeHookInstaller.buildPerformTraversalsLog(root),
        )
    }

    @Test
    fun appliesImmediateConfigurationOverride() {
        val configuration = Configuration()
        configuration.screenWidthDp = 360
        configuration.screenHeightDp = 736
        configuration.smallestScreenWidthDp = 360
        configuration.densityDpi = 480

        val overridden =
            ResourcesProbeHookInstaller.createOverriddenConfiguration(configuration, 200)!!

        assertNotSame(configuration, overridden)
        assertEquals(200, overridden.screenWidthDp)
        assertEquals(409, overridden.screenHeightDp)
        assertEquals(200, overridden.smallestScreenWidthDp)
        assertEquals(864, overridden.densityDpi)
    }

    @Test
    fun appliesImmediateDisplayMetricsOverride() {
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.45f)

        val overridden =
            ResourcesProbeHookInstaller.createOverriddenDisplayMetrics(metrics, 200, 1.15f)!!

        assertNotSame(metrics, overridden)
        assertEquals(1080, overridden.widthPixels)
        assertEquals(2208, overridden.heightPixels)
        assertEquals(864, overridden.densityDpi)
        assertEquals(DensityOverride.densityFromDpi(864), overridden.density, 0.0001f)
        assertEquals(
            DensityOverride.scaledDensityFrom(864, 1.15f),
            overridden.readScaledDensity(),
            0.0001f
        )
    }

    private class FakeViewRoot(width: Int, height: Int) {
        @Suppress("unused")
        private val mWidth = width

        @Suppress("unused")
        private val mHeight = height
    }
}
