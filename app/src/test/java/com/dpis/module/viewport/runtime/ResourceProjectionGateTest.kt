package com.dpis.module.viewport.runtime

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.model.ConfigurationDensityPolicy
import com.dpis.module.viewport.model.MetricsDensityPolicy
import com.dpis.module.viewport.model.MetricsPixelPolicy
import com.dpis.module.viewport.model.ResourceProjectionScope
import com.dpis.module.viewport.model.ResourceProjectionTarget
import com.dpis.module.viewport.platform.resources.impl.ResourcesImplHookInstaller
import com.dpis.module.viewport.platform.resources.impl.ResourcesImplResultSelector
import com.dpis.module.viewport.state.ResourceProjectionRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ResourceProjectionGateTest {
    private val rejectedMarkerPackage = "com.example.viewport.gate-rejection"

    @Before
    fun clearRejectedMarkerRoute() {
        ProcessRuntimeSnapshotRegistry.clearForHotReload(rejectedMarkerPackage)
    }

    @After
    fun removeRejectedMarkerRoute() {
        ProcessRuntimeSnapshotRegistry.clearForHotReload(rejectedMarkerPackage)
    }

    @Test
    fun rejectedGateNeverAllowsViewportWrite() {
        assertFalse(ResourceProjectionRouteResolver.allowsViewportWrite("REJECT", false))
        assertFalse(ResourceProjectionRouteResolver.allowsViewportWrite("REJECT", true))
        assertTrue(ResourceProjectionRouteResolver.allowsViewportWrite("ALLOW", false))
        assertFalse(ResourceProjectionRouteResolver.allowsViewportWrite("ALLOW", true))
    }

    /**
     * A rejected marker with no result must not restore a cached viewport decision.
     */
    @Test
    fun rejectedSystemMarkerNullResultSkipsCachedMetricsDecision() {
        val runtime = requireNotNull(
            ProcessRuntimeSnapshotRegistry.installLegacy(
                rejectedMarkerPackage,
                ViewportTargetSpec.relativeScale(120000),
                ViewportApplyMode.COMPAT,
                null,
                FontApplyMode.OFF,
                viewportEnabled = true,
                systemHooksEnabled = false,
            ),
        )
        val baselineConfig = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
            fontScale = 1.25f
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
            density = 3.0f
            scaledDensity = 3.75f
        }
        val resourceScope = FakeResourcesImpl(metrics)
        requireNotNull(
            ResourceProjectionRegistry.bind(
                resourceScope,
                rejectedMarkerPackage,
                runtime.generation,
                baselineConfig,
                metrics,
            ),
        )
        val cachedDecision = requireNotNull(
            ResourceProjectionRegistry.decisionFor(
                resourceScope,
                rejectedMarkerPackage,
                runtime.generation,
                ResourceProjectionScope.DISPLAY,
                ResourceProjectionTarget(432, 950, 432, 400, 1080, 2376),
                ConfigurationDensityPolicy.SOURCE,
                MetricsDensityPolicy.TARGET,
                MetricsPixelPolicy.DISPLAY,
            ),
        )
        ResourceProjectionRegistry.rememberDecision(
            resourceScope,
            rejectedMarkerPackage,
            cachedDecision,
        )

        val config = Configuration(baselineConfig).apply {
            screenHeightDp = 640
        }
        metrics.heightPixels = 1920
        val resolution = ViewportTargetResolution.none(
            ViewportTargetResolution.REASON_SYSTEM_MARKER,
        )
        val callback = ResourceProjectionCallback(
            config,
            metrics,
            resourceScope,
            FontScaleOverride.resolveForResources(
                null,
                rejectedMarkerPackage,
                config.fontScale,
            ),
            fontScaleApplied = false,
        )
        val environment = ResourceProjectionEnvironment(
            rejectedMarkerPackage,
            null,
            null,
            null,
            null,
            null,
            resolution,
            null,
        )
        val route = ResourceProjectionRoute(
            source = null,
            resolution = resolution,
            routeGeneration = runtime.generation,
            targetViewportWidth = null,
            window = ResourceProjectionWindow(
                scoped = false,
                ownPixelsMatchDisplay = false,
                observedInsetContent = false,
                physicalBounds = null,
                sourceWidthPixels = 1080,
                sourceHeightPixels = 1920,
            ),
            acceptedScope = ResourceProjectionScope.DISPLAY,
            selection = ResourcesImplResultSelector.Selection(
                null,
                ResourcesImplResultSelector.Source.DERIVED,
            ),
            stableTarget = null,
            trustedDisplayVirtualTarget = null,
            consumingSystemRecord = false,
            rectangleGate = ResourceProjectionRectangleGate(
                decision = "REJECT",
                allowsWrite = false,
                systemMarkerSelection = true,
                originalDisplayMatches = false,
                preservesWindowOrInsetProjection = false,
            ),
        )

        val viewportGateRejected = ResourceProjectionEffects.apply(callback, environment, route)

        assertTrue(viewportGateRejected)
        assertFalse(
            ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
                resourceScope = resourceScope,
                packageName = rejectedMarkerPackage,
                config = config,
                store = null,
                policy = null,
                viewportHandlingEnabled = true,
                viewportGateRejected = viewportGateRejected,
            ),
        )
        assertEquals(480, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
    }

    private class FakeResourcesImpl(@JvmField val mMetrics: DisplayMetrics)
}
