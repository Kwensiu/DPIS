package io.github.kwensiu.dpis.runtime.resources


import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.diagnostics.resources.ResourceProjectionDiagnostics
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportResolvedTarget
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayPlan
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionScope
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplResultSelector
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import kotlin.math.abs

internal object ResourceProjectionRouteResolver {
    fun resolve(
        callback: ResourceProjectionCallback,
        environment: ResourceProjectionEnvironment,
    ): ResourceProjectionRoute? {
        val packageName = environment.packageName
        val owner = environment.owner
        val windowScopedOverride = environment.windowScopedOverride
        val config = callback.config
        val metrics = callback.metrics
        val originalWidthDp = callback.originalWidthDp
        val originalHeightDp = callback.originalHeightDp
        val originalSmallestWidthDp = callback.originalSmallestWidthDp
        val originalDensityDpi = callback.originalDensityDpi
        val originalWidthPixels = callback.originalWidthPixels
        val originalHeightPixels = callback.originalHeightPixels

        /**
         * Classify the source with the window bounds the process already recorded.
         *
         * `windowScoped` below is derived from this very configuration, so it
         * cannot be used here without circularity. `currentWindowBounds` is
         * recorded from real window callbacks, which is exactly the second
         * evidence source the scope resolver expects.
         */
        val source = environment.source
        val resolution = environment.resolution
        val systemDisplayRecord = environment.systemDisplayRecord
        val consumingSystemRecord = systemDisplayRecord != null
        val routeGeneration =
            packageName?.let { ProcessRuntimeSnapshotRegistry.forPackage(it)?.generation }
                ?: resolution.record?.routeGeneration
                ?: return null
        val targetViewportWidth = if (resolution.hasTarget())
            resolution.effectiveSmallestWidthDp
        else
            systemDisplayRecord?.effectiveSmallestWidthDp
        if (targetViewportWidth != null && resolution.spec.isEnabled) {
            ResourceProjectionDiagnostics.observeMarkers(
                packageName, resolution, config, originalWidthPixels, originalHeightPixels,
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
                WindowBoundsState.matchesDisplayPixels(
                    packageName,
                    metrics.widthPixels,
                    metrics.heightPixels,
                )
        if (ownPixelsMatchDisplay) {
            windowScoped = false
        }

        if (!windowScoped && ResourceProjectionGeometry.differsFromPublishedDisplay(
                packageName,
                config,
                resolution,
                metrics,
                routeGeneration,
            )
        ) {
            windowScoped = true
        }
        val acceptedScope = ResourceProjectionEpisode.accept(
            callback, environment, windowScoped, ownPixelsMatchDisplay,
        ) ?: return null
        val sourceWidthPx = if (metrics != null) metrics.widthPixels else 0
        val sourceHeightPx = if (metrics != null) metrics.heightPixels else 0
        val displayBaseline = systemDisplayRecord?.virtualDisplayResult
            ?: resolution.record?.virtualDisplayResult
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
            (ViewportResolvedTarget.virtualDisplayResult(resolution, targetViewportWidth)
                ?: if (!windowScoped) systemDisplayRecord?.virtualDisplayResult else null)
                ?.takeIf { candidate ->
                    windowScoped || metrics == null ||
                            (metrics.widthPixels > 0 && metrics.heightPixels > 0 &&
                                    candidate.widthPx == metrics.widthPixels &&
                                    candidate.heightPx == metrics.heightPixels)
                }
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
                ?.takeIf { candidate ->
                    windowScoped || metrics == null ||
                            (metrics.widthPixels > 0 && metrics.heightPixels > 0 &&
                                    ResourceProjectionGeometry.resultPixels(candidate)
                                        .let { (width, height) ->
                                            width == metrics.widthPixels &&
                                                    height == metrics.heightPixels
                                        })
                }
                ?: if (!windowScoped) systemDisplayRecord?.viewportResult else null
        val windowLikeBorrowResult = ResourceProjectionGeometry.resolveWindowLikeBorrowResult(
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
        val observedInsetContent = !windowScoped && !windowOwnsThisCallback &&
                stableTarget != null && sourceWidthPx > 0 && sourceHeightPx > 0 &&
                abs(sourceWidthPx - stableTarget.widthPx) <= 3 &&
                sourceHeightPx < stableTarget.heightPx - 3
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
            ResourceProjectionDiagnostics.selectionConflict(packageName)
        }
        // Final rectangle invariant: a display/published result may only be
        // applied when its physical pixels describe this callback's metrics.
        // Upstream marker/window evidence can be incomplete during QQ startup;
        // this last gate prevents a 2377px display result being written into a
        // 2208px inset resource even when lane state is temporarily unknown.
        val displayLikeSelection =
            selection.source == ResourcesImplResultSelector.Source.PUBLISHED_RECORD ||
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
            ResourceProjectionGeometry.systemMarkerPixelsMatchInput(
                packageName,
                resolution,
                originalWidthPixels,
                originalHeightPixels,
            )
        } else {
            selection.result?.let {
                abs(ResourceProjectionGeometry.resultPixels(it).first - originalWidthPixels) <= 2 &&
                        abs(ResourceProjectionGeometry.resultPixels(it).second - originalHeightPixels) <= 2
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
        val gateAllowsWrite = allowsViewportWrite(gateDecision, windowOwnsProjection)
        if (selection.result != null && !originalDisplayGateMatches &&
            (!systemMarkerSelection || !preservesWindowOrInsetProjection)
        ) {
            if (systemMarkerSelection) {
                val rejectedTargetPixels = resolution.record?.virtualDisplayResult?.let {
                    it.widthPx to it.heightPx
                } ?: ResourceProjectionGeometry.resultPixels(selection.result)
                // A system marker is a display-scoped publication. Once its
                // physical rectangle disagrees with this callback, do not
                // synthesize an inset display result: returning without a
                // viewport mutation is safer than writing a second rectangle.
                selection = ResourcesImplResultSelector.Selection(
                    null,
                    ResourcesImplResultSelector.Source.DERIVED,
                )
                ResourceProjectionDiagnostics.systemMarkerRejected(
                    packageName,
                    resolution,
                    originalWidthPixels,
                    originalHeightPixels,
                    rejectedTargetPixels,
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
        return ResourceProjectionRoute(
            source = source,
            resolution = resolution,
            routeGeneration = routeGeneration,
            targetViewportWidth = targetViewportWidth,
            window = ResourceProjectionWindow(
                windowScoped, ownPixelsMatchDisplay, observedInsetContent, physicalWindowBounds,
                sourceWidthPx, sourceHeightPx,
            ),
            acceptedScope = acceptedScope,
            selection = selection,
            stableTarget = stableTarget,
            trustedDisplayVirtualTarget = trustedDisplayVirtualTarget,
            consumingSystemRecord = consumingSystemRecord,
            rectangleGate = ResourceProjectionRectangleGate(
                gateDecision, gateAllowsWrite, systemMarkerSelection,
                originalDisplayGateMatches, preservesWindowOrInsetProjection,
            ),
        )
    }

    internal fun allowsViewportWrite(
        gateDecision: String,
        windowOwnsProjection: Boolean,
    ): Boolean = gateDecision == "ALLOW" && !windowOwnsProjection
}

internal class ResourceProjectionRoute(
    val source: ViewportSourceSnapshot?,
    val resolution: ViewportTargetResolution,
    val routeGeneration: Long,
    val targetViewportWidth: Int?,
    val window: ResourceProjectionWindow,
    val acceptedScope: ResourceProjectionScope,
    val selection: ResourcesImplResultSelector.Selection,
    val stableTarget: VirtualDisplayOverride.Result?,
    val trustedDisplayVirtualTarget: VirtualDisplayOverride.Result?,
    val consumingSystemRecord: Boolean,
    val rectangleGate: ResourceProjectionRectangleGate,
)

internal class ResourceProjectionWindow(
    val scoped: Boolean,
    val ownPixelsMatchDisplay: Boolean,
    val observedInsetContent: Boolean,
    val physicalBounds: WindowBoundsState.PhysicalBounds?,
    val sourceWidthPixels: Int,
    val sourceHeightPixels: Int,
)

internal class ResourceProjectionRectangleGate(
    val decision: String,
    val allowsWrite: Boolean,
    val systemMarkerSelection: Boolean,
    val originalDisplayMatches: Boolean,
    val preservesWindowOrInsetProjection: Boolean,
)
