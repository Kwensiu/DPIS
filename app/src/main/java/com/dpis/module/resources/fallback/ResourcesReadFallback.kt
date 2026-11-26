package com.dpis.module.resources.fallback

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.resources.hooks.ResourcesReadHooker
import com.dpis.module.resources.state.ResourcesMetricsReadReuse
import com.dpis.module.runtime.resources.ResourcesLifecycleEvidence
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.AppProcessDensityProjection
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.policy.ConfigurationTransientPolicy

/** Coordinates resource metrics reads without owning their cached state. */
internal object ResourcesReadFallback {
    @JvmStatic
    internal fun reuseCachedFontOnlyMetrics(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        config: Configuration,
        packageName: String?,
        store: DpisConfigStore?,
    ): Boolean = FontMetricsRead.reuseCached(resourceScope, metrics, config, packageName, store)

    fun apply(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        windowScoped: Boolean,
        store: DpisConfigStore? = null,
        viewportHandlingEnabled: Boolean = true,
        metricsTargetFontOverrideEnabled: Boolean = false,
        policy: HookRuntimePolicy? = null,
        viewportScope: String? = null,
    ) {
        val authority = SettledMetricsRead.applyPublishedOrStored(
            resourceScope, metrics, config, packageName, windowScoped, store,
            viewportHandlingEnabled, metricsTargetFontOverrideEnabled, policy, viewportScope,
        )
        if (authority.handled) return
        var packageName = packageName
        var store = store
        packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(store, packageName)
        store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(store, packageName)
        if (metrics == null || config == null) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName, "null_input",
                "source=ResourcesRead(getDisplayMetrics), reason=null_input"
            )
            return
        }
        ResourcesLifecycleEvidence.record(
            packageName,
            "ResourcesRead",
            resourceScope,
            config,
            metrics,
        )
        if (ConfigurationTransientPolicy.isTransient(config)) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "transient_configuration",
                "source=ResourcesRead(getDisplayMetrics), reason=transient_configuration",
            )
            return
        }
        /**
         * Register the source baseline from the first usable callback.
         *
         * The hook installer runs before the process configuration exists, so reading
         * `Resources.getSystem()` there yields an empty configuration (width 0, density
         * 640) and the baseline is silently discarded. This callback is the first place
         * that carries a real configuration and metrics, which is what the baseline
         * needs to describe the untouched source.
         */
        registerBaselineIfAbsent(packageName, store, config, metrics)
        /**
         * Apply the projection this generation already settled on.
         *
         * `ResourcesImpl` resolves the target once per generation from the system marker.
         * This callback runs dozens of times per session, so it reads that settled value
         * instead of repeating ownership, marker and lane resolution: the repetition is
         * what the 2026-11-13 jank capture measured. When nothing is settled the metrics
         * are left untouched; guessing here would reintroduce the cross-write.
         */
        val settledGeneration =
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        val settled = com.dpis.module.resources.state.SettledResourceState.settledTargetFor(
            packageName,
            settledGeneration
        )
        if (settled != null && authority.enforcementAllowed) {
            val settledPixels = authority.publishedRecord?.takeIf { record ->
                record.widthDp == settled.widthDp &&
                        record.heightDp == settled.heightDp &&
                        record.smallestWidthDp == settled.smallestWidthDp &&
                        record.densityDpi == settled.densityDpi
            }
            SettledMetricsRead.apply(
                resourceScope,
                metrics,
                config,
                packageName,
                store,
                settled.densityDpi,
                settledPixels,
                preserveOwnPixels = windowScoped,
                metricsTargetFontOverrideEnabled,
                compatRead = AppProcessDensityProjection.isCompatRoute(store, packageName, policy),
            )
            return
        }
        /**
         * Skips local viewport resolution only when no generation result exists.
         *
         * WHAT IT IS FOR. With no settled result, this callback must not guess a display target;
         * it still keeps the font metrics route reachable. A settled result rejected by the
         * display-scope gate continues through ownership and lane resolution below.
         *
         * WHY THE DISTINCTION MATTERS. The target value is not sufficient authority to write a
         * WINDOW/UNKNOWN callback, but those scopes can still need their own local resolution.
         * QQ captures also show repeated ownership work is expensive when every ResourcesImpl
         * projection for an UNKNOWN generation is declined.
         *
         * WHEN TO OVERTURN. Remove the absent-result shortcut when callbacks receive a frozen
         * owner/scope outcome that avoids repeated resolution without changing window behavior.
         */
        if (viewportHandlingEnabled && settled == null &&
            viewportScope == ViewportSourceSnapshot.SCOPE_UNKNOWN
        ) {
            val skipReason = "no_settled_target"
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                skipReason,
                "source=ResourcesRead(getDisplayMetrics), reason=" + skipReason +
                        ", generation=" + settledGeneration +
                        ", scope=" + viewportScope +
                        ", windowScoped=" + windowScoped,
            )
            // The font projection keeps its own full path; only the viewport resolver is
            // skipped, because this generation settled on nothing to project.
            FontMetricsRead.apply(
                resourceScope,
                metrics,
                config,
                packageName,
                store,
                metricsTargetFontOverrideEnabled,
            )
            return
        }
        if (!viewportHandlingEnabled) {
            /**
             * Only a route without viewport work enters the font-only projection.
             *
             * This used to be the only gate, so a system-mode viewport route (whose read
             * side was disabled to avoid repeated ownership resolution) fell into
             * the font-only writer, which returns immediately when the font target factor is
             * zero. That left `getDisplayMetrics` unscaled in the system mode: the
             * configuration was projected but the layout never saw it.
             */
            FontMetricsRead.apply(
                resourceScope,
                metrics,
                config,
                packageName,
                store,
                metricsTargetFontOverrideEnabled,
            )
            return
        }
        ViewportMetricsRead.apply(
            resourceScope, metrics, config, requireNotNull(packageName), windowScoped, store,
            metricsTargetFontOverrideEnabled, policy,
        )
    }

    /**
     * Records the untouched source once, from a callback that has real values.
     *
     * Skips when a baseline already exists for this package so a later, already
     * projected configuration cannot overwrite the original source.
     */
    private fun registerBaselineIfAbsent(
        packageName: String?,
        store: DpisConfigStore?,
        config: Configuration,
        metrics: DisplayMetrics,
    ) {
        if (packageName.isNullOrBlank() || store == null) return
        if (AppProcessDensityProjection.sourceDensityDpiFor(packageName) != null) return
        val targetSpec = store.getTargetViewportSpec(packageName)
        if (!targetSpec.isEnabled) return
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        AppProcessDensityProjection.registerDisplayBaseline(
            packageName,
            generation,
            targetSpec,
            config,
            metrics,
        )
    }

    fun rememberResolvedMetrics(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        sourceDensityDpi: Int? = null,
        sourceDensity: Float? = null,
        sourceScaledDensity: Float? = null,
        sourceWidthPixels: Int? = null,
        sourceHeightPixels: Int? = null,
    ) {
        ResourcesMetricsReadReuse.remember(
            resourceScope,
            metrics.densityDpi,
            metrics.density.toBits(),
            metrics.scaledDensity.toBits(),
            metrics.widthPixels,
            metrics.heightPixels,
            System.nanoTime(),
            sourceDensityDpi = sourceDensityDpi ?: metrics.densityDpi,
            sourceDensityBits = (sourceDensity ?: metrics.density).toBits(),
            sourceScaledDensityBits = (sourceScaledDensity ?: metrics.scaledDensity).toBits(),
            sourceWidthPx = sourceWidthPixels ?: metrics.widthPixels,
            sourceHeightPx = sourceHeightPixels ?: metrics.heightPixels,
        )
    }
}
