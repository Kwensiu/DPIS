package com.dpis.module.resources.hooks

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.resources.fallback.ResourcesReadFallback
import com.dpis.module.resources.projection.ResourceProjectionApplier
import com.dpis.module.resources.state.ResourcesMetricsReadReuse
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.font.ResourcesFontScheduler
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.resources.ResourcesReadHookPolicy
import com.dpis.module.viewport.AppProcessDensityProjection
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.window.WindowScopeKind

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
                    val fontScale = FontScaleOverride.resolveForResources(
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
            frozenRoute?.let {
                it.owner == RuntimeOwner.APP_PROCESS && it.mode == ViewportApplyMode.COMPAT
            } == true &&
            resolvedScope != ViewportSourceSnapshot.SCOPE_UNKNOWN &&
            packageName != null &&
            AppProcessDensityProjection.applyConfiguration(
                result,
                packageName,
                store,
                runtimePolicy,
                resolvedScope,
                thisObject,
                frozenRoute,
            )
        ) {
            if (configurationFontOverrideEnabled) {
                val fontScale = FontScaleOverride.resolveForResources(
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
                ResourceProjectionApplier.applyMetrics(decision, result, fontScale)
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
            ResourcesReadDiagnostics.recordMetricsSkip(
                packageName,
                "invalid_metrics_geometry",
                "source=ResourcesRead(getDisplayMetrics), reason=invalid_metrics_geometry",
            )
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
                it.owner == RuntimeOwner.APP_PROCESS && it.mode == ViewportApplyMode.COMPAT
            }
            val settledTarget = settledRoute?.let { route ->
                com.dpis.module.resources.state.SettledResourceState.settledTargetFor(
                    packageName,
                    route.generation
                )
            }
            val publishedDisplay = settledTarget?.let {
                VirtualDisplayState.getForPackage(packageName) ?: VirtualDisplayState.get()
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
        val sourceDensityDpi = result.densityDpi
        val sourceDensityBits = result.density.toBits()
        val sourceScaledDensityBits = result.scaledDensity.toBits()
        val sourceWidthPixels = result.widthPixels
        val sourceHeightPixels = result.heightPixels
        if (viewportReadHandlingEnabled &&
            frozenRoute?.let {
                it.owner == RuntimeOwner.APP_PROCESS && it.mode == ViewportApplyMode.COMPAT
            } == true &&
            packageName != null &&
            AppProcessDensityProjection.applyMetrics(
                result,
                packageName,
                store,
                if (metricsTargetFontOverrideEnabled) {
                    FontScaleOverride.resolveForResources(
                        thisObject,
                        store,
                        packageName,
                        result.scaledDensity / result.density,
                    ).effective
                } else {
                    null
                },
                runtimePolicy,
                resolvedScope,
                thisObject,
                frozenRoute,
            )
        ) {
            ResourcesMetricsReadReuse.remember(
                thisObject,
                result.densityDpi,
                result.density.toBits(),
                result.scaledDensity.toBits(),
                result.widthPixels,
                result.heightPixels,
                System.nanoTime(),
                sourceDensityDpi = sourceDensityDpi,
                sourceDensityBits = sourceDensityBits,
                sourceScaledDensityBits = sourceScaledDensityBits,
                sourceWidthPx = sourceWidthPixels,
                sourceHeightPx = sourceHeightPixels,
                viewportScope = resolvedScope,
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
