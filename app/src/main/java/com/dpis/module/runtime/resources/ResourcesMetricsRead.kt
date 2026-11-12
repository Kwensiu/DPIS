package com.dpis.module.runtime.resources


import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DensityWriteTrace
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.runtime.font.ResourcesFontScheduler
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.AppProcessDensityProjection
import com.dpis.module.viewport.DensityOverride
import com.dpis.module.viewport.RelativeViewportOwnership
import com.dpis.module.viewport.ResourcesMetricsReadReuse
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportLaneResolver
import com.dpis.module.viewport.ViewportResolvedTarget
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayReuse
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.policy.ConfigurationTransientPolicy
import com.dpis.module.viewport.window.WindowBoundsState
import kotlin.math.abs

/** DisplayMetrics writes for the Resources read hooks. */
internal object ResourcesMetricsRead {

    /**
     * Reuses the already projected font-only metrics before the generic display-metrics
     * decision runs. This keeps system-emulation reads on the existing cache owner and does not
     * introduce a second projection or alter cache invalidation rules.
     */
    @JvmStatic
    internal fun reuseCachedFontOnlyMetrics(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        config: Configuration,
        packageName: String?,
        store: DpisConfigStore?,
    ): Boolean {
        val targetFontFactor = FontScaleOverride.targetFactorForResources(store, packageName ?: "")
        val expectedFontScale = if (targetFontFactor > 0f) {
            targetFontFactor
        } else {
            if (config.fontScale > 0f) config.fontScale else 1.0f
        }
        return ResourcesMetricsReadReuse.applyCachedConfiguration(
            resourceScope,
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            expectedFontScale,
            metrics,
            System.nanoTime(),
            sourceDensityDpi = metrics.densityDpi,
            sourceDensityBits = metrics.density.toBits(),
            sourceScaledDensityBits = metrics.scaledDensity.toBits(),
            sourceWidthPx = metrics.widthPixels,
            sourceHeightPx = metrics.heightPixels,
        )
    }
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
    ) {
        var packageName = packageName
        var store = store
        packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(store, packageName)
        store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(store, packageName)
        if (metrics == null || config == null) {
            ResourcesReadHookInstaller.recordMetricsSkip(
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
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "transient_configuration",
                "source=ResourcesRead(getDisplayMetrics), reason=transient_configuration",
            )
            return
        }
        if (!viewportHandlingEnabled) {
            applyFontOnly(
                resourceScope,
                metrics,
                config,
                packageName,
                store,
                metricsTargetFontOverrideEnabled,
            )
            return
        }
        val ownershipContext = if (viewportHandlingEnabled) {
            RelativeViewportOwnership.resolveContext(store, packageName, policy)
        } else {
            RelativeViewportOwnership.OwnershipContext(null)
        }
        val laneDecision = if (viewportHandlingEnabled) {
            ViewportLaneResolver.resolve(
                packageName,
                config,
                metrics,
                ownershipContext.record,
            )
        } else {
            ViewportLaneResolver.Decision(
                ViewportLaneResolver.Lane.UNKNOWN,
                markerDisplayPixelsMatch = false,
                reason = "viewport_disabled",
            )
        }
        val runtimeViewport = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport
        if (viewportHandlingEnabled &&
            laneDecision.allowsDisplayResult &&
            RelativeViewportOwnership.shouldDefer(ownershipContext, packageName, config)
        ) {
            ResourcesReadHookInstaller.recordMetricsSkip(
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
        if (viewportHandlingEnabled &&
            mayProbeSystemServerOwnership &&
            RelativeViewportOwnership.metricsCarryRelativeResult(
                ownershipContext,
                metrics.densityDpi,
                metrics.widthPixels,
                metrics.heightPixels,
            )
        ) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "system_server_owns_relative_viewport",
                "source=ResourcesRead(getDisplayMetrics), reason=system_server_owns_relative_viewport",
            )
            return
        }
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
            )
        ) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "reused_stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=reused_configuration_metrics",
            )
            return
        }
        var targetDensityDpi = if (config.densityDpi > 0) config.densityDpi else metrics.densityDpi
        var densitySource = if (config.densityDpi > 0) "configuration" else "metrics"
        if (targetDensityDpi <= 0) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName, "invalid_target_density",
                "source=ResourcesRead(getDisplayMetrics), reason=invalid_target_density"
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
        val observedWindowBounds = if (windowScoped)
            WindowBoundsState.currentWindowBounds(packageName)
        else
            null
        val metricsMatchObservedWindow = observedWindowBounds == null
                || metrics.widthPixels == observedWindowBounds.width
                && metrics.heightPixels == observedWindowBounds.height
        if (metricsMatchObservedWindow && reuseResolvedMetrics(
                resourceScope,
                packageName,
                metrics
            )
        ) {
            return
        }
        var targetDensity = DensityOverride.densityFromDpi(targetDensityDpi)
        val targetFontFactor = FontScaleOverride.targetFactorForResources(store, packageName)
        val display = VirtualDisplayState.get()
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
        val fontScale = resolveMetricsFontScale(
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
        // A display-scoped system_server marker is already the authoritative
        // viewport result. Re-resolving the target from properties for every
        // font-driven metrics callback only repeats reflection and ownership
        // work; window/inset callbacks still use the local resolver because
        // their geometry can differ from the published display result.
        val localViewportResult = if (!effectiveWindowScoped) {
            systemServerDisplayViewportResult(
                ownershipContext,
                packageName,
                originalWidthPixels,
                originalHeightPixels,
                laneDecision,
            )
                ?: resolveLocalMetricsViewportResult(config, packageName, store, false)
        } else {
            resolveLocalMetricsViewportResult(config, packageName, store, true)
        }
        if (localViewportResult != null && localViewportResult.densityDpi > 0) {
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
        if (applied != null && applied.densityDpi > 0) {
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
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=stable_metrics"
            )
        }
        rememberResolvedMetrics(
            resourceScope,
            metrics,
            originalDensityDpi,
            originalDensity,
            originalScaledDensity,
            originalWidthPixels,
            originalHeightPixels,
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

    /**
     * Font-only resources reads have no viewport ownership to resolve. Keep
     * this path independent from marker, lane, window, and viewport caches.
     */
    private fun applyFontOnly(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        config: Configuration,
        packageName: String?,
        store: DpisConfigStore?,
        metricsTargetFontOverrideEnabled: Boolean,
    ) {
        val targetDensityDpi = if (config.densityDpi > 0) config.densityDpi else metrics.densityDpi
        if (targetDensityDpi <= 0) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "invalid_target_density",
                "source=ResourcesRead(getDisplayMetrics), reason=invalid_target_density",
            )
            return
        }
        val originalDensityDpi = metrics.densityDpi
        val originalDensity = metrics.density
        val originalScaledDensity = metrics.scaledDensity
        val originalWidthPixels = metrics.widthPixels
        val originalHeightPixels = metrics.heightPixels
        val targetFontFactor = FontScaleOverride.targetFactorForResources(store, packageName ?: "")
        // When font is off (targetFactor=0), skip font-only metrics entirely.
        // This function should not be called when font is disabled, but add an explicit
        // gate to prevent unnecessary font.metrics.write events (QQ diagnostic 20261113).
        if (targetFontFactor <= 0f) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "font_off",
                "source=ResourcesRead(getDisplayMetrics), reason=font_off",
            )
            return
        }
        val expectedFontScale = if (metricsTargetFontOverrideEnabled && targetFontFactor > 0f) {
            targetFontFactor
        } else {
            if (config.fontScale > 0f) config.fontScale else 1.0f
        }
        if (ResourcesMetricsReadReuse.applyCachedConfiguration(
                resourceScope,
                config.screenWidthDp,
                config.screenHeightDp,
                config.smallestScreenWidthDp,
                expectedFontScale,
                metrics,
                System.nanoTime(),
                sourceDensityDpi = originalDensityDpi,
                sourceDensityBits = originalDensity.toBits(),
                sourceScaledDensityBits = originalScaledDensity.toBits(),
                sourceWidthPx = originalWidthPixels,
                sourceHeightPx = originalHeightPixels,
            )
        ) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "reused_stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=reused_font_only_metrics",
            )
            return
        }
        // Skip font scheduler observe when targetFactor is zero (already checked above, but
        // keep the observe path consistent with the main apply path).
        if (!metricsTargetFontOverrideEnabled && targetFontFactor > 0f) {
            ResourcesFontScheduler.observeResourcesFontScale(
                resourceScope,
                packageName,
                if (config.fontScale > 0f) config.fontScale else 1.0f,
                targetFontFactor,
            )
        }
        val fontScale = resolveMetricsFontScale(
            resourceScope,
            packageName,
            if (config.fontScale > 0f) config.fontScale else 1.0f,
            targetFontFactor,
            metricsTargetFontOverrideEnabled,
        )
        val targetDensity = DensityOverride.densityFromDpi(targetDensityDpi)
        val targetScaledDensity = DensityOverride.scaledDensityFrom(targetDensityDpi, fontScale)
        val metricsChanged = originalDensityDpi != targetDensityDpi ||
            abs(originalDensity - targetDensity) > FontScaleOverride.EPSILON ||
            abs(originalScaledDensity - targetScaledDensity) > FontScaleOverride.EPSILON
        if (metricsChanged) {
            recordMetricsProbe(
                packageName,
                resourceScope,
                originalDensityDpi,
                originalDensity,
                originalScaledDensity,
                targetDensityDpi,
                targetDensity,
                targetScaledDensity,
            )
            DensityWriteTrace.instant(
                "font_only",
                targetDensityDpi,
                "from=${originalDensityDpi}",
            )
            metrics.densityDpi = targetDensityDpi
            metrics.density = targetDensity
            metrics.scaledDensity = targetScaledDensity
        }
        logFontMetricsIfChanged(
            metricsChanged,
            packageName,
            if (config.densityDpi > 0) "configuration" else "metrics",
            config,
            originalDensityDpi,
            originalDensity,
            originalScaledDensity,
            originalWidthPixels,
            originalHeightPixels,
            metrics,
        )
        if (!metricsChanged) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=stable_metrics",
            )
        }
        rememberResolvedMetrics(
            resourceScope,
            metrics,
            originalDensityDpi,
            originalDensity,
            originalScaledDensity,
            originalWidthPixels,
            originalHeightPixels,
        )
    }

    private fun resolveMetricsFontScale(
        resourceScope: Any?,
        packageName: String?,
        observedFontScale: Float,
        targetFontFactor: Float,
        metricsTargetFontOverrideEnabled: Boolean
    ): Float {
        if (metricsTargetFontOverrideEnabled && targetFontFactor > 0f) {
            return targetFontFactor
        }
        return ResourcesFontScheduler.maybeSuppressMetricsFontScale(
            resourceScope,
            packageName,
            observedFontScale,
            targetFontFactor
        )
    }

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
        val detail = ("source=ResourcesRead(getDisplayMetrics)"
                + ", densitySource=" + densitySource
                + ", densityDpi=" + originalDensityDpi + "->" + metrics.densityDpi
                + ", density=" + originalDensity + "->" + metrics.density
                + ", scaledDensity=" + originalScaledDensity + "->" + metrics.scaledDensity
                + ", widthPx=" + originalWidthPixels + "->" + metrics.widthPixels
                + ", heightPx=" + originalHeightPixels + "->" + metrics.heightPixels)
        if (ResourcesReadHookInstaller.logIfChanged(
                packageName + ":ResourcesRead(getDisplayMetrics)",
                ("DPIS_VIEWPORT ResourcesRead(getDisplayMetrics) override: package=" + packageName
                        + ", densitySource=" + densitySource
                        + ", resolution=" + describeResolution(
                    if (localViewportResult != null) localViewportResult.resolution else null
                )
                        + ", config=" + ResourcesReadHookInstaller.describeConfiguration(config)
                        + ", localTarget=" + describeLocalMetricsResult(localViewportResult)
                        + ", virtualDisplay=" + describeVirtualDisplayResult(applied)
                        + ", densityDpi "
                        + originalDensityDpi + " -> " + metrics.densityDpi
                        + ", density " + originalDensity + " -> " + metrics.density
                        + ", scaledDensity " + originalScaledDensity + " -> "
                        + metrics.scaledDensity
                        + ", widthPx " + originalWidthPixels + " -> " + metrics.widthPixels
                        + ", heightPx " + originalHeightPixels + " -> " + metrics.heightPixels)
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

    private fun reuseResolvedMetrics(
        resourceScope: Any?,
        packageName: String?,
        metrics: DisplayMetrics,
    ): Boolean {
        if (!ResourcesMetricsReadReuse.matchesDisplayMetrics(
                resourceScope,
                metrics.densityDpi,
                metrics.density.toBits(),
                metrics.scaledDensity.toBits(),
                metrics.widthPixels,
                metrics.heightPixels,
                System.nanoTime(),
            )
        ) {
            return false
        }
        ResourcesReadHookInstaller.recordMetricsSkip(
            packageName,
            "reused_stable_metrics",
            "source=ResourcesRead(getDisplayMetrics), reason=reused_stable_metrics",
        )
        return true
    }

    private fun rememberResolvedMetrics(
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

    private fun logFontMetricsIfChanged(
        metricsChanged: Boolean,
        packageName: String?,
        densitySource: String?,
        config: Configuration?,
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
        ResourcesReadHookInstaller.logIfChanged(
            packageName + ":ResourcesRead(getDisplayMetrics):font-only",
            ("DPIS_FONT ResourcesRead(getDisplayMetrics) override: package=" + packageName
                    + ", densitySource=" + densitySource
                    + ", config=" + ResourcesReadHookInstaller.describeConfiguration(config)
                    + ", densityDpi "
                    + originalDensityDpi + " -> " + metrics.densityDpi
                    + ", density " + originalDensity + " -> " + metrics.density
                    + ", scaledDensity " + originalScaledDensity + " -> "
                    + metrics.scaledDensity
                    + ", widthPx " + originalWidthPixels + " -> " + metrics.widthPixels
                    + ", heightPx " + originalHeightPixels + " -> " + metrics.heightPixels)
        )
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
        if (resolution == null || !resolution.isAppProcessBorrowTarget) {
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
                stableTarget
            )
            if (result != null) {
                return LocalMetricsViewportResult(resolution, result)
            }
        }
        val deriveAsDisplay = windowScoped && stableTarget == null
        val result = ViewportOverride.derive(
            config,
            resolution.effectiveSmallestWidthDp,
            if (deriveAsDisplay) false else windowScoped,
            stableTarget
        )
        return if (result != null) LocalMetricsViewportResult(resolution, result) else null
    }

    private fun systemServerDisplayViewportResult(
        context: RelativeViewportOwnership.OwnershipContext,
        packageName: String?,
        widthPixels: Int,
        heightPixels: Int,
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
        if (result == null) {
            return "none"
        }
        return ("{widthDp=" + result.widthDp
                + ",heightDp=" + result.heightDp
                + ",smallestWidthDp=" + result.smallestWidthDp
                + ",densityDpi=" + result.densityDpi
                + ",widthPx=" + result.widthPx
                + ",heightPx=" + result.heightPx + "}")
    }

    private fun describeResolution(resolution: ViewportTargetResolution?): String {
        if (resolution == null) {
            return "none"
        }
        return ("{reason=" + resolution.reason
                + ",target=" + resolution.effectiveSmallestWidthDp
                + ",record=" + (if (resolution.record != null) "yes" else "no") + "}")
    }

    /**
     * Records which three-field state DPIS was about to overwrite and what it wrote.
     *
     * The capturing question is whether a density that the incoming configuration does not
     * describe ever reaches this route. That cannot be answered by logging only DPIS's own
     * target, so the pre-write values are part of the counter key. See the font-only
     * `applyFontOnly` path: DPIS derives its target from `config.densityDpi` alone and is
     * therefore a one-directional writer.
     */
    private fun recordMetricsProbe(
        packageName: String?,
        resourceScope: Any?,
        originalDensityDpi: Int,
        originalDensity: Float,
        originalScaledDensity: Float,
        targetDensityDpi: Int,
        targetDensity: Float,
        targetScaledDensity: Float,
    ) {
        val scope = Integer.toHexString(System.identityHashCode(resourceScope))
        val state = "from=${originalDensityDpi}/${originalDensity}/${originalScaledDensity}" +
            ",to=${targetDensityDpi}/${targetDensity}/${targetScaledDensity}"
        RuntimeHotPathEvents.countRouteOnce(
            METRICS_PROBE_ROUTE,
            "$originalDensityDpi->$targetDensityDpi",
            "$packageName|$scope|$state",
            "package=$packageName, scope=$scope, $state",
        )
    }

    private fun describeLocalMetricsResult(result: LocalMetricsViewportResult?): String {
        if (result == null || result.viewportResult == null) {
            return "none"
        }
        return ResourcesReadHookInstaller.describeViewportResult(result.viewportResult)
    }

    private class LocalMetricsViewportResult(
        val resolution: ViewportTargetResolution?,
        val viewportResult: ViewportOverride.Result?
    ) {
        val densityDpi: Int

        init {
            this.densityDpi = if (viewportResult != null) viewportResult.densityDpi else 0
        }
    }

    private const val METRICS_PROBE_ROUTE = "font.metrics.write"
}
