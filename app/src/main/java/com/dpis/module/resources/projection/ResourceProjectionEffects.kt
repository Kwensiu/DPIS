package com.dpis.module.resources.projection

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.resources.diagnostics.ResourceProjectionDiagnostics
import com.dpis.module.resources.model.ConfigurationDensityPolicy
import com.dpis.module.resources.model.MetricsDensityPolicy
import com.dpis.module.resources.model.MetricsPixelPolicy
import com.dpis.module.resources.model.ResourceProjectionTarget
import com.dpis.module.resources.state.ResourceProjectionRegistry
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.resources.ResourcesImplResultSelector
import com.dpis.module.runtime.webapk.WebApkCarrierResolver
import com.dpis.module.viewport.DensityOverride
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportModePolicy
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.VirtualDisplayPlan
import com.dpis.module.viewport.VirtualDisplayState
import kotlin.math.abs

internal object ResourceProjectionEffects {
    fun apply(
        callback: ResourceProjectionCallback,
        environment: ResourceProjectionEnvironment,
        route: ResourceProjectionRoute,
    ) {
        val packageName = environment.packageName
        val store = environment.store
        val policy = environment.policy
        val runtimeViewport = environment.runtimeViewport
        val runtimeOwnsViewport = environment.runtimeOwnsViewport
        val config = callback.config
        val metrics = callback.metrics
        val resourceScope = callback.resourceScope
        val fontScale = callback.fontScale
        val fontScaleApplied = callback.fontScaleApplied
        val originalWidthDp = callback.originalWidthDp
        val originalHeightDp = callback.originalHeightDp
        val originalSmallestWidthDp = callback.originalSmallestWidthDp
        val originalDensityDpi = callback.originalDensityDpi
        val originalWidthPixels = callback.originalWidthPixels
        val originalHeightPixels = callback.originalHeightPixels
        val sourceWidthPx = route.window.sourceWidthPixels
        val sourceHeightPx = route.window.sourceHeightPixels
        val source = route.source
        val resolution = route.resolution
        val targetViewportWidth = route.targetViewportWidth
        val windowScoped = route.window.scoped
        val ownPixelsMatchDisplay = route.window.ownPixelsMatchDisplay
        val observedInsetContent = route.window.observedInsetContent
        val physicalWindowBounds = route.window.physicalBounds
        val stableTarget = route.stableTarget
        val trustedDisplayVirtualTarget = route.trustedDisplayVirtualTarget
        val consumingSystemRecord = route.consumingSystemRecord
        val selection = route.selection
        val gateDecision = route.rectangleGate.decision
        val gateAllowsWrite = route.rectangleGate.allowsWrite
        val systemMarkerSelection = route.rectangleGate.systemMarkerSelection
        val originalDisplayGateMatches = route.rectangleGate.originalDisplayMatches
        val preservesWindowOrInsetProjection = route.rectangleGate.preservesWindowOrInsetProjection
        var result = selection.result
        val usesWindowLikeBorrow =
            selection.source == ResourcesImplResultSelector.Source.WINDOW_LIKE_BORROW
        val usesAppProcessWindowMetrics =
            selection.source == ResourcesImplResultSelector.Source.APP_PROCESS_WINDOW_METRICS
        if (result == null) {
            val originalScaledDensity = if (metrics != null) metrics.scaledDensity else -1f
            val metricsApplied = applyScaledDensityIfChanged(metrics, config)
            if (fontScaleApplied || metricsApplied) {
                ResourceProjectionDiagnostics.fontOnlyApplied(
                    packageName,
                    config,
                    metrics,
                    originalWidthDp,
                    originalHeightDp,
                    originalSmallestWidthDp,
                    originalDensityDpi,
                    fontScale.original,
                    originalScaledDensity,
                )
            }
            return
        }
        result = ResourceProjectionGeometry.canonicalDisplayResult(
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
            ResourceProjectionPublication.publishDisplayDensity(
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
            ResourceProjectionPublication.publishRelativeMarker(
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
                ) || (runtimeOwnsViewport && windowScoped)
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
            ResourceProjectionDiagnostics.systemMarkerDecision(
                packageName,
                resolution,
                originalWidthPixels,
                originalHeightPixels,
                gateDecision,
                applyToConfiguration,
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
        val publishableSharedResult =
            if (windowScoped || observedInsetContent) null else sharedResult
        val canPublishFromResourcesImpl =
            !usesWindowLikeBorrow && !usesAppProcessWindowMetrics && shouldPublishResourcesImplResult(
                packageName,
                resolution,
                needsViewportUpdate
            ) && !observedInsetContent && !consumingSystemRecord
        if (canPublishFromResourcesImpl && publishableSharedResult != null) {
            ResourceProjectionPublication.publishVirtualDisplay(
                packageName,
                resolution,
                source,
                result,
                publishableSharedResult,
                originalSmallestWidthDp,
                targetViewportWidth,
                runtimeViewport?.let { ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation }
                    ?: 0L,
            )
        }
        if (canPublishFromResourcesImpl) {
            val viewportMode = ViewportModePolicy.resolve(store, packageName)
            ResourceProjectionDiagnostics.reportViewport(
                store, packageName, viewportMode, originalWidthDp, originalHeightDp,
                originalDensityDpi, result, publishableSharedResult, applyToConfiguration,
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
                ResourceProjectionDiagnostics.traceWindowBorrow(
                    stableResult.densityDpi,
                    metrics.densityDpi
                )
                metrics.densityDpi = stableResult.densityDpi
                metrics.density = DensityOverride.densityFromDpi(stableResult.densityDpi)
                metrics.scaledDensity = DensityOverride.scaledDensityFrom(
                    stableResult.densityDpi, config.fontScale
                )
                DensityOverride.alignProcessBitmapDensity(stableResult.densityDpi)
                metrics.widthPixels = stableResult.widthPx
                metrics.heightPixels = stableResult.heightPx
                val detail = ResourceProjectionDiagnostics.windowBorrowDetail(
                    config, metrics, originalWidthPixels, originalHeightPixels,
                )
                stableResult.let {
                    ResourceProjectionDiagnostics.windowBorrowStoredMetricsApplied(
                        ResourcesImplProjectionWriter.applyWindowBorrow(
                            resourceScope, it.densityDpi, config.fontScale,
                            it.widthPx, it.heightPx,
                        ),
                    )
                }
                ResourceProjectionDiagnostics.windowBorrowApplied(
                    packageName,
                    config,
                    metrics,
                    detail
                )
                return
            }
            if (result.densityDpi <= 0 && stableResult != null && stableResult.densityDpi > 0 && config.densityDpi != stableResult.densityDpi) {
                ResourceProjectionDiagnostics.traceStableConfiguration(
                    stableResult.densityDpi,
                    config.densityDpi
                )
                config.densityDpi = stableResult.densityDpi
                if (metrics != null) {
                    ResourceProjectionDiagnostics.traceStableMetrics(
                        stableResult.densityDpi,
                        metrics.densityDpi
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
                val detail = ResourceProjectionDiagnostics.stableTargetDetail(
                    config, metrics, originalDensityDpi, originalWidthPixels, originalHeightPixels,
                )
                stableResult.let {
                    ResourceProjectionDiagnostics.stableTargetStoredMetricsApplied(
                        ResourcesImplProjectionWriter.applyStableTarget(
                            resourceScope, it.densityDpi, config.fontScale,
                            it.widthPx, it.heightPx,
                        ),
                    )
                }
                ResourceProjectionDiagnostics.stableTargetApplied(
                    packageName, config, metrics, originalDensityDpi, detail,
                )
                return
            }
            applyScaledDensityIfChanged(metrics, config)
            return
        }
        ResourceProjectionPublication.publishSettledTarget(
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
        /**
         * The callback Metrics argument is scratch; the stored mMetrics path above is the
         * reader-facing write. The same decision also keeps this callback object coherent for
         * framework code that observes it before the callback returns.
         */
        val storedMetricsWidthPx = publishableSharedResult?.widthPx
            ?: physicalWindowBounds?.takeIf { windowScoped && !ownPixelsMatchDisplay }?.width
        val storedMetricsHeightPx = publishableSharedResult?.heightPx
            ?: physicalWindowBounds?.takeIf { windowScoped && !ownPixelsMatchDisplay }?.height
        val projectionDecision = ResourceProjectionRegistry.decisionFor(
            resourceScope,
            packageName,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
            route.acceptedScope,
            ResourceProjectionTarget(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
                storedMetricsWidthPx ?: ResourceProjectionGeometry.resultPixels(result).first,
                storedMetricsHeightPx ?: ResourceProjectionGeometry.resultPixels(result).second,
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
        ResourceProjectionPublication.rememberDecision(
            resourceScope,
            packageName,
            projectionDecision,
        )
        val storedMetricsApplied = ResourcesImplProjectionWriter.applyMain(
            resourceScope,
            projectionDecision,
            config.fontScale,
            widthPx = storedMetricsWidthPx,
            heightPx = storedMetricsHeightPx,
        )
        ResourceProjectionDiagnostics.mainStoredMetricsApplied(storedMetricsApplied)
        if (metrics != null) {
            ResourceProjectionDiagnostics.traceMain(
                result.densityDpi,
                originalDensityDpi,
                storedMetricsApplied
            )
            metrics.densityDpi = result.densityDpi
            metrics.density = DensityOverride.densityFromDpi(result.densityDpi)
            metrics.scaledDensity =
                DensityOverride.scaledDensityFrom(result.densityDpi, config.fontScale)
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
        ResourceProjectionDiagnostics.projectionApplied(
            packageName,
            resourceScope,
            config,
            metrics,
            result,
            resolution,
            publishableSharedResult,
            observedInsetContent,
            windowScoped,
            applyToConfiguration,
            originalWidthDp,
            originalHeightDp,
            originalSmallestWidthDp,
            originalDensityDpi,
            originalWidthPixels,
            originalHeightPixels,
            fontScale.original,
            selection.source.name,
            gateDecision,
        )
    }

    fun applyScaledDensityIfChanged(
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

    fun shouldPublishResourcesImplResult(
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
}
