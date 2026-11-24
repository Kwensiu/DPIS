package com.dpis.module.runtime.resources


import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DensityWriteTrace
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.runtime.font.ResourcesFontScheduler
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.AppProcessDensityProjection
import com.dpis.module.viewport.ViewportConfigurationScope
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
        viewportScope: String? = null,
    ) {
        /**
         * Looks up the settled target before entering the Resources read resolver.
         *
         * WHAT IT IS FOR. A generation-stable projection can serve display reads without
         * repeating ownership, marker, lane, and baseline resolution on every getter call.
         *
         * WHY IT IS ONLY A CANDIDATE. The slot stores a target, not callback authority. The
         * viewport gate, store, and resolved DISPLAY/WINDOW/UNKNOWN scope below decide whether
         * this particular metrics object may consume it; font scaling is then resolved on the
         * same read path.
         *
         * WHEN TO OVERTURN. Replace this lookup and its compatibility scope checks when every
         * caller supplies one immutable owner/scope context that includes the settled result.
         */
        val fastPath = if (metrics == null) {
            null
        } else {
            AppProcessDensityProjection.settledTargetFor(
                packageName,
                ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
            )
        }
        /**
         * The density this process has already published, or null when nothing is published.
         *
         * WHAT IT IS FOR. This is the last check before a read returns, and it exists
         * because a callback earlier in the same process can replace or mutate the stored
         * metrics after the projection wrote it. On 2026-11-18 a compat capture showed the
         * stored density at 2.73375 — exactly `1080/400 x 1.0125`, the value QQ derives
         * from its own 400dp design width — while every projection and every post-call
         * re-assert had written 404. The read therefore returned a density this process
         * had not published.
         *
         * WHY IT IS A COMPARISON AND NOT A RESOLUTION. `compat` is defined as an
         * app-process read-time rewrite, so correcting the value here is its contract
         * rather than an extra layer. The check costs one map lookup and a few field
         * comparisons, and it never resolves ownership, marker or lane work.
         *
         * WHEN TO OVERTURN. When no callback can change the stored metrics between the
         * projection and the read, this block becomes dead and should be deleted with the
         * read route itself.
         */
        /**
         * Whether the published display density may be enforced on this callback.
         *
         * WHAT IT IS FOR. The enforcement below must stay off for two callbacks that
         * legitimately carry a different density: a font-only route, which projects
         * scaledDensity without any viewport, and a window-scoped configuration, whose
         * rectangle belongs to one window and must not inherit the display result.
         *
         * WHY BOTH CONDITIONS. Applying the display density to a font-only callback
         * replaces a value nobody asked DPIS to change; applying it to a window-scoped one
         * propagates a display result into an unrelated window, which is the invariant
         * `ViewportConfigurationScope` exists to protect. Both were observed as test
         * failures on 2026-11-18 before this guard was added.
         *
         * WHY THE STORE IS PART OF IT. Without a configuration store there is no DPIS
         * viewport target for this package, so there is nothing to enforce; a caller that
         * only wants the framework value keeps it.
         *
         * WHEN TO OVERTURN. When font and viewport stop sharing this callback, the
         * font-only half of the guard becomes unnecessary; the window half stays until the
         * display and window scopes stop sharing one metrics object.
         */
        val publishedRecord = if (metrics == null) {
            null
        } else {
            VirtualDisplayState.getForPackage(packageName) ?: VirtualDisplayState.get()
        }
        /**
         * Allows the settled display density only when this read owns display metrics.
         *
         * WHAT IT IS FOR. The Resources hook supplies an explicit DISPLAY/WINDOW/UNKNOWN
         * scope when available. A settled generation value is display output, so it must not
         * replace a window rectangle or a callback whose scope is unknown. Older callers with
         * no scope evidence may use it only when their configuration matches the published
         * display result.
         *
         * WHY IT ALSO CHECKS THE ROUTE GATES. A settled value can outlive the callback that
         * created it. `viewportHandlingEnabled` and `store` establish that this invocation is
         * still authorized to enforce a configured target; scope alone is not authorization.
         *
         * WHEN TO OVERTURN. When every caller supplies a frozen route context that already
         * includes feature enablement and resolved scope, replace these compatibility gates
         * with that single immutable decision.
         */
        val displayScopeMatches = when (viewportScope) {
            ViewportSourceSnapshot.SCOPE_DISPLAY -> true
            ViewportSourceSnapshot.SCOPE_WINDOW,
            ViewportSourceSnapshot.SCOPE_UNKNOWN -> false
            else -> publishedRecord != null &&
                (config == null || config.smallestScreenWidthDp == publishedRecord.smallestWidthDp)
        }
        val enforcementAllowed = viewportHandlingEnabled && store != null && displayScopeMatches &&
            (fastPath != null || publishedRecord != null)
        val enforcedDensityDpi = if (!enforcementAllowed) {
            null
        } else {
            (fastPath?.densityDpi ?: publishedRecord?.densityDpi)?.takeIf { it > 0 }
        }
        if (enforcementAllowed && viewportScope == ViewportSourceSnapshot.SCOPE_DISPLAY) {
            val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
            AppProcessDensityProjection.recordSettledDisplayDensity(
                packageName,
                generation,
                enforcedDensityDpi ?: 0,
                viewportScope,
            )
        }
        if (enforcedDensityDpi != null && metrics != null) {
            applySettledMetrics(
                resourceScope,
                metrics,
                config,
                packageName,
                store,
                enforcedDensityDpi,
                publishedRecord?.takeIf { record ->
                    fastPath == null || (
                        record.widthDp == fastPath.widthDp &&
                            record.heightDp == fastPath.heightDp &&
                            record.smallestWidthDp == fastPath.smallestWidthDp &&
                            record.densityDpi == fastPath.densityDpi
                        )
                },
                preserveOwnPixels = windowScoped,
                metricsTargetFontOverrideEnabled,
                compatRead = AppProcessDensityProjection.isCompatRoute(store, packageName, policy),
            )
            return
        }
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
        /**
         * Register the source baseline from the first usable callback.
         *
         * The hook installer runs before the process configuration exists, so reading
         * `Resources.getSystem()` there yields an empty configuration (width 0, density
         * 640) and the baseline is silently discarded. This callback is the first place
         * that carries a real configuration and metrics, which is what the baseline
         * needs to describe the untouched source.
         */
        registerBaselineIfAbsent(packageName, store, policy, config, metrics)
        /**
         * Apply the projection this generation already settled on.
         *
         * `ResourcesImpl` resolves the target once per generation from the system marker.
         * This callback runs dozens of times per session, so it reads that settled value
         * instead of repeating ownership, marker and lane resolution: the repetition is
         * what the 2026-11-13 jank capture measured. When nothing is settled the metrics
         * are left untouched; guessing here would reintroduce the cross-write.
         */
        val settledGeneration = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        val settled = AppProcessDensityProjection.settledTargetFor(packageName, settledGeneration)
        if (settled != null && enforcementAllowed) {
            val settledPixels = publishedRecord?.takeIf { record ->
                record.widthDp == settled.widthDp &&
                    record.heightDp == settled.heightDp &&
                    record.smallestWidthDp == settled.smallestWidthDp &&
                    record.densityDpi == settled.densityDpi
            }
            applySettledMetrics(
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
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                skipReason,
                "source=ResourcesRead(getDisplayMetrics), reason=" + skipReason +
                    ", generation=" + settledGeneration +
                    ", scope=" + (viewportScope ?: "unresolved") +
                    ", windowScoped=" + windowScoped,
            )
            // The font projection keeps its own full path; only the viewport resolver is
            // skipped, because this generation settled on nothing to project.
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
        if (!viewportHandlingEnabled) {
            /**
             * Only a route without viewport work enters the font-only projection.
             *
             * This used to be the only gate, so a system-mode viewport route (whose read
             * side was disabled to avoid repeated ownership resolution) fell into
             * `applyFontOnly`, which returns immediately when the font target factor is
             * zero. That left `getDisplayMetrics` unscaled in the system mode: the
             * configuration was projected but the layout never saw it.
             */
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
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(ownershipContext, packageName, config)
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
        /**
         * The configuration already carries a projected density, so this callback has
         * nothing left to project. Writing again would either repeat the same scale on
         * an already-scaled value or, when the pixel check above did not match, apply a
         * second scale that the app never published.
         */
        if (configurationAlreadyProjected && metrics.densityDpi == config.densityDpi) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "already_projected_configuration",
                "source=ResourcesRead(getDisplayMetrics), reason=already_projected_configuration",
            )
            rememberResolvedMetrics(resourceScope, metrics)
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
     * Applies an authorized settled DISPLAY result without resolving it again.
     *
     * WHAT IT IS FOR. Both the first hash fast path and a result published during this callback
     * use the same density, font-suppression, and read-diagnostic behavior. Display pixels are
     * copied only when the metrics do not belong to a borrowed window.
     *
     * WHY IT KEEPS FONT WORK. Resources metrics may carry Compose-suppressed scaledDensity or
     * a configured font target independently of viewport ownership. The same observed font-scale
     * resolver preserves that scheduler decision while pinning density to the settled target.
     *
     * WHEN TO OVERTURN. When font projection no longer shares Resources metrics reads, remove
     * this delegation and let the separate font route own its fields.
     */
    private fun applySettledMetrics(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        densityDpi: Int,
        displayResult: VirtualDisplayOverride.Result?,
        preserveOwnPixels: Boolean,
        metricsTargetFontOverrideEnabled: Boolean,
        compatRead: Boolean,
    ) {
        if (densityDpi <= 0) return
        val densityBefore = metrics.densityDpi
        val density = DensityOverride.densityFromDpi(densityDpi)
        val viewportChanged = densityBefore != densityDpi ||
            metrics.density != density
        if (!preserveOwnPixels && displayResult != null &&
            displayResult.widthPx > 0 && displayResult.heightPx > 0
        ) {
            metrics.widthPixels = displayResult.widthPx
            metrics.heightPixels = displayResult.heightPx
        }
        val targetFontFactor = FontScaleOverride.targetFactorForResources(
            store, packageName ?: "",
        )
        val observedFontScale = if (config != null && config.fontScale > 0f) {
            config.fontScale
        } else {
            1f
        }
        if (!metricsTargetFontOverrideEnabled && targetFontFactor > 0f) {
            ResourcesFontScheduler.observeResourcesFontScale(
                resourceScope,
                packageName,
                observedFontScale,
                targetFontFactor,
            )
        }
        val fontScale = resolveMetricsFontScale(
            resourceScope,
            packageName,
            observedFontScale,
            targetFontFactor,
            metricsTargetFontOverrideEnabled,
        )
        metrics.densityDpi = densityDpi
        metrics.density = density
        metrics.scaledDensity = density * fontScale
        if (viewportChanged) {
            DensityOverride.alignProcessBitmapDensity(densityDpi)
            if (RuntimeTransport.isCaptureActive) {
                RuntimeHotPathEvents.countRoute(
                    "viewport.read_assert",
                    "from=" + densityBefore + "_to=" + densityDpi,
                )
            }
        } else {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "settled_generation_target",
                "source=ResourcesRead(getDisplayMetrics), reason=settled_generation_target",
            )
        }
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
        /**
         * Skips unrelated font work but keeps an established per-Resources suppression.
         *
         * WHAT IT IS FOR. A settled viewport callback can still enter this function to preserve
         * font metrics, and an observed Compose conflict can remain active after the config
         * store no longer exposes a target factor.
         *
         * WHY THIS TESTS BOTH SOURCES. A configured factor starts or updates the font route;
         * without one, only suppression bound to this exact Resources object may justify a write.
         * Package-only suppression is intentionally not enough to mutate an unrelated object.
         *
         * WHEN TO OVERTURN. Remove the suppression exception if font conflicts stop sharing this
         * callback or the scheduler no longer stores per-Resources suppression state.
         */
        if (targetFontFactor <= 0f &&
            !ResourcesFontScheduler.hasActiveMetricsSuppression(resourceScope, packageName)
        ) {
            ResourcesReadHookInstaller.recordMetricsSkip(
                packageName,
                "font_off",
                "source=ResourcesRead(getDisplayMetrics), reason=font_off" +
                    ", caller=" + Throwable().stackTrace
                        .drop(1).take(4).joinToString("<-") { it.methodName + "@" + it.className.substringAfterLast('.') },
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

    /**
     * Records the untouched source once, from a callback that has real values.
     *
     * Skips when a baseline already exists for this package so a later, already
     * projected configuration cannot overwrite the original source.
     */
    private fun registerBaselineIfAbsent(
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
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
