package io.github.kwensiu.dpis.runtime.resources.read


import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.resources.FontMetricsRead
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.RelativeViewportOwnership
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportLaneResolver
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportResolvedTarget
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayReuse
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import kotlin.math.abs

/** Resolves marker, window and display targets after settled reuse has declined. */
internal object ViewportMetricsRead {
    // This route intentionally reads and writes the framework's scaledDensity field
    // to preserve metric emulation across supported Android versions.
    @Suppress("DEPRECATION")
    fun apply(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        config: Configuration,
        packageName: String,
        windowScoped: Boolean,
        store: DpisConfigStore?,
        metricsTargetFontOverrideEnabled: Boolean,
        policy: HookRuntimePolicy?,
    ) {
        val ownershipContext = RelativeViewportOwnership.resolveContext(store, packageName, policy)
        val laneDecision =
            ViewportLaneResolver.resolve(
                packageName,
                config,
                metrics,
                ownershipContext.record,
            )
        val runtimeViewport = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport
        if (laneDecision.allowsDisplayResult &&
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                ownershipContext,
                packageName,
                config,
            )
        ) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "system_server_owns_relative_viewport",
                "source=ResourcesRead(getDisplayMetrics), reason=system_server_owns_relative_viewport",
            )
            return
        }
        val mayProbeSystemServerOwnership = runtimeViewport?.mayProbeSystemServerOwnership
            ?: AppProcessDensityProjection.shouldProbeSystemServerOwnership(
                store,
                packageName,
                policy,
            )
        if (mayProbeSystemServerOwnership &&
            RelativeViewportOwnership.metricsCarryRelativeResult(
                ownershipContext,
                metrics.densityDpi,
                metrics.widthPixels,
                metrics.heightPixels,
            )
        ) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "system_server_owns_relative_viewport",
                "source=ResourcesRead(getDisplayMetrics), reason=system_server_owns_relative_viewport",
            )
            return
        }
        /**
         * Derive from the immutable baseline, not from an already-projected value.
         *
         * `config.densityDpi` can already hold a projected density. Using it as the
         * source applies the scale a second time: QQ's 480 base became 432, then a
         * second pass turned 432 into 486, and `GlobalDisplayMetricsManager.checkDensity`
         * saw two different densities and killed the process.
         */
        val baselineDensityDpi = AppProcessDensityProjection.sourceDensityDpiFor(packageName)

        /**
         * A configuration that already carries the projected density must be reused
         * as-is.
         *
         * The projection scales dp and density together, so a configuration whose
         * density differs from the recorded baseline is already a result. Reading its
         * dp values again as a source and scaling once more is what turned QQ's 432
         * into 486 on the next callback. When the configuration still shows the
         * baseline density it is untouched and may be projected normally.
         */
        val configurationAlreadyProjected =
            baselineDensityDpi != null && config.densityDpi > 0 &&
                    config.densityDpi != baselineDensityDpi
        var targetDensityDpi = if (config.densityDpi > 0) {
            config.densityDpi
        } else {
            metrics.densityDpi
        }
        var densitySource = if (config.densityDpi > 0) "configuration" else "metrics"
        if (targetDensityDpi <= 0) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName, "invalid_target_density",
                "source=ResourcesRead(getDisplayMetrics), reason=invalid_target_density",
            )
            return
        }
        val originalDensityDpi = metrics.densityDpi
        val originalDensity = metrics.density
        val originalScaledDensity = metrics.scaledDensity
        val originalWidthPixels = metrics.widthPixels
        val originalHeightPixels = metrics.heightPixels
        if (windowScoped) {
            WindowBoundsState.pixelsForCallback(
                packageName, originalWidthPixels, originalHeightPixels,
            )
        }
        val effectiveWindowScoped = (windowScoped ||
                WindowBoundsState.matchesWindowMetrics(
                    packageName,
                    originalWidthPixels,
                    originalHeightPixels,
                )) &&
                !differsFromRecordedWindow(
                    packageName,
                    originalWidthPixels,
                    originalHeightPixels,
                )
        val observedWindowBounds = if (windowScoped)
            WindowBoundsState.currentWindowBounds(packageName)
        else
            null
        val metricsMatchObservedWindow = observedWindowBounds == null
                || metrics.widthPixels == observedWindowBounds.width
                && metrics.heightPixels == observedWindowBounds.height
        if (ResourcesMetricsReadReuse.applyCachedConfiguration(
                resourceScope,
                config.screenWidthDp,
                config.screenHeightDp,
                config.smallestScreenWidthDp,
                if (config.fontScale > 0f) config.fontScale else 1.0f,
                metrics,
                System.nanoTime(),
                sourceDensityDpi = metrics.densityDpi,
                sourceDensityBits = metrics.density.toBits(),
                sourceScaledDensityBits = metrics.scaledDensity.toBits(),
                sourceWidthPx = metrics.widthPixels,
                sourceHeightPx = metrics.heightPixels,
                viewportScope = if (effectiveWindowScoped) {
                    ViewportSourceSnapshot.SCOPE_WINDOW
                } else {
                    ViewportSourceSnapshot.SCOPE_DISPLAY
                },
            )
        ) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "reused_stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=reused_configuration_metrics",
            )
            return
        }
        if (metricsMatchObservedWindow && reuseResolvedMetrics(
                resourceScope,
                packageName,
                metrics,
                if (effectiveWindowScoped) {
                    ViewportSourceSnapshot.SCOPE_WINDOW
                } else {
                    ViewportSourceSnapshot.SCOPE_DISPLAY
                },
            )
        ) {
            return
        }
        /**
         * The configuration already carries a projected density, so this callback has
         * nothing left to project. Writing again would either repeat the same scale on
         * an already-scaled value or, when the pixel check above did not match, apply a
         * second scale that the app never published.
         */
        if (configurationAlreadyProjected && metrics.densityDpi == config.densityDpi) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "already_projected_configuration",
                "source=ResourcesRead(getDisplayMetrics), reason=already_projected_configuration",
            )
            ResourcesReadFallback.rememberResolvedMetrics(
                resourceScope,
                metrics,
                sourceDensityDpi = metrics.densityDpi,
                sourceDensity = metrics.density,
                sourceScaledDensity = metrics.scaledDensity,
                sourceWidthPixels = metrics.widthPixels,
                sourceHeightPixels = metrics.heightPixels,
                viewportScope = if (effectiveWindowScoped) {
                    ViewportSourceSnapshot.SCOPE_WINDOW
                } else {
                    ViewportSourceSnapshot.SCOPE_DISPLAY
                },
            )
            return
        }
        var targetDensity = DensityOverride.densityFromDpi(targetDensityDpi)
        val targetFontFactor = FontScaleOverride.targetFactorForResources(store, packageName)
        val observedFontScale = if (config.fontScale > 0f) config.fontScale else 1.0f
        // Skip font scheduler observe when targetFactor is zero (font=off).
        // This was already fixed in FontScaleOverride.resolveForResources, but keep
        // the direct observe path consistent.
        if (targetFontFactor > 0f) {
            ResourcesFontScheduler.observeResourcesFontScale(
                resourceScope,
                packageName,
                observedFontScale,
                targetFontFactor
            )
        }
        val fontScale = FontMetricsRead.resolveScale(
            resourceScope,
            packageName,
            observedFontScale,
            targetFontFactor,
            metricsTargetFontOverrideEnabled
        )
        var targetScaledDensity = DensityOverride.scaledDensityFrom(targetDensityDpi, fontScale)

        var metricsChanged =
            originalDensityDpi != targetDensityDpi ||
                    abs(originalDensity - targetDensity) > FontScaleOverride.EPSILON ||
                    abs(originalScaledDensity - targetScaledDensity) > FontScaleOverride.EPSILON
        if (metricsChanged) {
            DensityWriteTrace.instant(
                "metrics_read_viewport",
                targetDensityDpi,
                "from=${originalDensityDpi}",
            )
            metrics.densityDpi = targetDensityDpi
            metrics.density = targetDensity
            metrics.scaledDensity = targetScaledDensity
        }
        // A display-scoped system_server marker is already the authoritative
        // viewport result. Re-resolving the target from properties for every
        // font-driven metrics callback only repeats reflection and ownership
        // work; window/inset callbacks still use the local resolver because
        // their geometry can differ from the published display result.
        val localViewportResult = if (!effectiveWindowScoped) {
            systemServerDisplayViewportResult(
                ownershipContext,
                laneDecision,
            )
                ?: resolveLocalMetricsViewportResult(config, packageName, store, false)
        } else {
            resolveLocalMetricsViewportResult(config, packageName, store, true)
        }
        if (localViewportResult != null && localViewportResult.densityDpi > 0 &&
            (!effectiveWindowScoped || config.densityDpi <= 0)
        ) {
            targetDensityDpi = RelativeViewportOwnership.publishedMetricsDensityDpi(
                store,
                packageName,
                config,
                localViewportResult.densityDpi,
            )
            densitySource = "viewport-target"
        }
        val applied = VirtualDisplayReuse.forMetrics(
            packageName,
            config,
            effectiveWindowScoped,
            originalWidthPixels,
            originalHeightPixels,
        )
        if (applied != null && applied.densityDpi > 0 &&
            (!effectiveWindowScoped || config.densityDpi <= 0)
        ) {
            targetDensityDpi = applied.densityDpi
            densitySource = "virtual-display-state"
        }
        val viewportDensityKnown =
            (localViewportResult != null && localViewportResult.densityDpi > 0) ||
                    (applied != null && applied.densityDpi > 0)
        targetDensity = DensityOverride.densityFromDpi(targetDensityDpi)
        targetScaledDensity = DensityOverride.scaledDensityFrom(targetDensityDpi, fontScale)
        metricsChanged = metricsChanged ||
                originalDensityDpi != targetDensityDpi ||
                abs(originalDensity - targetDensity) > FontScaleOverride.EPSILON ||
                abs(originalScaledDensity - targetScaledDensity) > FontScaleOverride.EPSILON
        if (metricsChanged) {
            DensityWriteTrace.instant(
                "metrics_read_window",
                targetDensityDpi,
                "from=${originalDensityDpi}",
            )
            metrics.densityDpi = targetDensityDpi
            metrics.density = targetDensity
            metrics.scaledDensity = targetScaledDensity
            if (viewportDensityKnown) {
                DensityOverride.alignProcessBitmapDensity(targetDensityDpi)
            }
        }
        if (applied != null) {
            if (metrics.widthPixels != applied.widthPx || metrics.heightPixels != applied.heightPx) {
                metrics.widthPixels = applied.widthPx
                metrics.heightPixels = applied.heightPx
                metricsChanged = true
            }
        }
        if (effectiveWindowScoped && applied == null &&
            !WindowBoundsState.matchesDisplayPixels(originalWidthPixels, originalHeightPixels)
        ) {
            WindowBoundsState.currentWindowBounds(packageName)?.let { bounds ->
                if (metrics.widthPixels != bounds.width || metrics.heightPixels != bounds.height) {
                    metrics.widthPixels = bounds.width
                    metrics.heightPixels = bounds.height
                    metricsChanged = true
                }
            }
        }
        if (!metricsChanged) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=stable_metrics"
            )
        }
        ResourcesReadFallback.rememberResolvedMetrics(
            resourceScope,
            metrics,
            originalDensityDpi,
            originalDensity,
            originalScaledDensity,
            originalWidthPixels,
            originalHeightPixels,
            viewportScope = if (effectiveWindowScoped) {
                ViewportSourceSnapshot.SCOPE_WINDOW
            } else {
                ViewportSourceSnapshot.SCOPE_DISPLAY
            },
        )

        logMetricsIfChanged(
            metricsChanged,
            packageName,
            densitySource,
            config,
            localViewportResult,
            applied,
            originalDensityDpi,
            originalDensity,
            originalScaledDensity,
            originalWidthPixels,
            originalHeightPixels,
            metrics
        )
    }

    /** Display pixels differ from the recorded window, so they stay on the display path. */
    private fun differsFromRecordedWindow(
        packageName: String?,
        widthPixels: Int,
        heightPixels: Int,
    ): Boolean {
        val window = WindowBoundsState.currentWindowBounds(packageName) ?: return false
        return abs(widthPixels - window.width) > 1 || abs(heightPixels - window.height) > 1
    }

    // Diagnostic evidence must report the actual emulated framework field.
    @Suppress("DEPRECATION")
    private fun logMetricsIfChanged(
        metricsChanged: Boolean,
        packageName: String?,
        densitySource: String?,
        config: Configuration?,
        localViewportResult: LocalMetricsViewportResult?,
        applied: VirtualDisplayOverride.Result?,
        originalDensityDpi: Int,
        originalDensity: Float,
        originalScaledDensity: Float,
        originalWidthPixels: Int,
        originalHeightPixels: Int,
        metrics: DisplayMetrics
    ) {
        if (!metricsChanged) {
            return
        }
        val detail = "source=ResourcesRead(getDisplayMetrics), densitySource=$densitySource, " +
                "densityDpi=$originalDensityDpi->${metrics.densityDpi}, " +
                "density=$originalDensity->${metrics.density}, " +
                "scaledDensity=$originalScaledDensity->${metrics.scaledDensity}, " +
                "widthPx=$originalWidthPixels->${metrics.widthPixels}, " +
                "heightPx=$originalHeightPixels->${metrics.heightPixels}"
        if (ResourcesReadHooker.logIfChanged(
                packageName + ":ResourcesRead(getDisplayMetrics)",
                "DPIS_VIEWPORT ResourcesRead(getDisplayMetrics) override: package=$packageName" +
                        ", densitySource=$densitySource" +
                        ", resolution=${describeResolution(localViewportResult?.resolution)}" +
                        ", config=${ResourcesReadHooker.describeConfiguration(config)}" +
                        ", localTarget=${describeLocalMetricsResult(localViewportResult)}" +
                        ", virtualDisplay=${describeVirtualDisplayResult(applied)}" +
                        ", densityDpi $originalDensityDpi -> ${metrics.densityDpi}" +
                        ", density $originalDensity -> ${metrics.density}" +
                        ", scaledDensity $originalScaledDensity -> ${metrics.scaledDensity}" +
                        ", widthPx $originalWidthPixels -> ${metrics.widthPixels}" +
                        ", heightPx $originalHeightPixels -> ${metrics.heightPixels}"
            )
        ) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_read_display_metrics_override",
                detail
            )
        }
    }

    // Reuse is valid only when the actual emulated framework field still matches.
    @Suppress("DEPRECATION")
    private fun reuseResolvedMetrics(
        resourceScope: Any?,
        packageName: String?,
        metrics: DisplayMetrics,
        viewportScope: String,
    ): Boolean {
        if (!ResourcesMetricsReadReuse.matchesDisplayMetrics(
                resourceScope,
                metrics.densityDpi,
                metrics.density.toBits(),
                metrics.scaledDensity.toBits(),
                metrics.widthPixels,
                metrics.heightPixels,
                System.nanoTime(),
                viewportScope = viewportScope,
            )
        ) {
            return false
        }
        ResourcesReadHooker.recordMetricsSkip(
            packageName,
            "reused_stable_metrics",
            "source=ResourcesRead(getDisplayMetrics), reason=reused_stable_metrics",
        )
        return true
    }

    private fun resolveLocalMetricsViewportResult(
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        windowScoped: Boolean
    ): LocalMetricsViewportResult? {
        if (store == null || config == null) {
            return null
        }
        val source = ViewportSourceSnapshot.fromConfiguration(
            ViewportSourceSnapshot.ORIGIN_RESOURCES_READ, config, null
        )
        val resolution =
            TargetViewportWidthResolver.resolve(store, packageName, source)
        if (!resolution.isAppProcessBorrowTarget) {
            return null
        }
        val stableTarget =
            ViewportResolvedTarget.virtualDisplayResult(
                resolution, resolution.effectiveSmallestWidthDp
            )
        if (windowScoped) {
            val physicalBounds = WindowBoundsState.currentWindowBounds(packageName)
            if (physicalBounds != null) {
                val physicalResult = ViewportOverride.deriveWindowScoped(
                    config,
                    resolution.effectiveSmallestWidthDp,
                    stableTarget,
                    physicalBounds.width,
                    physicalBounds.height,
                )
                return LocalMetricsViewportResult(resolution, physicalResult)
            }
            val result = ViewportResolvedTarget.appProcessWindowMetricsResult(
                config,
                resolution,
                resolution.effectiveSmallestWidthDp,
            )
            if (result != null) {
                return LocalMetricsViewportResult(resolution, result)
            }
        }
        val deriveAsDisplay = windowScoped && stableTarget == null
        val result = ViewportOverride.derive(
            config,
            resolution.effectiveSmallestWidthDp,
            !deriveAsDisplay && windowScoped,
            stableTarget
        )
        return if (result != null) LocalMetricsViewportResult(resolution, result) else null
    }

    private fun systemServerDisplayViewportResult(
        context: RelativeViewportOwnership.OwnershipContext,
        laneDecision: ViewportLaneResolver.Decision,
    ): LocalMetricsViewportResult? {
        if (!laneDecision.allowsDisplayResult) {
            return null
        }
        val record = context.record ?: return null
        if (record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
            record.scope != ViewportSourceSnapshot.SCOPE_DISPLAY ||
            record.resultDensityDpi <= 0 || record.resultWidthDp <= 0 ||
            record.resultHeightDp <= 0
        ) {
            return null
        }
        // A display marker is authoritative only for display-shaped metrics.
        // During startup QQ can expose an inset/content object before its
        // WindowConfiguration is updated; that object must not inherit the
        // fullscreen marker merely because no active window is recorded yet.
        // The shared lane decision already proved that these exact pixels are
        // the published display rectangle. Never re-infer display ownership
        // from the mutable VirtualDisplayState here.
        val result = ViewportOverride.Result(
            record.resultWidthDp,
            record.resultHeightDp,
            record.resultSmallestWidthDp,
            record.resultDensityDpi,
        )
        return LocalMetricsViewportResult(null, result)
    }

    private fun describeVirtualDisplayResult(result: VirtualDisplayOverride.Result?): String {
        return result?.let {
            "{widthDp=${it.widthDp},heightDp=${it.heightDp},smallestWidthDp=${it.smallestWidthDp},densityDpi=${it.densityDpi},widthPx=${it.widthPx},heightPx=${it.heightPx}}"
        } ?: "none"
    }

    private fun describeResolution(resolution: ViewportTargetResolution?): String {
        return resolution?.let {
            "{reason=${it.reason},target=${it.effectiveSmallestWidthDp},record=${if (it.record != null) "yes" else "no"}}"
        } ?: "none"
    }

    private fun describeLocalMetricsResult(result: LocalMetricsViewportResult?): String {
        return result?.viewportResult?.let(ResourcesReadHooker::describeViewportResult) ?: "none"
    }

    private class LocalMetricsViewportResult(
        val resolution: ViewportTargetResolution?,
        val viewportResult: ViewportOverride.Result?
    ) {
        val densityDpi: Int = viewportResult?.densityDpi ?: 0
    }
}
