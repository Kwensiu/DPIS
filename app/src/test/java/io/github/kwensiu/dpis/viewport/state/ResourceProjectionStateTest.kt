package io.github.kwensiu.dpis.viewport.state

import android.content.res.Configuration
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ResourceProjectionStateTest {
    @After
    fun tearDown() {
        ResourceProjectionState.configurationProjectionByScope.clear()
    }

    @Test
    fun projectedConfigurationRequiresIdentityAndExactCurrentRouteAndOutput() {
        val identity = Any()
        val packageName = "com.example.projection-state"
        val target = ViewportTargetSpec.absoluteDp(432)
        val source = ResourceProjectionState.ConfigurationSource(360, 640, 360, 480)
        val output = ResourceProjectionState.ConfigurationResult(432, 768, 432, 400)
        ResourceProjectionState.configurationProjectionByScope[
            ResourceProjectionState.ProjectionKey(packageName, ViewportSourceSnapshot.SCOPE_DISPLAY, identity)
        ] = ResourceProjectionState.ConfigurationProjection(
            target, 9L, ViewportSourceSnapshot.SCOPE_DISPLAY, source, output, pixelDensityDpi = 400,
        )
        val config = Configuration().apply {
            screenWidthDp = output.widthDp
            screenHeightDp = output.heightDp
            smallestScreenWidthDp = output.smallestWidthDp
            densityDpi = output.densityDpi
        }

        val match = ResourceProjectionState.projectedConfiguration(
            identity, packageName, 9L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
        )
        assertNotNull(match)
        assertEquals(400, match?.pixelDensityDpi)
        assertEquals(null, ResourceProjectionState.projectedConfiguration(
            Any(), packageName, 9L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
        ))
        assertEquals(null, ResourceProjectionState.projectedConfiguration(
            null, packageName, 9L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
        ))
        assertEquals(null, ResourceProjectionState.projectedConfiguration(
            identity, packageName, 8L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
        ))
        assertEquals(null, ResourceProjectionState.projectedConfiguration(
            identity, packageName, 9L, ViewportTargetSpec.absoluteDp(540), ViewportSourceSnapshot.SCOPE_DISPLAY, config,
        ))
        assertEquals(null, ResourceProjectionState.projectedConfiguration(
            identity, packageName, 9L, target, ViewportSourceSnapshot.SCOPE_WINDOW, config,
        ))
        config.densityDpi++
        assertEquals(null, ResourceProjectionState.projectedConfiguration(
            identity, packageName, 9L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
        ))
    }
}
