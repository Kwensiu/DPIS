package io.github.kwensiu.dpis.runtime.resources


import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.diagnostics.resources.ResourceProjectionDiagnostics
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.webapk.WebApkCarrierResolver
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.VirtualDisplayPlan
import io.github.kwensiu.dpis.viewport.model.ConfigurationDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsPixelPolicy
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionTarget
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplProjectionWriter
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplResultSelector
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import kotlin.math.abs

internal object ResourceProjectionEffects {
    /** Returns true only when the viewport gate rejects this callback. */
    // Preserve framework scaledDensity semantics for the runtime metrics projection.
    @Suppress("DEPRECATION")
    fun apply(
        callback: ResourceProjectionCallback,
        environment: ResourceProjectionEnvironment,
        route: ResourceProjectionRoute,
    ): Boolean {
        val packageName = environment.packageName
        val store = environment.store
        val policy = environment.policy
        val runtimeViewport = environment.runtimeViewport
        val routeGeneration = route.routeGeneration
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
            val originalScaledDensity = metrics?.scaledDensity ?: -1f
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
            return !gateAllowsWrite
        }
        result = ResourceProjectionGeometry.canonicalDisplayResult(
            result,
            stableTarget,
            windowScoped,
            ownPixelsMatchDisplay,
            metrics,
        ) ?: result
        if (runtimeViewport?.owner == RuntimeOwner.APP_PROCESS &&
            runtimeViewport.appProcessProjectionCandidate &&
            source?.scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            !windowScoped && !observedInsetContent && !consumingSystemRecord &&
            !preservesWindowOrInsetProjection && originalDisplayGateMatches && gateAllowsWrite
        ) {
            ResourceProjectionPublication.publishDisplayDensity(
                packageName,
                routeGeneration,
                result.densityDpi,
                source.scope,
            )
        }
        val needsViewportUpdate =
            result.widthDp != originalWidthDp || result.heightDp != originalHeightDp ||
                    result.smallestWidthDp != originalSmallestWidthDp ||
                    (result.densityDpi > 0 && result.densityDpi != originalDensityDpi)
        if (needsViewportUpdate && !windowScoped && !consumingSystemRecord && gateAllowsWrite) {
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
         * A rejected gate must block every viewport write, not merely the
         * Configuration write below.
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
        if (!gateAllowsWrite) {
            // Font-scale work was already applied before route resolution. Do not publish a
            // rejected viewport result or mutate stored/callback metrics.
            applyScaledDensityIfChanged(metrics, config)
            return true
        }
        val sharedResult = trustedDisplayVirtualTarget
            ?: if (!windowScoped && observedInsetContent && packageName != null) {
                VirtualDisplayState.getForTarget(
                    packageName,
                    resolution.spec,
                    targetViewportWidth,
                    routeGeneration,
                )
            } else {
                VirtualDisplayPlan.derivePublishableResult(
                    originalWidthDp,
                    originalHeightDp,
                    originalSmallestWidthDp,
                    originalDensityDpi,
                    sourceWidthPx,
                    sourceHeightPx,
                    result.smallestWidthDp,
                )
            }
        val publishableSharedResult =
            if (windowScoped || observedInsetContent) null else sharedResult
        val canPublishFromResourcesImpl =
            !usesWindowLikeBorrow && !usesAppProcessWindowMetrics && shouldPublishResourcesImplResult(
                packageName,
                resolution,
                needsViewportUpdate,
            ) && !observedInsetContent && !consumingSystemRecord
        if (canPublishFromResourcesImpl && publishableSharedResult != null) {
            // A non-window route is the display publication boundary even when raw
            // Configuration evidence is stale. Keep the record discoverable by target.
            val publicationSource = if (source != null) {
                ViewportSourceSnapshot.displayInfo(
                    ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL,
                    source.widthDp,
                    source.heightDp,
                    source.smallestWidthDp,
                    source.densityDpi,
                    source.widthPx,
                    source.heightPx,
                )
            } else {
                source
            }
            ResourceProjectionPublication.publishVirtualDisplay(
                packageName,
                resolution,
                publicationSource,
                result,
                publishableSharedResult,
                originalSmallestWidthDp,
                targetViewportWidth,
                routeGeneration,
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
            val stableResult = if (packageName != null) {
                VirtualDisplayState.getStableTargetResult(
                    packageName,
                    resolution.spec,
                    originalSmallestWidthDp,
                    targetViewportWidth,
                    routeGeneration,
                )
            } else {
                null
            }
            if (usesWindowLikeBorrow
                && stableResult != null && stableResult.densityDpi > 0 && metrics != null
                && (originalWidthPixels <= 0 || originalHeightPixels <= 0 ||
                        (stableResult.widthPx == originalWidthPixels &&
                                stableResult.heightPx == originalHeightPixels))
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
                return false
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
                return false
            }
            applyScaledDensityIfChanged(metrics, config)
            return false
        }
        ResourceProjectionPublication.publishSettledTarget(
            packageName,
            routeGeneration,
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
            routeGeneration,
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
        return false
    }

    // This effect intentionally writes Android's actual framework metric field.
    @Suppress("DEPRECATION")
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
