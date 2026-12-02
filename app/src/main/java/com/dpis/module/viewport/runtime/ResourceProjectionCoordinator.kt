package com.dpis.module.viewport.runtime


import android.content.res.Configuration
import android.graphics.Rect
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.resources.diagnostics.ResourceProjectionDiagnostics
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.RelativeViewportOwnership
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.platform.resources.impl.ResourcesImplProjectionWriter
import com.dpis.module.viewport.policy.ConfigurationTransientPolicy
import com.dpis.module.viewport.state.ResourceProjectionRegistry
import com.dpis.module.viewport.state.VirtualDisplayState
import com.dpis.module.viewport.window.WindowBoundsState

object ResourceProjectionCoordinator {
    init {
        ResourceProjectionDiagnostics.loaded()
    }

    /**
     * Legacy and modern entries share one coordinator-resolved target and evidence set.
     */
    fun apply(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = null,
        viewportHandlingEnabled: Boolean = true,
        resourceScope: Any? = null,
    ): Boolean = applyDensityOverride(
        packageName,
        config,
        metrics,
        store,
        policy,
        null,
        viewportHandlingEnabled,
        resourceScope,
    )

    /**
     * Modern `ResourcesImpl.updateConfiguration` entry. The hook passes
     * `chain.thisObject` as [resourceScope] and takes the target from the resolved
     * record instead of re-deriving a compatible width. Legacy uses [apply].
     */
    fun applyProduction(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = null,
        viewportHandlingEnabled: Boolean = true,
        resourceScope: Any? = null,
    ): Boolean = applyDensityOverride(
        packageName, config, metrics, store, policy, null,
        viewportHandlingEnabled, resourceScope,
    )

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
            resourceScope ?: config,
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
    ): Boolean {
        var packageName = packageName
        var store = store
        packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(store, packageName)
        store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(store, packageName)
        if (config == null) {
            ResourceProjectionDiagnostics.configMissing(packageName)
            return false
        }
        ResourceProjectionDiagnostics.recordBefore(packageName, resourceScope, config, metrics)
        if (ConfigurationTransientPolicy.isTransient(config)) {
            ResourceProjectionDiagnostics.transientConfiguration(packageName, config)
            return false
        }
        val viewportDisabled = !viewportHandlingEnabled
        val runtimeViewport = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport
        val owner = runtimeViewport?.owner ?: RuntimeOwner.UNRESOLVED
        val fontScale = FontScaleOverride.resolveForResources(store, packageName, config.fontScale)
        val fontScaleApplied = FontScaleOverride.applyToConfiguration(config, fontScale)
        if (metrics != null && (metrics.widthPixels <= 0 || metrics.heightPixels <= 0)) {
            ResourceProjectionEffects.applyScaledDensityIfChanged(metrics, config)
            ResourceProjectionDiagnostics.invalidDisplayConfiguration(packageName, config)
            return false
        }
        val routeGeneration = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
        val published =
            if (packageName != null && runtimeViewport?.targetSpec != null && routeGeneration != null) {
                VirtualDisplayState.findDisplayRecordForTarget(
                    packageName,
                    runtimeViewport.targetSpec,
                    includeSystemServer = true,
                    routeGeneration = routeGeneration,
                )?.virtualDisplayResult
            } else {
                null
            }
        if (windowScopedOverride != true && metrics != null &&
            metrics.widthPixels > 0 && metrics.heightPixels > 0 &&
            published != null &&
            config.screenWidthDp == published.widthDp &&
            config.screenHeightDp == published.heightDp &&
            config.smallestScreenWidthDp == published.smallestWidthDp &&
            published.densityDpi != config.densityDpi &&
            (published.widthPx != metrics.widthPixels ||
                    published.heightPx != metrics.heightPixels)
        ) {
            ResourceProjectionDiagnostics.invalidDisplayConfiguration(packageName, config)
            return false
        }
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
        val configurationAlreadyCarriesTarget = windowScopedOverride == null &&
                !(runtimeViewport?.appProcessProjectionCandidate == true) &&
                RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                    store,
                    packageName,
                    policy,
                    config
                )
        val systemServerOwnsThisConfiguration =
            runtimeOwnsViewport && configurationAlreadyCarriesTarget
        if (viewportDisabled || systemServerOwnsThisConfiguration) {
            ResourceProjectionDiagnostics.gateEarlyReturn(viewportDisabled, owner)
            /**
             * The configuration already carries the published result, so this callback
             * does not re-project it. The stored metrics still have to agree with the
             * configuration: `updateConfiguration` receives a scratch `DisplayMetrics`, so
             * reaching only that argument leaves `Resources.getDisplayMetrics()` reporting
             * the physical density while the configuration reports the projection.
             *
             * The stored-metrics writer remains necessary because updateConfiguration receives
             * a scratch DisplayMetrics object rather than the ResourcesImpl stored metrics.
             */
            val deferredDensityDpi = if (config.densityDpi > 0) {
                config.densityDpi
            } else {
                metrics?.densityDpi ?: 0
            }
            ResourceProjectionDiagnostics.deferredStoredMetricsApplied(
                ResourcesImplProjectionWriter.applyDeferred(
                    resourceScope,
                    deferredDensityDpi,
                    config.fontScale,
                ),
            )
            ResourceProjectionEffects.applyScaledDensityIfChanged(metrics, config)
            return false
        }
        ResourceProjectionDiagnostics.gatePassed(owner)
        if (!ViewportConfigurationScope.isValidDisplayConfiguration(config)) {
            ResourceProjectionDiagnostics.invalidDisplayConfiguration(packageName, config)
            return false
        }
        val recordedWindowBounds = WindowBoundsState.currentWindowBounds(packageName)
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
        val identityBaseline =
            if (resourceScope != null && generation != null && recordedWindowBounds == null) {
                ResourceProjectionRegistry.baselineFor(resourceScope, packageName, generation)
            } else {
                null
            }
        val sourceConfiguration = identityBaseline?.let { baseline ->
            Configuration(config).apply {
                screenWidthDp = baseline.widthDp
                screenHeightDp = baseline.heightDp
                smallestScreenWidthDp = baseline.smallestWidthDp
                densityDpi = baseline.configurationDensityDpi
            }
        } ?: config
        val sourceMetrics = identityBaseline?.let { baseline ->
            DisplayMetrics().apply {
                widthPixels = baseline.widthPx
                heightPixels = baseline.heightPx
                densityDpi = baseline.metricsDensityDpi
                density = densityDpi / 160f
                scaledDensity = density
            }
        } ?: metrics
        val source = ViewportSourceSnapshot.fromConfiguration(
            ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL,
            sourceConfiguration,
            sourceMetrics,
            recordedWindowBounds?.let { Rect(0, 0, it.width, it.height) },
        )
        val resolution = TargetViewportWidthResolver.resolve(store, packageName, source)
        val systemDisplayRecord = if (
            owner == RuntimeOwner.SYSTEM_SERVER ||
                (owner == RuntimeOwner.UNRESOLVED &&
                        runtimeViewport?.mode == ViewportApplyMode.SYSTEM)
        ) {
            resolution.record?.takeIf {
                it.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
                        it.displayScoped() && it.routeGeneration == routeGeneration
            } ?: if (
                packageName != null && runtimeViewport?.targetSpec != null && routeGeneration != null
            ) {
                VirtualDisplayState.findDisplayRecordForTarget(
                    packageName,
                    runtimeViewport.targetSpec,
                    includeSystemServer = true,
                    routeGeneration = routeGeneration,
                )?.takeIf {
                    it.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER
                }
            } else {
                null
            }
        } else {
            null
        }
        val callback =
            ResourceProjectionCallback(config, metrics, resourceScope, fontScale, fontScaleApplied)
        val environment = ResourceProjectionEnvironment(
            packageName = packageName,
            store = store,
            policy = policy,
            runtimeViewport = runtimeViewport,
            windowScopedOverride = windowScopedOverride,
            source = source,
            resolution = resolution,
            systemDisplayRecord = systemDisplayRecord,
        )
        val route = ResourceProjectionRouteResolver.resolve(callback, environment) ?: return false
        return ResourceProjectionEffects.apply(callback, environment, route)
    }

    internal fun shouldAcceptDisplayResultForMetricsForTest(
        result: ViewportOverride.Result?,
        widthPixels: Int,
        heightPixels: Int,
    ): Boolean = ResourceProjectionGeometry.acceptsDisplayResult(result, widthPixels, heightPixels)

    internal fun shouldRejectSystemMarkerForMetricsForTest(
        reason: String?,
        result: ViewportOverride.Result?,
        widthPixels: Int,
        heightPixels: Int,
        publishedWidthPixels: Int? = null,
        publishedHeightPixels: Int? = null,
    ): Boolean = ResourceProjectionGeometry.rejectsSystemMarker(
        reason, result, widthPixels, heightPixels, publishedWidthPixels, publishedHeightPixels,
    )

    fun shouldPublishResourcesImplResultForTest(
        packageName: String?,
        resolution: ViewportTargetResolution?,
        needsViewportUpdate: Boolean,
    ): Boolean = ResourceProjectionEffects.shouldPublishResourcesImplResult(
        packageName, resolution, needsViewportUpdate,
    )
}
