package com.dpis.module.viewport.platform.resources.read

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.state.SettledResourceState
import com.dpis.module.viewport.state.VirtualDisplayState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ResourcesReadDisplaySourceGateTest {
    private val packageName = "com.example.resources-read-display-gate"

    @Before
    fun setUp() {
        SettledResourceState.clearForTest()
        VirtualDisplayState.resetForHotReload()
    }

    @After
    fun tearDown() {
        SettledResourceState.clearForTest()
        VirtualDisplayState.resetForHotReload()
    }

    @Test
    fun displayMissLeavesConfigurationAndMetricsUntouched() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(119000))
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        }
        val config = Configuration().apply {
            densityDpi = 436
            screenWidthDp = 508
            screenHeightDp = 1040
            smallestScreenWidthDp = 508
            fontScale = 1f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 436
            density = 2.725f
            scaledDensity = 2.725f
            widthPixels = 1080
            heightPixels = 2208
        }

        ResourcesReadHooker.applyConfigurationOverride(
            config, packageName, store, "ResourcesRead(getConfiguration)",
        )
        ResourcesReadFallback.apply(
            Any(), metrics, config, packageName, false, store, true, false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertEquals(436, config.densityDpi)
        assertEquals(508, config.smallestScreenWidthDp)
        assertEquals(436, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)
    }
}
