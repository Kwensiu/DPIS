package io.github.kwensiu.dpis.viewport.state

import android.content.res.Configuration
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceProjectionStateTest {
    @After
    fun tearDown() {
        ResourceProjectionState.configurationProjectionByScope.clear()
    }

    @Test
    fun projectedConfigurationRequiresCurrentGenerationTargetAndScope() {
        val identity = Any()
        val packageName = "com.example.projection-state"
        val target = ViewportTargetSpec.absoluteDp(432)
        val otherTarget = ViewportTargetSpec.absoluteDp(540)
        val source = ResourceProjectionState.ConfigurationSource(360, 640, 360, 480)
        val output = ResourceProjectionState.ConfigurationResult(432, 768, 432, 400)
        ResourceProjectionState.configurationProjectionByScope[
            ResourceProjectionState.ProjectionKey(packageName, ViewportSourceSnapshot.SCOPE_DISPLAY, identity)
        ] = ResourceProjectionState.ConfigurationProjection(
            target, 9L, ViewportSourceSnapshot.SCOPE_DISPLAY, source, output,
            pixelDensityDpi = 400,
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
        assertTrue(
            ResourceProjectionState.hasProjectedConfiguration(
                identity, packageName, 9L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
            )
        )
        assertFalse(
            ResourceProjectionState.hasProjectedConfiguration(
                identity, packageName, 8L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
            )
        )
        assertFalse(
            ResourceProjectionState.hasProjectedConfiguration(
                identity, packageName, 9L, otherTarget, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
            )
        )
        assertFalse(
            ResourceProjectionState.hasProjectedConfiguration(
                identity, packageName, 9L, target, ViewportSourceSnapshot.SCOPE_WINDOW, config,
            )
        )
    }

    @Test
    fun routeFallbackRejectsOldGenerationAndDifferentScope() {
        val packageName = "com.example.route-fallback"
        val target = ViewportTargetSpec.absoluteDp(432)
        val source = ResourceProjectionState.ConfigurationSource(360, 640, 360, 480)
        val output = ResourceProjectionState.ConfigurationResult(432, 768, 432, 400)
        ResourceProjectionState.configurationProjectionByScope[
            ResourceProjectionState.ProjectionKey(packageName, ViewportSourceSnapshot.SCOPE_DISPLAY, Any())
        ] = ResourceProjectionState.ConfigurationProjection(
            target, 3L, ViewportSourceSnapshot.SCOPE_DISPLAY, source, output,
            pixelDensityDpi = 400,
        )
        val config = Configuration().apply {
            screenWidthDp = output.widthDp
            screenHeightDp = output.heightDp
            smallestScreenWidthDp = output.smallestWidthDp
            densityDpi = output.densityDpi
        }

        assertNotNull(
            ResourceProjectionState.projectedConfigurationForRoute(
                packageName, 3L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
            )
        )
        assertEquals(
            null,
            ResourceProjectionState.projectedConfigurationForRoute(
                packageName, 2L, target, ViewportSourceSnapshot.SCOPE_DISPLAY, config,
            ),
        )
        assertEquals(
            null,
            ResourceProjectionState.projectedConfigurationForRoute(
                packageName, 3L, target, ViewportSourceSnapshot.SCOPE_WINDOW, config,
            ),
        )
    }
}
