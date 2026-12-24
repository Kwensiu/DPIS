package io.github.kwensiu.dpis.runtime.resources.read

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.resources.FontMetricsRead
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.diagnostics.resources.ResourcesLifecycleEvidence
import io.github.kwensiu.dpis.viewport.policy.ConfigurationTransientPolicy
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse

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

    /**
     * Consumes only the already-authorized stored/settled result. A DISPLAY read miss
     * must not fall through into ViewportMetricsRead, which would treat projected
     * metrics as a new source.
     */
    internal fun applySettledOnly(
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
    ): Boolean = SettledMetricsRead.applyPublishedOrStored(
        resourceScope, metrics, config, packageName, windowScoped, store,
        viewportHandlingEnabled, metricsTargetFontOverrideEnabled, policy, viewportScope,
    ).handled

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
        if (viewportHandlingEnabled && viewportScope == ViewportSourceSnapshot.SCOPE_DISPLAY) {
            if (metricsTargetFontOverrideEnabled) {
                FontMetricsRead.apply(
                    resourceScope,
                    metrics,
                    config,
                    packageName,
                    store,
                    metricsTargetFontOverrideEnabled,
                )
            }
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "display_decision_miss_passthrough",
                "source=ResourcesRead(getDisplayMetrics), reason=display_decision_miss_passthrough",
            )
            return
        }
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
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
        val settled = settledGeneration?.let { generation ->
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                packageName,
                generation,
            )
        }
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


    // The cache tracks the actual framework field used by resource emulation.
    @Suppress("DEPRECATION")
    fun rememberResolvedMetrics(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        sourceDensityDpi: Int? = null,
        sourceDensity: Float? = null,
        sourceScaledDensity: Float? = null,
        sourceWidthPixels: Int? = null,
        sourceHeightPixels: Int? = null,
        viewportScope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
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
            viewportScope = viewportScope,
        )
    }
}
