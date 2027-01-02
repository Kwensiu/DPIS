package io.github.kwensiu.dpis.runtime.resources.read

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.ResourcesReadHookPolicy
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.runtime.resources.FontMetricsRead
import io.github.kwensiu.dpis.runtime.resources.ResourceProjectionApplier
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.RelativeViewportOwnership
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind

internal class ResourcesReadCallbacks(
    private val packageName: String?,
    private val store: DpisConfigStore?,
    private val runtimePolicy: HookRuntimePolicy?,
    policy: ResourcesReadHookPolicy,
    private val frozenRoute: AppProcessDensityProjection.ViewportRouteContext?,
    private val isolation: DisplayMetricsReadIsolation? = if (policy.viewportHandlingEnabled &&
        policy.displayViewportHandlingEnabled && store != null && frozenRoute != null
    ) DisplayMetricsReadIsolation() else null,
) {
    private val viewportReadHandlingEnabled = policy.viewportHandlingEnabled
    private val configurationFontOverrideEnabled = policy.configurationFontOverrideEnabled
    private val metricsTargetFontOverrideEnabled = policy.metricsTargetFontOverrideEnabled
    private val displayViewportHandlingEnabled = policy.displayViewportHandlingEnabled
    private val internalUpdate = ThreadLocal<Boolean>()

    @Volatile
    private var nextMarkerCheckNs = 0L

    // A getter confirms geometry for this binding, not a package-wide display projection.
    @Volatile
    private var recoveredDisplay: RelativeViewportOwnership.OwnershipContext? = null

    fun configuration(chain: HookBackend.Chain): Any? {
        val result = chain.proceed()
        if (result !is Configuration) {
            return result
        }
        // Skip override work when this getConfiguration call is a
        // re-entrant read from our own getDisplayMetrics/getSystem
        // hooks. Those paths run their own explicit overrides and
        // want the raw system configuration as the event-gate
        // observation baseline, so re-applying here is redundant
        // (writes are idempotent) and avoids feeding DPIS output
        // back in as input on a hot path.
        if (true == internalUpdate.get()) {
            return result
        }
        val thisObject = chain.thisObject
        if (viewportReadHandlingEnabled && thisObject is Resources) {
            val decision = ResourcesReadHooker.projectionDecisionFor(thisObject, packageName)
            ResourcesReadDiagnostics.recordDecisionProbe("configuration", decision)
            if (decision != null) {
                ResourceProjectionApplier.applyConfiguration(decision, result)
                if (configurationFontOverrideEnabled && packageName != null) {
                    val fontScale = FontScaleOverride.resolveForResourcesWithOwnerReuse(
                        thisObject, store, packageName, result.fontScale,
                    )
                    FontScaleOverride.applyToConfiguration(result, fontScale)
                }
                return result
            }
        }
        val resolvedScope = when (ViewportConfigurationScope.resolveKind(result)) {
            WindowScopeKind.DISPLAY -> ViewportSourceSnapshot.SCOPE_DISPLAY
            WindowScopeKind.WINDOW -> ViewportSourceSnapshot.SCOPE_WINDOW
            WindowScopeKind.UNKNOWN -> ViewportSourceSnapshot.SCOPE_UNKNOWN
        }
        if (viewportReadHandlingEnabled &&
            resolvedScope == ViewportSourceSnapshot.SCOPE_UNKNOWN
        ) {
            ResourcesReadDiagnostics.recordConfigurationSkip(
                packageName,
                "unknown_configuration_scope",
                "source=ResourcesRead(getConfiguration), reason=unknown_configuration_scope",
            )
            return result
        }
        if (!viewportReadHandlingEnabled && !configurationFontOverrideEnabled) {
            return result
        }
        if (viewportReadHandlingEnabled &&
            resolvedScope == ViewportSourceSnapshot.SCOPE_DISPLAY
        ) {
            if (configurationFontOverrideEnabled && thisObject is Resources && packageName != null) {
                val fontScale = FontScaleOverride.resolveForResourcesWithOwnerReuse(
                    thisObject, store, packageName, result.fontScale,
                )
                FontScaleOverride.applyToConfiguration(result, fontScale)
            }
            ResourcesReadDiagnostics.recordConfigurationSkip(
                packageName,
                "display_decision_miss_passthrough",
                "source=ResourcesRead(getConfiguration), reason=display_decision_miss_passthrough",
            )
            return result
        }
        if (viewportReadHandlingEnabled &&
            frozenRoute?.let {
                it.appProcessProjectionCandidate
            } == true &&
            resolvedScope != ViewportSourceSnapshot.SCOPE_UNKNOWN &&
            packageName != null &&
            AppProcessDensityProjection.applyConfiguration(
                result,
                packageName,
                store,
                runtimePolicy,
                resolvedScope,
                ResourcesImplStoredMetrics.implementationOf(thisObject) ?: thisObject,
                frozenRoute,
            )
        ) {
            if (configurationFontOverrideEnabled) {
                val fontScale = FontScaleOverride.resolveForResourcesWithOwnerReuse(
                    thisObject, store, packageName, result.fontScale,
                )
                FontScaleOverride.applyToConfiguration(result, fontScale)
            }
            return result
        }
        ResourcesReadHooker.applyConfigurationOverride(
            if (thisObject is Resources) thisObject else null,
            result, packageName, store,
            "ResourcesRead(getConfiguration)",
            null,
            false,
            configurationFontOverrideEnabled,
            runtimePolicy,
        )
        return result
    }

    fun metrics(chain: HookBackend.Chain): Any? {
        val result = chain.proceed()
        if (result !is DisplayMetrics) {
            return result
        }
        if (true == internalUpdate.get()) {
            return result
        }
        val thisObject = chain.thisObject
        if (thisObject !is Resources) {
            return result
        }
        val beforeDpi = result.densityDpi
        val beforeDensity = result.density

        fun displayResult(config: Configuration, decision: ResourceProjectionDecision? = null): DisplayMetrics {
            val route = frozenRoute ?: return result
            return isolation?.afterRead(
                thisObject, result, config, beforeDpi, beforeDensity, route.packageName, route.generation, decision,
                settledDisplayRead = decision == null,
            ) ?: result
        }

        if (viewportReadHandlingEnabled) {
            val decision = ResourcesReadHooker.projectionDecisionFor(thisObject, packageName)
            ResourcesReadDiagnostics.recordDecisionProbe("metrics", decision)
            if (decision != null) {
                val config = thisObject.configuration
                val fontScale = config.fontScale
                if (ResourceProjectionApplier.metricsAlreadyMatch(decision, result, fontScale)) {
                    return displayResult(config, decision)
                }
                val writer = ResourcesReadDiagnostics.recordBeforeMetricsWrite(
                    packageName, thisObject, result, config, decision,
                )
                val changed = ResourceProjectionApplier.applyMetrics(decision, result, fontScale)
                if (writer != null) {
                    RuntimeHotPathEvents.event(
                        packageName, "viewport", "resources_read.metrics_live_writer", "after_apply",
                        "$writer, afterDpi=${result.densityDpi}, targetDpi=${decision.metricsDensityDpi()}, changed=$changed",
                    )
                }
                return displayResult(config, decision)
            }
        }
        ResourcesReadDiagnostics.recordDiagnosticCorrelation(packageName, "entered")
        ResourcesReadDiagnostics.recordPerfettoRouteInstant()
        // Font system-emulation owns configuration through the
        // ResourcesImpl/ActivityThread route. When viewport and
        // font-metrics handling are both disabled, leave the
        // DisplayMetrics object untouched and avoid entering the
        // viewport resolver on every read.
        if (!viewportReadHandlingEnabled && !metricsTargetFontOverrideEnabled) {
            return result
        }
        val config = thisObject.configuration
        val resolvedScope =
            when (ViewportConfigurationScope.resolveKind(config)) {
                WindowScopeKind.DISPLAY -> ViewportSourceSnapshot.SCOPE_DISPLAY
                WindowScopeKind.WINDOW -> ViewportSourceSnapshot.SCOPE_WINDOW
                WindowScopeKind.UNKNOWN -> ViewportSourceSnapshot.SCOPE_UNKNOWN
            }
        if (viewportReadHandlingEnabled &&
            !ResourcesMetricsReadReuse.isValidViewportSource(result)
        ) {
            isolation?.forget(result)
            ResourcesReadDiagnostics.recordInvalidMetrics(
                packageName,
                result,
                thisObject,
                resolvedScope,
            )
            val storedFallback = ResourcesImplStoredMetrics.peek(thisObject)?.takeIf { stored ->
                ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                    thisObject,
                    stored,
                    config.screenWidthDp,
                    config.screenHeightDp,
                    config.smallestScreenWidthDp,
                    resolvedScope,
                    System.nanoTime(),
                )
            }
            if (storedFallback != null) {
                RuntimeHotPathEvents.event(
                    packageName,
                    "viewport",
                    "resources_read_display_metrics_override",
                    "cached_framework_fallback",
                    "source=ResourcesRead(getDisplayMetrics), reason=invalid_scratch_cached_route_match" +
                        ", metrics=${storedFallback.widthPixels}x${storedFallback.heightPixels}@${storedFallback.densityDpi}" +
                        ", scope=$resolvedScope",
                )
                // The invalid scratch object was never repaired. Only carry forward isolation
                // already earned by the live display object that is about to escape.
                val route = frozenRoute ?: return storedFallback
                return isolation?.afterRead(
                    thisObject, storedFallback, config, storedFallback.densityDpi, storedFallback.density,
                    route.packageName, route.generation, decision = null,
                    settledDisplayRead = resolvedScope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
                            recoveredDisplay?.matchesDisplay(config, storedFallback) == true,
                ) ?: storedFallback
            }
            ResourcesReadDiagnostics.recordMetricsSkip(
                packageName,
                "invalid_metrics_geometry",
                "source=ResourcesRead(getDisplayMetrics), reason=invalid_metrics_geometry_no_current_cached_metrics",
            )
            // Keep the original framework result when no same-resource, same-configuration,
            // same-scope cache entry proves that the stored value is still current.
            return result
        }
        if (resolvedScope != ViewportSourceSnapshot.SCOPE_DISPLAY) isolation?.forget(result)
        if (viewportReadHandlingEnabled && resolvedScope == ViewportSourceSnapshot.SCOPE_UNKNOWN) {
            ResourcesReadDiagnostics.recordMetricsSkip(
                packageName,
                "unknown_metrics_scope",
                "source=ResourcesRead(getDisplayMetrics), reason=unknown_metrics_scope",
            )
            return result
        }
        if (viewportReadHandlingEnabled && !displayViewportHandlingEnabled &&
            resolvedScope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            !metricsTargetFontOverrideEnabled
        ) {
            return result
        }
        if (viewportReadHandlingEnabled &&
            resolvedScope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            !metricsTargetFontOverrideEnabled &&
            packageName != null &&
            !ResourcesFontScheduler.hasActiveMetricsSuppression(thisObject, packageName)
        ) {
            val settledRoute = frozenRoute?.takeIf {
                it.appProcessProjectionCandidate
            }
            val settledTarget = settledRoute?.let { route ->
                SettledResourceState.settledTargetFor(packageName, route.generation)
            }
            val publishedDisplay = settledTarget?.let {
                VirtualDisplayState.getForTarget(
                    frozenRoute.packageName, frozenRoute.targetSpec, null, frozenRoute.generation,
                )
            }
            if (settledTarget != null && publishedDisplay != null &&
                ResourcesReadHooker.canSkipSettledDisplayMetricsRead(
                    result, config, settledTarget, publishedDisplay,
                )
            ) {
                return displayResult(config)
            }
        }
        if (!viewportReadHandlingEnabled &&
            metricsTargetFontOverrideEnabled &&
            ResourcesReadFallback.reuseCachedFontOnlyMetrics(
                thisObject,
                result,
                thisObject.configuration,
                packageName,
                store,
            )
        ) {
            ResourcesReadDiagnostics.recordMetricsSkip(
                packageName,
                "reused_stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=reused_font_only_metrics",
            )
            return result
        }
        // Font-only system emulation has no viewport decision to make. If its
        // dedicated cache missed, apply the existing font-only projection directly
        // instead of running the generic viewport cache and classifying the read as
        // a source change. This preserves the same projection while removing a
        // repeated viewport-resolution path from every metrics read.
        if (ResourcesReadHooker.shouldUseFontOnlyMetricsPath(
                viewportReadHandlingEnabled,
                metricsTargetFontOverrideEnabled,
            )
        ) {
            internalUpdate.set(true)
            try {
                ResourcesReadHooker.applyMetricsOverride(
                    thisObject,
                    result,
                    thisObject.configuration,
                    packageName,
                    store,
                    viewportReadHandlingEnabled,
                    metricsTargetFontOverrideEnabled,
                    runtimePolicy,
                )
            } finally {
                internalUpdate.set(false)
            }
            return result
        }
        if (viewportReadHandlingEnabled &&
            resolvedScope == ViewportSourceSnapshot.SCOPE_DISPLAY
        ) {
            val settled = ResourcesReadFallback.applySettledOnly(
                thisObject,
                result,
                config,
                packageName,
                windowScoped = false,
                store = store,
                viewportHandlingEnabled = true,
                metricsTargetFontOverrideEnabled = metricsTargetFontOverrideEnabled,
                policy = runtimePolicy,
                viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
            )
            if (settled || recoverSystemDisplay(thisObject, result, config)) return displayResult(config)

            isolation?.forget(result)
            if (metricsTargetFontOverrideEnabled) {
                FontMetricsRead.apply(
                    thisObject, result, config, packageName, store, metricsTargetFontOverrideEnabled,
                )
            }
            ResourcesReadDiagnostics.recordMetricsSkip(
                packageName,
                "display_decision_miss_passthrough",
                "source=ResourcesRead(getDisplayMetrics), reason=display_decision_miss_passthrough",
            )
            return result
        }
        internalUpdate.set(true)
        try {
            ResourcesReadHooker.applyMetricsOverride(
                thisObject,
                result,
                thisObject.configuration,
                packageName,
                store,
                viewportReadHandlingEnabled,
                metricsTargetFontOverrideEnabled,
                runtimePolicy,
                resolvedScope,
            )
        } finally {
            internalUpdate.set(false)
        }
        return result
    }

    // A replay clears loader-local projections, but an already running Activity may never
    // receive another configuration callback. Use the system result only while its
    // configuration and pixels still match. Independently published targets take priority.
    private fun recoverSystemDisplay(
        resources: Resources,
        metrics: DisplayMetrics,
        config: Configuration,
    ): Boolean {
        val route = frozenRoute ?: return false
        if (isolation == null || store == null || route.mode != ViewportApplyMode.SYSTEM ||
            !route.targetSpec.isRelativeScale ||
            ProcessRuntimeSnapshotRegistry.forPackage(route.packageName)?.generation != route.generation
        ) return false
        val recovered = recoveredDisplay?.matchesDisplay(config, metrics) == true
        if (!recovered && metrics.densityDpi == config.densityDpi &&
            metrics.density == DensityOverride.densityFromDpi(config.densityDpi)
        ) return false
        if (!isolation.isLiveDisplay(resources, metrics, config, route.packageName)) return false
        if (!recovered) {
            val now = System.nanoTime()
            if (now < nextMarkerCheckNs) return false
            // A missing marker must not turn a hot getter into a property polling loop.
            nextMarkerCheckNs = now + 1_000_000_000L
            val marker = ViewportRuntimeMarkerBridge.read(
                route.packageName, route.targetSpec.fingerprint(), RuntimeClock.crossProcessMarkerMillis(),
            )
            if (!marker.hit || marker.record?.sourceSignature == null) return false
            val context = RelativeViewportOwnership.OwnershipContext(marker.record)
            if (!context.matchesDisplay(config, metrics)) return false
            recoveredDisplay = context
        }
        SettledMetricsRead.apply(
            resources, metrics, config, route.packageName, store, config.densityDpi,
            displayResult = null, preserveOwnPixels = true,
            metricsTargetFontOverrideEnabled = metricsTargetFontOverrideEnabled, compatRead = false,
        )
        return true
    }

    private fun RelativeViewportOwnership.OwnershipContext.matchesDisplay(
        config: Configuration,
        metrics: DisplayMetrics,
    ): Boolean {
        val marker = record ?: return false
        return marker.scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            marker.resultWidthDp == config.screenWidthDp && marker.resultHeightDp == config.screenHeightDp &&
            marker.resultSmallestWidthDp == config.smallestScreenWidthDp &&
            RelativeViewportOwnership.metricsCarryRelativeResult(
                this, config.densityDpi, metrics.widthPixels, metrics.heightPixels,
            )
    }

    fun system(chain: HookBackend.Chain): Any? {
        val result = chain.proceed()
        if (result !is Resources) {
            return result
        }
        // Suppress the getConfiguration/getDisplayMetrics hooks for
        // the internal reads below; this method applies both
        // overrides explicitly, so without the guard each read would
        // re-trigger the other hooks and run override work twice on
        // a hot path.
        val reentrant = true == internalUpdate.get()
        if (!reentrant) {
            internalUpdate.set(true)
        }
        try {
            val config = result.configuration
            ResourcesReadHooker.applyConfigurationOverride(
                result, config, packageName, store,
                "ResourcesRead(getSystem)",
                null,
                // Resources.getSystem() is global system
                // resources, not an app-scoped viewport. Applying
                // the app ratio here feeds transformed density
                // back into Display and compounds the scale.
                false,
                configurationFontOverrideEnabled,
                runtimePolicy
            )
            val metrics = result.displayMetrics
            ResourcesReadHooker.applyMetricsOverride(
                result,
                metrics,
                config,
                packageName,
                store,
                false,
                metricsTargetFontOverrideEnabled,
                runtimePolicy,
            )
        } finally {
            if (!reentrant) {
                internalUpdate.set(false)
            }
        }
        return result
    }

}
