package com.dpis.module.runtime.resources


import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.BuildConfig
import com.dpis.module.diagnostics.DensityWriteTrace
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeEvents
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.probe.RuntimeHotPathEvidenceSampler
import com.dpis.module.runtime.webapk.WebApkCarrierResolver
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.AppProcessDensityProjection
import com.dpis.module.viewport.DensityOverride
import com.dpis.module.viewport.RelativeViewportOwnership
import com.dpis.module.viewport.runtime.ConfigurationDensityPolicy
import com.dpis.module.viewport.runtime.MetricsDensityPolicy
import com.dpis.module.viewport.runtime.MetricsPixelPolicy
import com.dpis.module.viewport.runtime.ResourceProjectionRegistry
import com.dpis.module.viewport.runtime.ResourceProjectionScope
import com.dpis.module.viewport.runtime.ScopeEpisodeState
import com.dpis.module.viewport.runtime.ResourceProjectionTarget
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.diagnostics.ViewportRuntimeAudit
import com.dpis.module.viewport.ViewportDebugReporter
import com.dpis.module.viewport.ViewportModePolicy
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportResolvedTarget
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeMarkerProbe
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayPlan
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.policy.ConfigurationTransientPolicy
import android.graphics.Rect
import com.dpis.module.viewport.window.WindowBoundsState
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

object ResourcesImplOverrideEngine {
    private val LAST_MESSAGES = ConcurrentHashMap<String, String>()
    private val GATE_MARKERS = ConcurrentHashMap.newKeySet<String>()
    private val HOTPATH_SAMPLER = RuntimeHotPathEvidenceSampler()

    init {
        emitGateMarker(
            null,
            "loaded",
            "buildId=${BuildConfig.DPIS_BUILD_ID},gateVersion=2",
        )
    }

    /**
     * Legacy call shape: `compat` resolves its own target width from the source
     * minimum width. The installed modern hook uses [applyProduction] instead.
     */
    fun apply(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = null,
        viewportHandlingEnabled: Boolean = true,
        resourceScope: Any? = null,
    ) {
        applyDensityOverride(
            packageName,
            config,
            metrics,
            store,
            policy,
            null,
            viewportHandlingEnabled,
            resourceScope,
            deriveCompatTargetLocally = true,
        )
    }

    /**
     * The installed `ResourcesImpl.updateConfiguration` hook. This is the only
     * production entry: the hook calls it directly with `chain.thisObject` as
     * [resourceScope], and it takes the target from the resolved record instead of
     * re-deriving a compatible width.
     */
    fun applyProduction(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = null,
        viewportHandlingEnabled: Boolean = true,
        resourceScope: Any? = null,
    ) {
        applyDensityOverride(
            packageName, config, metrics, store, policy, null,
            viewportHandlingEnabled, resourceScope, deriveCompatTargetLocally = false,
        )
    }

    fun applyForTest(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        windowScoped: Boolean,
        viewportHandlingEnabled: Boolean = true,
        resourceScope: Any? = null,
    ) {
        applyDensityOverride(
            packageName,
            config,
            metrics,
            store,
            null,
            windowScoped,
            viewportHandlingEnabled,
            resourceScope,
            deriveCompatTargetLocally = true,
        )
    }

    private fun applyDensityOverride(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        windowScopedOverride: Boolean?,
        viewportHandlingEnabled: Boolean,
        resourceScope: Any?,
        deriveCompatTargetLocally: Boolean,
    ) {
        var packageName = packageName
        var store = store
        packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(store, packageName)
        store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(store, packageName)
        if (config == null) {
            logIfChanged(packageName + ":skip") { "ResourcesImpl skip: config is null" }
            return
        }
        ResourcesLifecycleEvidence.record(
            packageName,
            "ResourcesImpl",
            resourceScope,
            config,
            metrics,
        )
        if (ConfigurationTransientPolicy.isTransient(config)) {
            logIfChanged(packageName + ":transient") {
                "ResourcesImpl skip: reason=transient_configuration, widthDp=" +
                    config.screenWidthDp + ", heightDp=" + config.screenHeightDp +
                    ", densityDpi=" + config.densityDpi
            }
            return
        }
        val viewportDisabled = !viewportHandlingEnabled
        val runtimeViewport = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport
        val fontScale = FontScaleOverride.resolveForResources(store, packageName, config.fontScale)
        val fontScaleApplied = FontScaleOverride.applyToConfiguration(config, fontScale)
        val owner = runtimeViewport?.owner ?: RuntimeOwner.UNRESOLVED
        val runtimeOwnsViewport = owner == RuntimeOwner.SYSTEM_SERVER
        /**
         * Whether this callback can skip deriving and only top up the metrics.
         *
         * WHAT IT IS FOR. A configuration that already shows the resolved dp values does
         * not need another derivation. The top-up path below still writes
         * `ResourcesImpl.mMetrics`, because the metrics and the configuration are
         * separate objects and the application reads the metrics. On 2026-11-18 this
         * branch handled 118 of 139 QQ callbacks in one capture, while the derive path
         * handled 21.
         *
         * WHY COMPAT IS FORCED TO DERIVE. The process snapshot is the frozen owner for a
         * compat callback. Re-reading the mutable store or marker there could hand
         * ownership away mid-episode, so compat never consults the comparison and always
         * derives from its own baseline.
         *
         * WHEN TO OVERTURN. When a single projection at resource creation is proven to
         * cover every callback on device, both this branch and the derive path collapse
         * into one, and the choice disappears.
         */
        val configurationAlreadyCarriesTarget = if (
            runtimeViewport?.owner == RuntimeOwner.APP_PROCESS &&
            runtimeViewport.mode == ViewportApplyMode.COMPAT
        ) {
            false
        } else {
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(store, packageName, policy, config)
        }
        val systemServerOwnsThisConfiguration =
            runtimeOwnsViewport && configurationAlreadyCarriesTarget
        if (viewportDisabled || systemServerOwnsThisConfiguration) {
            RuntimeHotPathEvents.countRoute("viewport.gate", "early_return")
            // A disabled viewport route takes precedence when both conditions are true.
            if (viewportDisabled) {
                RuntimeHotPathEvents.countRoute(
                    "viewport.gate",
                    "early_return_viewport_disabled",
                )
            } else if (owner == RuntimeOwner.SYSTEM_SERVER) {
                RuntimeHotPathEvents.countRoute(
                    "viewport.gate",
                    "early_return_owner_system_server",
                )
            } else {
                RuntimeHotPathEvents.countRoute(
                    "viewport.gate",
                    "early_return_owner_unknown",
                )
            }
            /**
             * The configuration already carries the published result, so this callback
             * does not re-project it. The stored metrics still have to agree with the
             * configuration: `updateConfiguration` receives a scratch `DisplayMetrics`, so
             * reaching only that argument leaves `Resources.getDisplayMetrics()` reporting
             * the physical density while the configuration reports the projection.
             *
             * On device this branch handled 65 of 68 QQ calls: the configuration read
             * `404` on 66 of them and the density never reached a reader.
             */
            val deferredDensityDpi = if (config.densityDpi > 0) {
                config.densityDpi
            } else {
                metrics?.densityDpi ?: 0
            }
            RuntimeHotPathEvents.countBranch(
                "viewport.stored_metrics",
                ResourcesImplStoredMetrics.apply(
                    resourceScope,
                    deferredDensityDpi,
                    config.fontScale,
                ),
                "applied=true_path=deferred",
                "applied=false_path=deferred",
            )
            applyScaledDensityIfChanged(metrics, config)
            return
        }
        RuntimeHotPathEvents.countRoute("viewport.gate", "passed_gate")
        val passedOwnerPath = when (owner) {
            RuntimeOwner.APP_PROCESS -> "passed_gate_owner_app_process"
            RuntimeOwner.SYSTEM_SERVER -> "passed_gate_owner_system_server"
            else -> "passed_gate_owner_unknown"
        }
        RuntimeHotPathEvents.countRoute("viewport.gate", passedOwnerPath)
        if (!ViewportConfigurationScope.isValidDisplayConfiguration(config)) {
            logIfChanged(packageName + ":invalid-config") {
                "ResourcesImpl viewport skip: invalid display configuration, " +
                    "widthDp=${config.screenWidthDp}, heightDp=${config.screenHeightDp}, " +
                    "smallestWidthDp=${config.smallestScreenWidthDp}, densityDpi=${config.densityDpi}, " +
                    "fontScale=${config.fontScale}"
            }
            return
        }
        val originalWidthDp = config.screenWidthDp
        val originalHeightDp = config.screenHeightDp
        val originalSmallestWidthDp = config.smallestScreenWidthDp
        val originalDensityDpi = config.densityDpi
        val originalWidthPixels = metrics?.widthPixels ?: -1
        val originalHeightPixels = metrics?.heightPixels ?: -1
        /**
         * Classify the source with the window bounds the process already recorded.
         *
         * `windowScoped` below is derived from this very configuration, so it
         * cannot be used here without circularity. `currentWindowBounds` is
         * recorded from real window callbacks, which is exactly the second
         * evidence source the scope resolver expects.
         */
        val recordedWindowBounds = WindowBoundsState.currentWindowBounds(packageName)
        val source = ViewportSourceSnapshot.fromConfiguration(
            ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL, config, metrics,
            recordedWindowBounds?.let { Rect(0, 0, it.width, it.height) },
        )
        val resolution =
            TargetViewportWidthResolver.resolve(store, packageName, source)
        val systemDisplayRecord = if (owner == RuntimeOwner.SYSTEM_SERVER) {
            resolution.record?.takeIf {
                it.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
                    it.displayScoped()
            } ?: VirtualDisplayState.findDisplayRecordForTarget(
                packageName, runtimeViewport?.targetSpec ?: store?.getTargetViewportSpec(packageName), includeSystemServer = true,
            )
        } else {
            null
        }
        val consumingSystemRecord = systemDisplayRecord != null
        val frozenOrResolvedCompatRoute = runtimeViewport?.let {
            it.owner == RuntimeOwner.APP_PROCESS && it.mode == ViewportApplyMode.COMPAT
        } ?: (ViewportModePolicy.resolve(store, packageName) == ViewportApplyMode.COMPAT)
        val localCompatTargetWidth = if (deriveCompatTargetLocally &&
            frozenOrResolvedCompatRoute &&
            source?.validForTargetResolution() == true
        ) {
            val spec = runtimeViewport?.targetSpec ?: store?.getTargetViewportSpec(packageName)
            if (spec?.isRelativeScale == true) {
                (source!!.smallestWidthDp * spec.scaleMilliPercent() / 100000f).roundToInt()
            } else {
                spec?.absoluteWidthDp()
            }
        } else {
            null
        }
        val targetViewportWidth = if (resolution.hasTarget())
            resolution.effectiveSmallestWidthDp
        else
            localCompatTargetWidth ?: systemDisplayRecord?.effectiveSmallestWidthDp
        if (targetViewportWidth != null && resolution.spec.isEnabled) {
            ViewportRuntimeMarkerProbe.observeAppProcessProbe(
                packageName, resolution.spec, "ResourcesImpl"
            )
            ViewportRuntimeMarkerProbe.observeAppProcessConfiguration(
                packageName,
                resolution.spec,
                "ResourcesImpl",
                config,
                originalWidthPixels,
                originalHeightPixels,
            )
        }
        var windowScoped = if (windowScopedOverride != null) {
            windowScopedOverride
        } else {
            ViewportConfigurationScope.isWindowScoped(config)
                    || WindowBoundsState.hasActiveWindow(packageName)
                    || WindowBoundsState.matchesWindowConfiguration(packageName, config)
        }
        val ownPixelsMatchDisplay = metrics != null &&
                WindowBoundsState.matchesDisplayPixels(metrics.widthPixels, metrics.heightPixels)
        if (ownPixelsMatchDisplay) {
            windowScoped = false
        }

        if (!windowScoped && differsFromPublishedDisplay(packageName, config, resolution, metrics)) {
            windowScoped = true
        }
        ViewportRuntimeAudit.observeScope(
            packageName,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
            if (windowScoped) ViewportRuntimeAudit.SCOPE_WINDOW else ViewportRuntimeAudit.SCOPE_DISPLAY,
        )
        val requestedScope = if (windowScoped) {
            ResourceProjectionScope.WINDOW
        } else {
            ResourceProjectionScope.DISPLAY
        }
        val scopeGeneration = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        val scopeTransition = ResourceProjectionRegistry.observeScope(
            resourceScope,
            packageName,
            scopeGeneration,
            requestedScope,
            confirmed = windowScopedOverride != null ||
                ViewportConfigurationScope.isWindowScoped(config) ||
                WindowBoundsState.matchesWindowConfiguration(packageName, config) ||
                ownPixelsMatchDisplay,
        )
        ResourceProjectionRegistry.invalidateDecisionForScopeTransition(
            resourceScope,
            packageName,
            scopeGeneration,
            requestedScope,
            scopeTransition,
        )
        if (!scopeTransition.accepted) {
            RuntimeHotPathEvents.countRouteOnce(
                "viewport_scope_episode",
                scopeTransition.reason,
                scopeTransition.reason,
                "package=" + packageName + ", episode=" + scopeTransition.episode,
            )
            if (scopeTransition.current != when (requestedScope) {
                    ResourceProjectionScope.WINDOW -> ScopeEpisodeState.WINDOW
                    ResourceProjectionScope.DISPLAY -> ScopeEpisodeState.DISPLAY
                    ResourceProjectionScope.UNKNOWN -> ScopeEpisodeState.UNKNOWN
                }
            ) {
                return
            }
        }
        val sourceWidthPx = if (metrics != null) metrics.widthPixels else 0
        val sourceHeightPx = if (metrics != null) metrics.heightPixels else 0
        val displayBaseline = VirtualDisplayState.get()
        val observedInsetContent = metrics != null && displayBaseline != null &&
                ViewportOverride.isInsetContentPixels(
                    sourceWidthPx,
                    sourceHeightPx,
                    displayBaseline.widthPx,
                    displayBaseline.heightPx,
                )
        val physicalWindowBounds = if (windowScoped) {
            if (metrics != null && metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                WindowBoundsState.pixelsForCallback(
                    packageName, metrics.widthPixels, metrics.heightPixels,
                ) ?: if (windowScopedOverride == true) {
                    WindowBoundsState.PhysicalBounds(metrics.widthPixels, metrics.heightPixels)
                } else {
                    null
                }
            } else {
                WindowBoundsState.pixelsForConfiguration(packageName, config)
            }
        } else {
            null
        }
        val stableTarget =
            ViewportResolvedTarget.virtualDisplayResult(resolution, targetViewportWidth)
                ?: if (!windowScoped) systemDisplayRecord?.virtualDisplayResult else null
        val stableTargetForResult =
            if (stableTarget != null && targetViewportWidth != null && stableTarget.smallestWidthDp == targetViewportWidth && originalDensityDpi != stableTarget.densityDpi)
                stableTarget
            else
                null
        val pixelDerivedTarget =
            if (!windowScoped && stableTargetForResult == null && targetViewportWidth != null && resolution.spec.isAbsoluteDp
                && originalDensityDpi > 0 && (originalSmallestWidthDp != targetViewportWidth
                        || (metrics != null && originalDensityDpi != metrics.densityDpi))
            )
                VirtualDisplayPlan.deriveAbsoluteResultFromPhysicalPixels(
                    originalWidthDp,
                    originalHeightDp,
                    originalSmallestWidthDp,
                    sourceWidthPx,
                    sourceHeightPx,
                    targetViewportWidth
                )
            else
                null
        val trustedDisplayVirtualTarget =
            if (stableTargetForResult != null) stableTargetForResult else pixelDerivedTarget
        val resolvedRecordResult =
            ViewportResolvedTarget.viewportResult(resolution, windowScoped, config)
                ?: if (!windowScoped) systemDisplayRecord?.viewportResult else null
        val windowLikeBorrowResult = resolveWindowLikeBorrowResult(
            config,
            resolution,
            windowScoped,
        )
        val appProcessWindowMetricsResult =
            if (windowScoped && resolution.isAppProcessBorrowTarget)
                physicalWindowBounds?.let { bounds ->
                    ViewportOverride.deriveWindowScoped(
                        config,
                        targetViewportWidth ?: 0,
                        stableTarget,
                        bounds.width,
                        bounds.height,
                    )
                }
            else
                null
        val windowOwnsThisCallback =
            windowScoped && physicalWindowBounds != null && !ownPixelsMatchDisplay
        // An inset-content callback carries the display width but the content
        // height. A display result derived from max bounds would report a taller
        // rectangle than these pixels, which leaves the Configuration height and
        // the DisplayMetrics height describing two different rectangles. Derive
        // from the observed pixels instead so both describe the same rectangle.
        val insetContentResult =
            if (observedInsetContent && !windowOwnsThisCallback &&
                (targetViewportWidth == null ||
                    originalSmallestWidthDp != targetViewportWidth ||
                    originalWidthDp <= 0 || originalHeightDp <= 0)
            )
                ViewportOverride.deriveWindowScoped(
                    config,
                    targetViewportWidth ?: 0,
                    stableTarget,
                    sourceWidthPx,
                    sourceHeightPx,
                )
            else
                null
        val trustedDisplayViewportResult =
            if (insetContentResult != null ||
                resolution.isAppProcessBorrowTarget ||
                windowOwnsThisCallback
            ) {
                null
            } else {
                ViewportResolvedTarget.viewportResult(trustedDisplayVirtualTarget)
            }
        var selection = ResourcesImplResultSelector.select(
            windowLikeBorrow = windowLikeBorrowResult,
            appProcessWindowMetrics = appProcessWindowMetricsResult,
            publishedRecord = resolvedRecordResult,
            trustedDisplay = trustedDisplayViewportResult,
            insetContent = insetContentResult,
        ) {
            if (physicalWindowBounds != null) {
                ViewportOverride.deriveWindowScoped(
                    config,
                    targetViewportWidth ?: 0,
                    stableTarget,
                    physicalWindowBounds.width,
                    physicalWindowBounds.height,
                )
            } else if (windowScoped && metrics != null &&
                metrics.widthPixels > 0 && metrics.heightPixels > 0
            ) {
                null
            } else {
                // Configuration-only callbacks (or callbacks whose pixel
                // dimensions are unavailable) still need the target viewport
                // projection. There is no physical rectangle to protect in
                // this branch, so use the configuration-derived result.
                ViewportOverride.derive(
                    config,
                    targetViewportWidth ?: 0,
                    false,
                    stableTarget,
                )
            }
        }
        if (selection.source == ResourcesImplResultSelector.Source.CONFLICT) {
            RuntimeHotPathEvents.countRouteOnce(
                "viewport_audit",
                "RESOURCES_IMPL_RESULT_CONFLICT",
                packageName,
                "package=$packageName, path=ResourcesImpl",
            )
        }
        // Final rectangle invariant: a display/published result may only be
        // applied when its physical pixels describe this callback's metrics.
        // Upstream marker/window evidence can be incomplete during QQ startup;
        // this last gate prevents a 2377px display result being written into a
        // 2208px inset resource even when lane state is temporarily unknown.
        val displayLikeSelection = selection.source == ResourcesImplResultSelector.Source.PUBLISHED_RECORD ||
                selection.source == ResourcesImplResultSelector.Source.TRUSTED_DISPLAY ||
                resolution.isAppProcessDisplayBorrowTarget
        val systemMarkerSelection =
                resolution.reason?.startsWith(ViewportTargetResolution.REASON_SYSTEM_MARKER) == true
        val hasTrustedInputPixels = metrics != null &&
            originalWidthPixels > 0 && originalHeightPixels > 0
        val originalDisplayGateMatches = if (!hasTrustedInputPixels) {
            // No physical rectangle is available (Configuration-only or
            // zero-sized metrics callback), so a display candidate cannot be
            // rejected for a pixel mismatch.
            true
        } else if (systemMarkerSelection) {
            // Compare the callback with the marker's published physical display
            // rectangle. Comparing selection.result here is unsafe because it
            // may already be derived from the callback's inset metrics.
            systemMarkerPixelsMatchInput(
                packageName,
                resolution,
                originalWidthPixels,
                originalHeightPixels,
            )
        } else {
            selection.result?.let {
                abs(resultPixels(it).first - originalWidthPixels) <= 2 &&
                    abs(resultPixels(it).second - originalHeightPixels) <= 2
            } == true
        }
        val preservesWindowOrInsetProjection =
            selection.source == ResourcesImplResultSelector.Source.INSET_CONTENT ||
                selection.source == ResourcesImplResultSelector.Source.APP_PROCESS_WINDOW_METRICS ||
                selection.source == ResourcesImplResultSelector.Source.WINDOW_LIKE_BORROW ||
                (selection.source == ResourcesImplResultSelector.Source.DERIVED && windowScoped)
        /**
         * A window that keeps its own projection is not a display mismatch.
         *
         * The pixel gate exists so a display-sized result is never written into a
         * shorter rectangle. A window result is derived from that same rectangle, so
         * its pixels never match the display and the gate must not reject it. The
         * rejection below already excludes these sources; the decision has to agree
         * with it, otherwise a REJECT would block writes the code still intends.
         */
        val gateDecision = when {
            preservesWindowOrInsetProjection -> "ALLOW"
            systemMarkerSelection -> if (originalDisplayGateMatches) "ALLOW" else "REJECT"
            else -> if (!displayLikeSelection || originalDisplayGateMatches) "ALLOW" else "REJECT"
        }
        /**
         * Only the display-into-window case is a real veto.
         *
         * The gate rejects when a display-shaped result does not match this
         * callback's pixels. That is wrong for compat, which is defined as an
         * app-process rewrite of the callback's own configuration and legitimately
         * keeps display pixels while writing dp values. The dangerous case is
         * narrower: a result whose pixel rectangle is the published display being
         * written into a shorter window, which is what made QQ read a density it
         * never published.
         */
        val writesDisplayRectangleIntoShorterWindow =
            selection.result != null &&
                displayLikeSelection &&
                !preservesWindowOrInsetProjection &&
                hasTrustedInputPixels &&
                !originalDisplayGateMatches &&
                originalHeightPixels < (resolution.record?.virtualDisplayResult?.heightPx ?: 0)
        /**
         * An active window owns the projection until it ends.
         *
         * Two identities are projected in the same process: one carries the display
         * rectangle and one carries the window rectangle. Each callback derived its own
         * scope, so the display projection ran last and left the configuration on the
         * fullscreen height while the window was still active. The application then laid
         * out at the display height inside a shorter window, which is the "text got
         * bigger, less content" symptom.
         */
        val windowOwnsProjection = WindowBoundsState.hasActiveWindow(packageName) &&
            !windowScoped &&
            !ownPixelsMatchDisplay
        val gateAllowsWrite = (gateDecision == "ALLOW" || !writesDisplayRectangleIntoShorterWindow) &&
            !windowOwnsProjection
        if (selection.result != null && !originalDisplayGateMatches &&
            (!systemMarkerSelection || !preservesWindowOrInsetProjection)
        ) {
            if (systemMarkerSelection) {
                val rejectedTargetPixels = resolution.record?.virtualDisplayResult?.let {
                    it.widthPx to it.heightPx
                } ?: resultPixels(selection.result)
                // A system marker is a display-scoped publication. Once its
                // physical rectangle disagrees with this callback, do not
                // synthesize an inset display result: returning without a
                // viewport mutation is safer than writing a second rectangle.
                selection = ResourcesImplResultSelector.Selection(
                    null,
                    ResourcesImplResultSelector.Source.DERIVED,
                )
                RuntimeHotPathEvents.skipped(
                    packageName,
                    "viewport",
                    "resources_impl_system_marker_gate",
                    "path=ResourcesImpl,reason=${resolution.reason}," +
                        "inputMetrics=${originalWidthPixels}x${originalHeightPixels}," +
                        "targetMetrics=${rejectedTargetPixels.first}x${rejectedTargetPixels.second}," +
                        "decision=REJECT,enteredViewportApply=false",
                )
            } else {
            val alreadyAtTarget = targetViewportWidth != null &&
                    originalSmallestWidthDp == targetViewportWidth &&
                    originalWidthDp > 0 && originalHeightDp > 0
            val inset = if (alreadyAtTarget) {
                // Preserve the already-resolved dp rectangle and density, but
                // change the lane to inset-content so a display result cannot
                // be reported for 2208px metrics.
                ViewportOverride.Result(
                    originalWidthDp,
                    originalHeightDp,
                    originalSmallestWidthDp,
                    selection.result.densityDpi,
                )
            } else {
                ViewportOverride.deriveWindowScoped(
                    config,
                    targetViewportWidth ?: 0,
                    stableTarget,
                    originalWidthPixels,
                    originalHeightPixels,
                )
            }
            if (inset != null) {
                selection = ResourcesImplResultSelector.Selection(
                    inset,
                    ResourcesImplResultSelector.Source.INSET_CONTENT,
                )
            } else {
                selection = ResourcesImplResultSelector.Selection(
                    null,
                    ResourcesImplResultSelector.Source.DERIVED,
                )
            }
            }
        }
        var result = selection.result
        val usesWindowLikeBorrow =
            selection.source == ResourcesImplResultSelector.Source.WINDOW_LIKE_BORROW
        val usesAppProcessWindowMetrics =
            selection.source == ResourcesImplResultSelector.Source.APP_PROCESS_WINDOW_METRICS
        if (result == null) {
            val originalScaledDensity = if (metrics != null) metrics.scaledDensity else -1f
            val metricsApplied = applyScaledDensityIfChanged(metrics, config)
            if (fontScaleApplied || metricsApplied) {
                val detail = ("source=ResourcesImpl"
                        + ", widthDp=" + originalWidthDp
                        + ", heightDp=" + originalHeightDp
                        + ", smallestWidthDp=" + originalSmallestWidthDp
                        + ", densityDpi=" + originalDensityDpi
                        + ", fontScale=" + fontScale.original + "->" + config.fontScale
                        + ", scaledDensity=" + originalScaledDensity + "->"
                        + (if (metrics != null) metrics.scaledDensity else -1f))
                if (logIfChanged(packageName + ":observe") {
                        "DPIS_VIEWPORT ResourcesImpl observe: widthDp=$originalWidthDp, " +
                            "heightDp=$originalHeightDp, smallestWidthDp=$originalSmallestWidthDp, " +
                            "densityDpi=$originalDensityDpi, fontScale=${fontScale.original} -> ${config.fontScale}, " +
                            "scaledDensity=$originalScaledDensity -> ${if (metrics != null) metrics.scaledDensity else -1f}"
                    }) {
                    RuntimeHotPathEvents.applied(
                        packageName,
                        "viewport",
                        "resources_impl_observe",
                        detail
                    )
                }
            }
            return
        }
        result = canonicalDisplayResult(
            result,
            stableTarget,
            windowScoped,
            ownPixelsMatchDisplay,
            metrics,
        ) ?: result
        if (runtimeViewport?.owner == RuntimeOwner.APP_PROCESS &&
            runtimeViewport.mode == ViewportApplyMode.COMPAT &&
            source?.scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            !windowScoped && !observedInsetContent && !consumingSystemRecord &&
            !preservesWindowOrInsetProjection && originalDisplayGateMatches && gateAllowsWrite
        ) {
            AppProcessDensityProjection.recordSettledDisplayDensity(
                packageName,
                ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
                result.densityDpi,
                source.scope,
            )
        }
        val needsViewportUpdate =
            result.widthDp != originalWidthDp || result.heightDp != originalHeightDp ||
                    result.smallestWidthDp != originalSmallestWidthDp ||
                    (result.densityDpi > 0 && result.densityDpi != originalDensityDpi)
        if (needsViewportUpdate && !windowScoped && !consumingSystemRecord) {
            // Keep the first display-scoped relative result available across
            // hook/classloader boundaries so a later callback cannot compound it.
            ViewportRuntimeMarkerBridge.publishRelativeResultIfChanged(
                packageName, resolution, source, result, windowScoped
            )
        }
        val wouldApplyToConfiguration = (
                ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
                    packageName,
                    ViewportModePolicy.shouldApplyConfigurationOverride(
                        policy, store, packageName, resolution, needsViewportUpdate,
                    ),
                    windowScoped,
                ) && !usesAppProcessWindowMetrics
                ) || (runtimeOwnsViewport && windowScoped && !systemServerOwnsThisConfiguration)
                || consumingSystemRecord
        /**
         * A rejected gate must block the write, not merely report itself.
         *
         * `gateDecision` used to appear only in the diagnostic line, so a REJECT
         * still reached `ViewportOverride.apply`. The log then claimed
         * `enteredViewportApply=false` while the configuration was rewritten seven
         * times in one second. Those writes flipped the density that QQ validates in
         * `GlobalDisplayMetricsManager.checkChangeOfSysDensity`, and QQ killed its own
         * process in response.
         */
        val applyToConfiguration = wouldApplyToConfiguration && gateAllowsWrite
        if (systemMarkerSelection) {
            val markerPixels = resolution.record?.virtualDisplayResult
            emitGateMarker(
                packageName,
                "decision",
                "buildId=${BuildConfig.DPIS_BUILD_ID},rawPx=" +
                    "${markerPixels?.widthPx ?: -1}x${markerPixels?.heightPx ?: -1}," +
                    "curPx=${originalWidthPixels}x${originalHeightPixels},tolerance=2," +
                    "decision=$gateDecision,enteredApply=$applyToConfiguration",
            )
        }
        val sharedResult =
            if (trustedDisplayVirtualTarget != null)
                trustedDisplayVirtualTarget
            else if (!windowScoped && observedInsetContent)
                VirtualDisplayState.getForTarget(targetViewportWidth)
            else
                VirtualDisplayPlan.derivePublishableResult(
                    originalWidthDp,
                    originalHeightDp,
                    originalSmallestWidthDp,
                    originalDensityDpi,
                    sourceWidthPx,
                    sourceHeightPx,
                    result.smallestWidthDp
                )
        val publishableSharedResult = if (windowScoped || observedInsetContent) null else sharedResult
        val canPublishFromResourcesImpl =
            !usesWindowLikeBorrow && !usesAppProcessWindowMetrics && shouldPublishResourcesImplResult(
                packageName,
                resolution,
                needsViewportUpdate
            ) && !observedInsetContent && !consumingSystemRecord
        if (canPublishFromResourcesImpl && publishableSharedResult != null) {
            val canPublishState = VirtualDisplayState.setUnlessDerivedFromTargetConfig(
                publishableSharedResult, originalSmallestWidthDp, targetViewportWidth
            )
            if (canPublishState && resolution.spec.isEnabled && source != null) {
                VirtualDisplayState.publish(
                    packageName,
                    resolution.spec,
                    source,
                    result,
                    publishableSharedResult,
                    ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                    runtimeViewport?.let { com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation } ?: 0L,
                )
            }
        }
        if (canPublishFromResourcesImpl) {
            val viewportMode = ViewportModePolicy.resolve(store, packageName)
            ViewportDebugReporter.report(
                store,
                packageName,
                viewportMode,
                originalWidthDp,
                originalHeightDp,
                originalDensityDpi,
                result,
                publishableSharedResult,
                applyToConfiguration
            )
        }
        if (!needsViewportUpdate) {
            val stableResult =
                VirtualDisplayState.getStableTargetResult(
                    packageName, originalSmallestWidthDp, targetViewportWidth
                )
            if (usesWindowLikeBorrow
                && stableResult != null && stableResult.densityDpi > 0 && metrics != null
            ) {
                DensityWriteTrace.instant(
                    "resources_impl_window_borrow",
                    stableResult.densityDpi,
                    "from=${metrics.densityDpi}",
                )
                metrics.densityDpi = stableResult.densityDpi
                metrics.density = DensityOverride.densityFromDpi(stableResult.densityDpi)
                metrics.scaledDensity = DensityOverride.scaledDensityFrom(
                    stableResult.densityDpi, config.fontScale
                )
                DensityOverride.alignProcessBitmapDensity(stableResult.densityDpi)
                metrics.widthPixels = stableResult.widthPx
                metrics.heightPixels = stableResult.heightPx
                val detail = ("source=ResourcesImpl"
                        + ", widthDp=" + config.screenWidthDp
                        + ", heightDp=" + config.screenHeightDp
                        + ", smallestWidthDp=" + config.smallestScreenWidthDp
                        + ", metricsDensityDpi=" + metrics.densityDpi
                        + ", inputMetricsWidthPx=" + originalWidthPixels
                        + ", inputMetricsHeightPx=" + originalHeightPixels
                        + ", metricsWidthPx=" + metrics.widthPixels
                        + ", metricsHeightPx=" + metrics.heightPixels)
                stableResult?.let {
                    RuntimeHotPathEvents.countBranch(
                        "viewport.stored_metrics",
                        ResourcesImplStoredMetrics.apply(
                            resourceScope, it.densityDpi, config.fontScale,
                            widthPx = it.widthPx, heightPx = it.heightPx,
                        ),
                        "applied=true_path=windowBorrow",
                        "applied=false_path=windowBorrow",
                    )
                }
                if (logIfChanged(packageName + ":window-like-borrow") {
                        "DPIS_VIEWPORT ResourcesImpl window-like borrow: widthDp=${config.screenWidthDp}, " +
                            "heightDp=${config.screenHeightDp}, smallestWidthDp=${config.smallestScreenWidthDp}, " +
                            "metricsDensityDpi=${metrics.densityDpi}, metricsWidthPx=${metrics.widthPixels}, " +
                            "metricsHeightPx=${metrics.heightPixels}"
                    }) {
                    RuntimeHotPathEvents.applied(
                        packageName,
                        "viewport",
                        "resources_impl_window_like_borrow",
                        detail
                    )
                }
                return
            }
            if (result.densityDpi <= 0 && stableResult != null && stableResult.densityDpi > 0 && config.densityDpi != stableResult.densityDpi) {
                DensityWriteTrace.instant(
                    "resources_impl_stable_config",
                    stableResult.densityDpi,
                    "from=${config.densityDpi}",
                )
                config.densityDpi = stableResult.densityDpi
                if (metrics != null) {
                    DensityWriteTrace.instant(
                        "resources_impl_stable_metrics",
                        stableResult.densityDpi,
                        "from=${metrics.densityDpi}",
                    )
                    metrics.densityDpi = stableResult.densityDpi
                    metrics.density = DensityOverride.densityFromDpi(stableResult.densityDpi)
                    metrics.scaledDensity = DensityOverride.scaledDensityFrom(
                        stableResult.densityDpi, config.fontScale
                    )
                    DensityOverride.alignProcessBitmapDensity(stableResult.densityDpi)
                    metrics.widthPixels = stableResult.widthPx
                    metrics.heightPixels = stableResult.heightPx
                }
                val detail = ("source=ResourcesImpl"
                        + ", widthDp=" + config.screenWidthDp
                        + ", heightDp=" + config.screenHeightDp
                        + ", smallestWidthDp=" + config.smallestScreenWidthDp
                        + ", densityDpi=" + originalDensityDpi + "->" + config.densityDpi
                        + ", metricsDensityDpi=" + (if (metrics != null) metrics.densityDpi else -1)
                        + ", inputMetricsWidthPx=" + originalWidthPixels
                        + ", inputMetricsHeightPx=" + originalHeightPixels
                        + ", metricsWidthPx=" + (if (metrics != null) metrics.widthPixels else -1)
                        + ", metricsHeightPx=" + (if (metrics != null) metrics.heightPixels else -1))
                stableResult?.let {
                    RuntimeHotPathEvents.countBranch(
                        "viewport.stored_metrics",
                        ResourcesImplStoredMetrics.apply(
                            resourceScope, it.densityDpi, config.fontScale,
                            widthPx = it.widthPx, heightPx = it.heightPx,
                        ),
                        "applied=true_path=stableTarget",
                        "applied=false_path=stableTarget",
                    )
                }
                if (logIfChanged(packageName + ":stable-target") {
                        "DPIS_VIEWPORT ResourcesImpl stable target: widthDp=${config.screenWidthDp}, " +
                            "heightDp=${config.screenHeightDp}, smallestWidthDp=${config.smallestScreenWidthDp}, " +
                            "densityDpi $originalDensityDpi -> ${config.densityDpi}, " +
                            "metricsDensityDpi=${if (metrics != null) metrics.densityDpi else -1}, " +
                            "metricsWidthPx=${if (metrics != null) metrics.widthPixels else -1}, " +
                            "metricsHeightPx=${if (metrics != null) metrics.heightPixels else -1}"
                    }) {
                    RuntimeHotPathEvents.applied(
                        packageName,
                        "viewport",
                        "resources_impl_stable_target",
                        detail
                    )
                }
                return
            }
            applyScaledDensityIfChanged(metrics, config)
            return
        }
        AppProcessDensityProjection.recordSettledTarget(
            packageName,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
            result,
        )
        val writeConfigurationDensity = ViewportModePolicy.shouldWriteTargetConfigurationDensity(
            runtimeViewport?.mode ?: ViewportModePolicy.resolve(store, packageName),
        )
        if (applyToConfiguration) {
            ViewportOverride.apply(config, result, writeConfigurationDensity)
        }
        val targetDensity = DensityOverride.densityFromDpi(result.densityDpi)
        val targetScaledDensity = DensityOverride.scaledDensityFrom(
            result.densityDpi, config.fontScale
        )
        /**
         * Write the projection into the metrics the application reads.
         *
         * The [metrics] argument of `updateConfiguration` is a scratch instance: three
         * consecutive calls arrive with three different identities while
         * `ResourcesImpl.mMetrics` stays the same object, so a write to [metrics] reaches no
         * reader. The stored field is the one `Resources.getDisplayMetrics()` returns.
         */
        val storedMetricsWidthPx = publishableSharedResult?.widthPx
            ?: physicalWindowBounds?.takeIf { windowScoped && !ownPixelsMatchDisplay }?.width
        val storedMetricsHeightPx = publishableSharedResult?.heightPx
            ?: physicalWindowBounds?.takeIf { windowScoped && !ownPixelsMatchDisplay }?.height
        val projectionDecision = ResourceProjectionRegistry.decisionFor(
            resourceScope,
            packageName,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
            if (windowScoped) ResourceProjectionScope.WINDOW else ResourceProjectionScope.DISPLAY,
            ResourceProjectionTarget(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
                storedMetricsWidthPx ?: resultPixels(result).first,
                storedMetricsHeightPx ?: resultPixels(result).second,
            ),
            if (writeConfigurationDensity) {
                ConfigurationDensityPolicy.TARGET
            } else {
                ConfigurationDensityPolicy.SOURCE
            },
            MetricsDensityPolicy.TARGET,
            if (windowScoped && !ownPixelsMatchDisplay) {
                MetricsPixelPolicy.WINDOW
            } else {
                MetricsPixelPolicy.DISPLAY
            },
        )
        ResourceProjectionRegistry.rememberDecision(
            resourceScope,
            packageName,
            projectionDecision,
        )
        val storedMetricsApplied = ResourcesImplStoredMetrics.apply(
            resourceScope,
            projectionDecision.metricsDensityDpi() ?: result.densityDpi,
            config.fontScale,
            widthPx = storedMetricsWidthPx,
            heightPx = storedMetricsHeightPx,
        )
        RuntimeHotPathEvents.countBranch(
            "viewport.stored_metrics",
            storedMetricsApplied,
            "applied=true_path=main",
            "applied=false_path=main",
        )
        if (metrics != null) {
            DensityWriteTrace.instant(
                "resources_impl",
                result.densityDpi,
                "from=${originalDensityDpi}, storedApplied=$storedMetricsApplied",
            )
            metrics.densityDpi = result.densityDpi
            metrics.density = targetDensity
            metrics.scaledDensity = targetScaledDensity
            DensityOverride.alignProcessBitmapDensity(result.densityDpi)
            if (publishableSharedResult != null) {
                metrics.widthPixels = publishableSharedResult.widthPx
                metrics.heightPixels = publishableSharedResult.heightPx
            } else if (windowScoped && !ownPixelsMatchDisplay) {
                physicalWindowBounds?.let { bounds ->
                    metrics.widthPixels = bounds.width
                    metrics.heightPixels = bounds.height
                }
            }
        }
        val modeLabel = if (applyToConfiguration) "config" else "metrics"
        val scopeLabel = if (windowScoped) "window" else "display"
        ResourcesLifecycleEvidence.record(
            packageName,
            "ResourcesImpl(after)",
            resourceScope,
            config,
            metrics,
            "wDp=" + result.widthDp + ",hDp=" + result.heightDp +
                ",swDp=" + result.smallestWidthDp + ",dpi=" + result.densityDpi +
                ",inset=" + observedInsetContent +
                ",pixels=" + (publishableSharedResult?.let { it.widthPx.toString() + "x" + it.heightPx }
                ?: "retained") +
                ",reason=" + (resolution.reason ?: "none"),
            scopeLabel,
        )
        val detail = ("source=ResourcesImpl"
                + ", mode=" + modeLabel
                + ", scope=" + scopeLabel
                + ", widthDp=" + originalWidthDp + "->" + result.widthDp
                + ", heightDp=" + originalHeightDp + "->" + result.heightDp
                + ", smallestWidthDp=" + originalSmallestWidthDp + "->" + result.smallestWidthDp
                + ", densityDpi=" + originalDensityDpi + "->" + config.densityDpi
                + ", targetMetricsDensityDpi=" + result.densityDpi
                + ", resolutionReason=" + (resolution.reason ?: "unknown")
                + ", selectionSource=" + selection.source.name
                + ", gateDecision=" + gateDecision
                + ", enteredViewportApply=" + applyToConfiguration
                + ", fontScale=" + fontScale.original + "->" + config.fontScale
                + ", metricsDensityDpi=" + (if (metrics != null) metrics.densityDpi else -1)
                + ", inputMetricsWidthPx=" + originalWidthPixels
                + ", inputMetricsHeightPx=" + originalHeightPixels
                + ", metricsWidthPx=" + (if (metrics != null) metrics.widthPixels else -1)
                + ", metricsHeightPx=" + (if (metrics != null) metrics.heightPixels else -1))

        if (logIfChanged(packageName + ":override") {
                "DPIS_VIEWPORT ResourcesImpl ($modeLabel) override: scope=$scopeLabel, " +
                    "widthDp $originalWidthDp -> ${result.widthDp}, " +
                    "heightDp $originalHeightDp -> ${result.heightDp}, " +
                    "smallestWidthDp $originalSmallestWidthDp -> ${result.smallestWidthDp}, " +
                    "resolution=${describeResolution(resolution)}, " +
                    "configurationDensityDpi $originalDensityDpi -> ${config.densityDpi}, " +
                    "targetMetricsDensityDpi=${result.densityDpi}, " +
                    "fontScale ${fontScale.original} -> ${config.fontScale}, " +
                    "metricsDensityDpi=${if (metrics != null) metrics.densityDpi else -1}, " +
                    "metricsWidthPx=${if (metrics != null) metrics.widthPixels else -1}, " +
                    "metricsHeightPx=${if (metrics != null) metrics.heightPixels else -1}"
            }) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_impl_override",
                detail
            )
        }

    }

    internal fun shouldAcceptDisplayResultForMetricsForTest(
        result: ViewportOverride.Result?,
        widthPixels: Int,
        heightPixels: Int,
    ): Boolean {
        if (result == null || widthPixels <= 0 || heightPixels <= 0) return false
        return abs(resultPixels(result).first - widthPixels) <= 2 &&
                abs(resultPixels(result).second - heightPixels) <= 2
    }

    internal fun shouldRejectSystemMarkerForMetricsForTest(
        reason: String?,
        result: ViewportOverride.Result?,
        widthPixels: Int,
        heightPixels: Int,
        publishedWidthPixels: Int? = null,
        publishedHeightPixels: Int? = null,
    ): Boolean = reason?.startsWith(ViewportTargetResolution.REASON_SYSTEM_MARKER) == true &&
            result != null &&
            if (publishedWidthPixels != null && publishedHeightPixels != null) {
                abs(publishedWidthPixels - widthPixels) > 2 ||
                        abs(publishedHeightPixels - heightPixels) > 2
            } else {
                !shouldAcceptDisplayResultForMetricsForTest(result, widthPixels, heightPixels)
            }

    /**
     * A display-scoped system marker is only valid for the same physical
     * rectangle that it published. VirtualDisplayState can temporarily carry
     * an inset rectangle during startup, so it is not a sufficient authority
     * for this check.
     */
    private fun systemMarkerPixelsMatchInput(
        packageName: String?,
        resolution: ViewportTargetResolution,
        widthPixels: Int,
        heightPixels: Int,
    ): Boolean {
        val record = resolution.record ?: return true
        if (record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
            !record.displayScoped()
        ) {
            return true
        }
        val published = record.virtualDisplayResult ?: return false
        emitGateMarker(
            packageName,
            "entered",
            "buildId=${BuildConfig.DPIS_BUILD_ID},rawMarkerW=${published.widthPx}," +
                "rawMarkerH=${published.heightPx},curMetricsW=$widthPixels," +
                "curMetricsH=$heightPixels,reason=${resolution.reason}",
        )
        return abs(published.widthPx - widthPixels) <= 2 &&
            abs(published.heightPx - heightPixels) <= 2
    }

    private fun emitGateMarker(packageName: String?, stage: String, detail: String) {
        val key = "$stage|$detail"
        if (!GATE_MARKERS.add(key)) return
        val routeName = "system_marker_gate_v2_$stage"
        RuntimeEvents.recordStructured(packageName, "viewport", routeName, "probe", "I", detail)
        DpisLog.i("DPIS_GATE_V2_${stage.uppercase()} $detail")
    }

    private fun resultPixels(result: ViewportOverride.Result): Pair<Int, Int> =
        Pair(
            kotlin.math.round(result.widthDp * (result.densityDpi / 160f)).toInt(),
            kotlin.math.round(result.heightDp * (result.densityDpi / 160f)).toInt(),
        )

    private fun canonicalDisplayResult(
        result: ViewportOverride.Result?,
        stableTarget: VirtualDisplayOverride.Result?,
        windowScoped: Boolean,
        ownPixelsMatchDisplay: Boolean,
        metrics: DisplayMetrics?,
    ): ViewportOverride.Result? {
        if (result == null || windowScoped || !ownPixelsMatchDisplay ||
            stableTarget == null || metrics == null ||
            abs(metrics.widthPixels - stableTarget.widthPx) > 2 ||
            abs(metrics.heightPixels - stableTarget.heightPx) > 2 ||
            result.widthDp != stableTarget.widthDp ||
            result.smallestWidthDp != stableTarget.smallestWidthDp ||
            result.densityDpi != stableTarget.densityDpi ||
            abs(result.heightDp - stableTarget.heightDp) > 1
        ) {
            return result
        }
        return ViewportOverride.Result(
            stableTarget.widthDp,
            stableTarget.heightDp,
            stableTarget.smallestWidthDp,
            stableTarget.densityDpi,
        )
    }
    private fun logIfChanged(key: String?, message: () -> String): Boolean {
        if (key == null) {
            DpisLog.i(message())
            return true
        }
        val rendered = message()
        val previous = LAST_MESSAGES.put(key, rendered)
        if (rendered != previous) {
            DpisLog.i(rendered)
            return true
        }
        return false
    }

    /** Preserve a published relative display width for a shorter window callback. */
    private fun resolveWindowLikeBorrowResult(
        config: Configuration?,
        resolution: ViewportTargetResolution?,
        windowScoped: Boolean,
    ): ViewportOverride.Result? {
        if (config == null || windowScoped || resolution?.record?.viewportResult == null ||
            !resolution.spec.isRelativeScale
        ) return null
        val displayResult = resolution.record.viewportResult
        val matchesTargetWidth = config.screenWidthDp == displayResult.widthDp &&
            config.smallestScreenWidthDp == displayResult.smallestWidthDp
        val shorterThanDisplay = config.screenHeightDp > 0 &&
            config.screenHeightDp < displayResult.heightDp
        if (!matchesTargetWidth || !shorterThanDisplay) return null
        return ViewportOverride.Result(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            displayResult.densityDpi,
        )
    }

    private fun applyScaledDensityIfChanged(
        metrics: DisplayMetrics?,
        config: Configuration?
    ): Boolean {
        if (metrics == null || config == null) {
            return false
        }
        val baseDensityDpi = if (metrics.densityDpi > 0) metrics.densityDpi else config.densityDpi
        if (baseDensityDpi <= 0) {
            return false
        }
        val targetScaledDensity = DensityOverride.scaledDensityFrom(
            baseDensityDpi,
            config.fontScale
        )
        if (abs(metrics.scaledDensity - targetScaledDensity) <= FontScaleOverride.EPSILON) {
            return false
        }
        metrics.scaledDensity = targetScaledDensity
        return true
    }

    fun shouldPublishResourcesImplResultForTest(
        packageName: String?,
        resolution: ViewportTargetResolution?,
        needsViewportUpdate: Boolean
    ): Boolean {
        return shouldPublishResourcesImplResult(packageName, resolution, needsViewportUpdate)
    }

    private fun shouldPublishResourcesImplResult(
        packageName: String?,
        resolution: ViewportTargetResolution?,
        needsViewportUpdate: Boolean
    ): Boolean {
        if (resolution == null || !resolution.spec.isEnabled) {
            return false
        }
        if (resolution.isAppProcessDisplayBorrowTarget
            && !WebApkCarrierResolver.isWebApkOwnerPackage(packageName)
        ) {
            return false
        }
        if (needsViewportUpdate) {
            return true
        }
        return resolution.spec.isAbsoluteDp
    }

    private fun differsFromPublishedDisplay(
        packageName: String?,
        config: Configuration,
        resolution: ViewportTargetResolution,
        metrics: DisplayMetrics?,
    ): Boolean {
        if (config.screenWidthDp <= 0 || config.screenHeightDp <= 0 ||
            metrics == null || metrics.widthPixels <= 0 || metrics.heightPixels <= 0
        ) {
            return false
        }
        val reference = ViewportConfigurationScope.publishedRelativeResult(packageName, resolution)
            ?: resolution.record?.viewportResult
            ?: return false
        val displayDensity = reference.densityDpi
        if (displayDensity > 0) {
            val publishedDisplayWidthPx =
                (reference.widthDp * displayDensity / 160f).roundToInt()
            val publishedDisplayHeightPx =
                (reference.heightDp * displayDensity / 160f).roundToInt()
            if (abs(metrics.widthPixels - publishedDisplayWidthPx) <= 2 &&
                metrics.heightPixels < publishedDisplayHeightPx
            ) {
                return false
            }
        }
        val display = VirtualDisplayState.get()
        if (display != null &&
            abs(metrics.widthPixels - display.widthPx) <= 2 &&
            abs(metrics.heightPixels - display.heightPx) <= 2
        ) {
            return false
        }
        if (display != null &&
            abs(metrics.widthPixels - display.widthPx) <= 2 &&
            metrics.heightPixels < display.heightPx
        ) {
            return false
        }
        return ViewportConfigurationScope.isDifferentDisplayAspect(
            config.screenWidthDp,
            config.screenHeightDp,
            reference.widthDp,
            reference.heightDp,
        )
    }

    private fun describeResolution(resolution: ViewportTargetResolution?): String {
        if (resolution == null) {
            return "none"
        }
        return ("{reason=" + resolution.reason
                + ",target=" + resolution.effectiveSmallestWidthDp
                + ",record=" + (if (resolution.record != null) "yes" else "no") + "}")
    }
}
