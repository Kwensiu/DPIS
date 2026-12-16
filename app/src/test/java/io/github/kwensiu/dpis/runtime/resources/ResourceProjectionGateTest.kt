package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.model.ConfigurationDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsPixelPolicy
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionScope
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionTarget
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplResultSelector
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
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
