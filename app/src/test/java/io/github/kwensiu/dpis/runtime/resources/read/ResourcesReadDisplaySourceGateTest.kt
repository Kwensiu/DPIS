package io.github.kwensiu.dpis.runtime.resources.read

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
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
            writeScaledDensity(2.725f)
            widthPixels = 1080
            heightPixels = 2208
        }

        ResourcesReadHooker.applyConfigurationOverride(
            config, packageName, store, "ResourcesRead(getConfiguration)",
        )
        ResourcesReadFallback.apply(
            resourceScope = Any(),
            metrics = metrics,
            config = config,
            packageName = packageName,
            windowScoped = false,
            store = store,
            viewportHandlingEnabled = true,
            metricsTargetFontOverrideEnabled = false,
            viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertEquals(436, config.densityDpi)
        assertEquals(508, config.smallestScreenWidthDp)
        assertEquals(436, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)
    }
}
