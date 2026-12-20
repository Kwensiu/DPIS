package io.github.kwensiu.dpis.viewport.policy

import android.content.res.Configuration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A transient configuration is rejected by the Resources routes, so a false
 * positive silently disables per-app projection on a real device. These cases
 * pin the rule that a rejection needs an implausible density *and* an
 * implausible dp rectangle to agree.
 */
class ConfigurationTransientPolicyTest {
    @Test
    fun intermediateTinySurfaceWithImplausibleDensityIsTransient() {
        val config = configuration(widthDp = 18, heightDp = 31, densityDpi = 9603)

        assertTrue(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun intermediateHugeSurfaceWithImplausibleDensityIsTransient() {
        val config = configuration(widthDp = 2400, heightDp = 5000, densityDpi = 9603)

        assertTrue(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun implausibleDensityAloneDoesNotRejectAPlausibleSurface() {
        val config = configuration(widthDp = 744, heightDp = 1640, densityDpi = 4200)

        assertFalse(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun oversizedDensityOnANormalPhoneSurfaceIsNotTransient() {
        // 1080x2376 at the densest platform bucket is a real xxhdpi phone.
        val config = configuration(
            widthDp = 360,
            heightDp = 792,
            densityDpi = ConfigurationTransientPolicy.MAX_PLAUSIBLE_DENSITY_DPI,
        )

        assertFalse(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun compactWatchSurfaceWithNormalDensityIsNotTransient() {
        val config = configuration(widthDp = 192, heightDp = 192, densityDpi = 320)

        assertFalse(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun landscapePhoneSurfaceWithNormalDensityIsNotTransient() {
        val config = configuration(widthDp = 792, heightDp = 360, densityDpi = 480)

        assertFalse(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun smallWindowSurfaceWithNormalDensityIsNotTransient() {
        // 248x440dp at 697 dpi is a real portrait phone, not an intermediate frame.
        val config = configuration(widthDp = 248, heightDp = 440, densityDpi = 697)

        assertFalse(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun largeTabletSurfaceWithNormalDensityIsNotTransient() {
        val config = configuration(widthDp = 1280, heightDp = 832, densityDpi = 240)

        assertFalse(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun configurationWithoutDimensionsIsNotTransient() {
        // Font-only callbacks legitimately carry a density without a surface size.
        val config = configuration(widthDp = 0, heightDp = 0, densityDpi = 480)

        assertFalse(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun implausibleDensityWithoutDimensionsIsNotTransient() {
        val config = configuration(widthDp = 0, heightDp = 0, densityDpi = 9603)

        assertFalse(ConfigurationTransientPolicy.isTransient(config))
    }

    @Test
    fun nullConfigurationIsNotTransient() {
        assertFalse(ConfigurationTransientPolicy.isTransient(null))
    }

    private fun configuration(
        widthDp: Int,
        heightDp: Int,
        densityDpi: Int,
    ): Configuration = Configuration().apply {
        screenWidthDp = widthDp
        screenHeightDp = heightDp
        smallestScreenWidthDp = minOf(widthDp, heightDp)
        this.densityDpi = densityDpi
        fontScale = 1.0f
    }
}
