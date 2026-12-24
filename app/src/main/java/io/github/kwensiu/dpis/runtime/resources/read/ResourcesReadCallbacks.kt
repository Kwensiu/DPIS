package io.github.kwensiu.dpis.runtime.resources.read


import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.resources.FontMetricsRead
import io.github.kwensiu.dpis.hooks.ResourcesReadHookPolicy
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.runtime.resources.ResourceProjectionApplier
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind

internal class ResourcesReadCallbacks(
    private val packageName: String?,
    private val store: DpisConfigStore?,
    private val runtimePolicy: HookRuntimePolicy?,
    policy: ResourcesReadHookPolicy,
    private val frozenRoute: AppProcessDensityProjection.ViewportRouteContext?,
) {
    private val viewportReadHandlingEnabled = policy.viewportHandlingEnabled
    private val configurationFontOverrideEnabled = policy.configurationFontOverrideEnabled
    private val metricsTargetFontOverrideEnabled = policy.metricsTargetFontOverrideEnabled
    private val displayViewportHandlingEnabled = policy.displayViewportHandlingEnabled
    private val internalUpdate = ThreadLocal<Boolean>()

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
        if (viewportReadHandlingEnabled) {
            val decision = ResourcesReadHooker.projectionDecisionFor(thisObject, packageName)
            ResourcesReadDiagnostics.recordDecisionProbe("metrics", decision)
            if (decision != null) {
                val fontScale = thisObject.configuration.fontScale
                val targetDensity = decision.metricsDensityDpi()
                if (ResourceProjectionApplier.metricsAlreadyMatch(decision, result, fontScale)) {
                    return result
                }
                val storedMetrics = ResourcesImplStoredMetrics.peek(thisObject)
                val storedIdentity = storedMetrics?.let(System::identityHashCode)
                val resultIdentity = System.identityHashCode(result)
                val liveStoredMetrics = storedIdentity != null && storedIdentity == resultIdentity
                val beforeDensity = result.densityDpi
                val shouldRecordLiveWriter = RuntimeTransport.isCaptureActive &&
                        (targetDensity == 441 || beforeDensity == 441 || liveStoredMetrics)
                if (shouldRecordLiveWriter) {
                    RuntimeHotPathEvents.event(
                        packageName,
                        "viewport",
                        "resources_read.metrics_live_writer",
                        "before_apply",
                        "resultIdentity=" + resultIdentity + " , storedIdentity=" + storedIdentity +
                                ", liveStoredMetrics=" + liveStoredMetrics + " , beforeDpi=" + beforeDensity +
                                ", beforePixels=" + result.widthPixels + "x" + result.heightPixels +
                                ", config=" + thisObject.configuration.screenWidthDp + "x" +
                                thisObject.configuration.screenHeightDp + "/sw" +
                                thisObject.configuration.smallestScreenWidthDp + "@" +
                                thisObject.configuration.densityDpi +
                                ", targetDpi=" + targetDensity + " , scope=" + decision.scope + " , reason=" + decision.reason,
                    )
                }
                val changed = ResourceProjectionApplier.applyMetrics(decision, result, fontScale)
                if (shouldRecordLiveWriter) {
                    RuntimeHotPathEvents.event(
                        packageName,
                        "viewport",
                        "resources_read.metrics_live_writer",
                        "after_apply",
                        "resultIdentity=" + resultIdentity + " , storedIdentity=" + storedIdentity +
                                ", liveStoredMetrics=" + liveStoredMetrics + " , beforeDpi=" + beforeDensity +
                                ", beforePixels=" + result.widthPixels + "x" + result.heightPixels +
                                ", config=" + thisObject.configuration.screenWidthDp + "x" +
                                thisObject.configuration.screenHeightDp + "/sw" +
                                thisObject.configuration.smallestScreenWidthDp + "@" +
                                thisObject.configuration.densityDpi +
                                ", afterDpi=" + result.densityDpi + " , targetDpi=" + targetDensity + " , changed=" + changed,
                    )
                }
                return result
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
        val resolvedScope =
            when (ViewportConfigurationScope.resolveKind(thisObject.configuration)) {
                WindowScopeKind.DISPLAY -> ViewportSourceSnapshot.SCOPE_DISPLAY
                WindowScopeKind.WINDOW -> ViewportSourceSnapshot.SCOPE_WINDOW
                WindowScopeKind.UNKNOWN -> ViewportSourceSnapshot.SCOPE_UNKNOWN
            }
        if (viewportReadHandlingEnabled &&
            !ResourcesMetricsReadReuse.isValidViewportSource(result)
        ) {
            ResourcesReadDiagnostics.recordInvalidMetrics(
                packageName,
                result,
                thisObject,
                resolvedScope,
            )
            val configuration = thisObject.configuration
            val storedFallback = ResourcesImplStoredMetrics.peek(thisObject)?.takeIf { stored ->
                ResourcesMetricsReadReuse.matchesKnownCurrentMetrics(
                    thisObject,
                    stored,
                    configuration.screenWidthDp,
                    configuration.screenHeightDp,
                    configuration.smallestScreenWidthDp,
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
                return storedFallback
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
                io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                    packageName,
                    route.generation
                )
            }
            val publishedDisplay = settledTarget?.let {
                val routePackage = frozenRoute.packageName
                val targetSpec = frozenRoute.targetSpec
                val generation = frozenRoute.generation
                VirtualDisplayState.getForTarget(routePackage, targetSpec, null, generation)
            }
            if (settledTarget != null && publishedDisplay != null &&
                ResourcesReadHooker.canSkipSettledDisplayMetricsRead(
                    result, thisObject.configuration, settledTarget, publishedDisplay,
                )
            ) {
                return result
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
                thisObject.configuration,
                packageName,
                windowScoped = false,
                store = store,
                viewportHandlingEnabled = true,
                metricsTargetFontOverrideEnabled = metricsTargetFontOverrideEnabled,
                policy = runtimePolicy,
                viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
            )
            if (!settled && metricsTargetFontOverrideEnabled) {
                FontMetricsRead.apply(
                    thisObject,
                    result,
                    thisObject.configuration,
                    packageName,
                    store,
                    metricsTargetFontOverrideEnabled,
                )
            }
            if (!settled) {
                ResourcesReadDiagnostics.recordMetricsSkip(
                    packageName,
                    "display_decision_miss_passthrough",
                    "source=ResourcesRead(getDisplayMetrics), reason=display_decision_miss_passthrough",
                )
            }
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
