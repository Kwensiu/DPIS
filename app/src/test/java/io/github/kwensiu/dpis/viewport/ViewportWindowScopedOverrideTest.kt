package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportWindowScopedOverrideTest {
    @Test
    fun fullDisplayWindowKeepsTheRelativeWidthWhenDensityIsStillPhysical() {
        val config = Configuration()
        config.screenWidthDp = 540
        config.screenHeightDp = 1188
        config.smallestScreenWidthDp = 540
        config.densityDpi = 456

        val result = ViewportOverride.deriveWindowScoped(config, 540, null, 1080, 2376)

        assertEquals(540, result!!.widthDp)
        assertEquals(1188, result.heightDp)
        assertEquals(320, result.densityDpi)
    }

    @Test
    fun sourceWidthWindowStillScalesTowardTheTarget() {
        val config = Configuration()
        config.screenWidthDp = 379
        config.screenHeightDp = 834
        config.smallestScreenWidthDp = 379
        config.densityDpi = 456

        val result = ViewportOverride.deriveWindowScoped(config, 540, null, 1080, 2376)

        assertEquals(540, result!!.widthDp)
        assertEquals(1188, result.heightDp)
        assertEquals(320, result.densityDpi)
    }

    /**
     * A window callback can carry the content area while the configuration still
     * holds the published display rectangle.
     *
     * QQ reported `428x942@404` with `1080x2208` callback pixels. Recomputing the
     * height from those pixels produced 874dp, the configuration height changed
     * between two reads, and `GlobalDisplayMetricsManager` killed the process.
     */
    @Test
    fun configurationThatMatchesTheStableResultKeepsItsHeight() {
        val config = Configuration()
        config.screenWidthDp = 428
        config.screenHeightDp = 942
        config.smallestScreenWidthDp = 428
        config.densityDpi = 404
        val stable = VirtualDisplayOverride.Result(428, 942, 428, 404, 1081, 2379)

        val result = ViewportOverride.deriveWindowScoped(config, 428, stable, 1080, 2208)

        org.junit.Assert.assertTrue(
            "content-area pixels must still count as the published rectangle",
            ViewportOverride.configurationCarriesStableResult(config, 428, stable, 2208),
        )

        assertEquals(428, result!!.widthDp)
        assertEquals(942, result.heightDp)
        assertEquals(404, result.densityDpi)
    }

    @Test
    fun shorterWindowKeepsTheDensityItAlreadyHas() {
        val config = Configuration()
        config.screenWidthDp = 540
        config.screenHeightDp = 1188
        config.smallestScreenWidthDp = 540
        config.densityDpi = 320

        val result = ViewportOverride.deriveWindowScoped(config, 540, null, 1080, 1600)

        assertEquals(540, result!!.widthDp)
        assertEquals(800, result.heightDp)
        assertEquals(320, result.densityDpi)
    }
}
