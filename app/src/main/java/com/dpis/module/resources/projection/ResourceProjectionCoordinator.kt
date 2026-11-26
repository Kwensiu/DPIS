package com.dpis.module.resources.projection

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.resources.diagnostics.ResourceProjectionDiagnostics
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.RelativeViewportOwnership
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.policy.ConfigurationTransientPolicy

object ResourceProjectionCoordinator {
    init {
        ResourceProjectionDiagnostics.loaded()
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
            ResourceProjectionDiagnostics.configMissing(packageName)
            return
        }
        ResourceProjectionDiagnostics.recordBefore(packageName, resourceScope, config, metrics)
        if (ConfigurationTransientPolicy.isTransient(config)) {
            ResourceProjectionDiagnostics.transientConfiguration(packageName, config)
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
        val configurationAlreadyCarriesTarget = !(runtimeViewport?.owner == RuntimeOwner.APP_PROCESS &&
                runtimeViewport.mode == ViewportApplyMode.COMPAT) && RelativeViewportOwnership.configurationAlreadyCarriesTarget(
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
             * On device this branch handled 65 of 68 QQ calls: the configuration read
             * `404` on 66 of them and the density never reached a reader.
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
            return
        }
        ResourceProjectionDiagnostics.gatePassed(owner)
        if (!ViewportConfigurationScope.isValidDisplayConfiguration(config)) {
            ResourceProjectionDiagnostics.invalidDisplayConfiguration(packageName, config)
            return
        }
        val callback =
            ResourceProjectionCallback(config, metrics, resourceScope, fontScale, fontScaleApplied)
        val environment = ResourceProjectionEnvironment(
            packageName,
            store,
            policy,
            runtimeViewport,
            windowScopedOverride,
            deriveCompatTargetLocally,
        )
        val route = ResourceProjectionRouteResolver.resolve(callback, environment) ?: return
        ResourceProjectionEffects.apply(callback, environment, route)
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
