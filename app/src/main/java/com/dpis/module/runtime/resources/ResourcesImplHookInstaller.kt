package com.dpis.module.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.hookapi.ModernApiCapabilities
import com.dpis.module.viewport.ResourcesMetricsReadReuse
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportModePolicy
import com.dpis.module.viewport.runtime.ResourceProjectionRegistry
import com.dpis.module.viewport.runtime.ResourceProjectionScope
import com.dpis.module.viewport.ViewportTargetResolution
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.Hooker
import kotlin.concurrent.Volatile

object ResourcesImplHookInstaller {
    @Volatile
    private var hookInstalled = false

    @JvmStatic
    fun resetForHotReload() {
        hookInstalled = false
        ResourcesMetricsReadReuse.clearForTest()
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun install(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: ModernApiCapabilities,
        viewportHandlingEnabled: Boolean = true,
    ) {
        if (hookInstalled) {
            return
        }
        synchronized(ResourcesImplHookInstaller::class.java) {
            if (hookInstalled) {
                return
            }
            val bootClassLoader = ClassLoader.getSystemClassLoader()
            val resourcesImplClass = Class.forName(
                "android.content.res.ResourcesImpl", false, bootClassLoader,
            )
            val compatibilityInfoClass = Class.forName(
                "android.content.res.CompatibilityInfo", false, bootClassLoader,
            )
            val method = resourcesImplClass.getDeclaredMethod(
                "updateConfiguration", Configuration::class.java, DisplayMetrics::class.java,
                compatibilityInfoClass,
            )
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE),
                "resources_impl_update_configuration",
            )
                .intercept(Hooker { chain: XposedInterface.Chain? ->
                    val config = chain!!.getArg(0) as Configuration?
                    val metrics = chain.getArg(1) as DisplayMetrics?
                    recordConfigurationReplay(packageName, config)
                    recordReplayMetricsProbe(packageName, config, metrics, chain.thisObject)
                    val identityBaseline = ResourceProjectionRegistry.bind(
                        chain.thisObject,
                        packageName,
                        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
                        config,
                        ResourcesImplStoredMetrics.snapshot(chain.thisObject),
                        ResourceProjectionScope.UNKNOWN,
                    )
                    if (viewportHandlingEnabled && identityBaseline == null) {
                        RuntimeHotPathEvents.countRouteOnce(
                            "resource_projection_baseline",
                            "rejected_geometry",
                            "resources_impl|" + packageName,
                            "package=" + packageName + ", source baseline is incomplete or inconsistent",
                        )
                    }
                    ResourcesMetricsReadReuse.invalidateConfigurationReads()
                    ResourcesImplOverrideEngine.applyProduction(
                        packageName,
                        config,
                        metrics,
                        store,
                        policy,
                        viewportHandlingEnabled && identityBaseline != null,
                        chain.thisObject,
                    )
                    val result = chain.proceed()
                    /**
                     * Re-assert the density after the framework has finished.
                     *
                     * WHAT IT IS FOR. `updateConfiguration` replaces the `DisplayMetrics`
                     * this `ResourcesImpl` hands to readers with the instance the caller
                     * passed in. Anything written to the stored field before the call is
                     * discarded with the object that carried it.
                     *
                     * WHY IT HAS TO RUN HERE. `applyProduction` above still has to run
                     * before the call, because it rewrites the `Configuration` the framework
                     * is about to apply. The metrics write therefore cannot happen in the
                     * same place: on 2026-11-18 a compat capture showed the stored metrics at
                     * a density different from the selected target while the
                     * projected configuration said 404dpi, so the caller's value survived and
                     * the projection did not.
                     *
                     * WHEN TO OVERTURN. When the framework stops replacing the metrics
                     * instance during `updateConfiguration`, the pre-call write is enough and
                     * this block becomes a no-op that can be deleted.
                     */
                    ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
                        chain.thisObject,
                        packageName,
                        config,
                        store,
                        policy,
                        viewportHandlingEnabled,
                    )
                    result
                })
            hookInstalled = true
            DpisLog.i("ResourcesImpl hook ready")
        }
    }

    /**
     * Diagnostic-only classification of one `updateConfiguration` entry.
     *
     * Records whether the incoming configuration already carries the target font scale, so a
     * capture can answer "did DPIS have to change anything on this replay" without guessing from
     * hook microseconds. Counting only happens while a capture is active and only increments
     * LongAdders, so the normal runtime cost is a single volatile read.
     */
    @JvmStatic
    fun recordConfigurationReplay(packageName: String?, config: Configuration?) {
        val classification = classifyConfigurationReplay(packageName, config) ?: return
        RuntimeHotPathEvents.countRoute(REPLAY_ROUTE, classification)
    }

    /**
     * Returns the replay classification, or null when this package has no font target to compare
     * against. Null means "not applicable", never "no rewrite needed".
     */
    @JvmStatic
    fun classifyConfigurationReplay(packageName: String?, config: Configuration?): String? {
        if (config == null) return "null_config"
        val target = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.font
            ?.takeIf { it.enabled }
            ?.targetFactor
            ?: return null
        if (target <= 0f) return null
        val arrivedAtTarget = kotlin.math.abs(config.fontScale - target) <= FontScaleOverride.EPSILON
        return if (arrivedAtTarget) "font_already_target" else "font_needs_rewrite"
    }

    /**
     * Records the metrics triple that arrives with one `updateConfiguration` call.
     *
     * A density the incoming configuration does not describe can only be produced by a writer
     * outside this route. Logging the first occurrence of each distinct `(config dpi, metrics
     * dpi)` pair shows whether such a state ever passes through this hook at all, which the
     * lifecycle snapshots alone cannot establish.
     */
    @JvmStatic
    fun recordReplayMetricsProbe(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        resourceScope: Any?,
    ) {
        if (config == null || metrics == null) return
        val scope = Integer.toHexString(System.identityHashCode(resourceScope))
        val state = "configDpi=${config.densityDpi},fontScale=${config.fontScale}," +
            "metrics=${metrics.densityDpi}/${metrics.density}/${metrics.scaledDensity}"
        RuntimeHotPathEvents.countRouteOnce(
            REPLAY_METRICS_PROBE_ROUTE,
            "${config.densityDpi}->${metrics.densityDpi}",
            "$packageName|$scope|$state",
            "package=$packageName, scope=$scope, $state",
        )
    }

    @JvmStatic
    @JvmOverloads
    fun applyDensityOverride(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = null,
        viewportHandlingEnabled: Boolean = true,
        resourceScope: Any? = null,
    ) {
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        val baseline = ResourceProjectionRegistry.bind(
            resourceScope,
            packageName,
            generation,
            config,
            ResourcesImplStoredMetrics.snapshot(resourceScope),
            ResourceProjectionScope.UNKNOWN,
        )
        val compatRoute = viewportHandlingEnabled &&
            ViewportModePolicy.resolve(policy, store, packageName) == ViewportApplyMode.COMPAT
        val allowViewportProjection = !compatRoute || baseline != null
        if (compatRoute && !allowViewportProjection) {
            RuntimeHotPathEvents.countRouteOnce(
                "resource_projection_baseline",
                "rejected_geometry",
                "legacy|" + packageName,
                "package=" + packageName + ", shared source baseline unavailable",
            )
        }
        ResourcesImplOverrideEngine.apply(
            packageName,
            config,
            metrics,
            store,
            policy,
            viewportHandlingEnabled && allowViewportProjection,
            resourceScope,
        )
    }

    @JvmStatic
    fun applyStoredMetricsAfterUpdate(
        resourceScope: Any?,
        packageName: String?,
        config: Configuration?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        viewportHandlingEnabled: Boolean,
    ): Boolean {
        if (config == null || resourceScope == null) return false
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        val decision = ResourceProjectionRegistry.decisionForResource(
            resourceScope,
            packageName,
            generation,
        )
        if (decision != null) {
            return ResourcesImplStoredMetrics.applyDecision(resourceScope, decision, config.fontScale)
        }
        val compatRoute = viewportHandlingEnabled &&
            ViewportModePolicy.resolve(policy, store, packageName) == ViewportApplyMode.COMPAT
        return if (compatRoute) {
            false
        } else {
            ResourcesImplStoredMetrics.apply(resourceScope, config.densityDpi, config.fontScale)
        }
    }

    @JvmStatic
    fun applyDensityOverrideForTest(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        windowScoped: Boolean,
        viewportHandlingEnabled: Boolean = true,
        resourceScope: Any? = null,
    ) {
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        val baseline = ResourceProjectionRegistry.bind(
            resourceScope,
            packageName,
            generation,
            config,
            ResourcesImplStoredMetrics.snapshot(resourceScope),
            if (windowScoped) ResourceProjectionScope.WINDOW else ResourceProjectionScope.DISPLAY,
        )
        val compatRoute = viewportHandlingEnabled &&
            ViewportModePolicy.resolve(null, store, packageName) == ViewportApplyMode.COMPAT
        ResourcesImplOverrideEngine.applyForTest(
            packageName,
            config,
            metrics,
            store,
            windowScoped,
            viewportHandlingEnabled && (!compatRoute || baseline != null),
            resourceScope,
        )
    }

    @JvmStatic
    fun shouldPublishResourcesImplResultForTest(
        packageName: String?,
        resolution: ViewportTargetResolution?,
        needsViewportUpdate: Boolean,
    ): Boolean = ResourcesImplOverrideEngine.shouldPublishResourcesImplResultForTest(
        packageName, resolution, needsViewportUpdate,
    )

    private const val REPLAY_ROUTE = "resources_impl.replay"
    private const val REPLAY_METRICS_PROBE_ROUTE = "resources_impl.replay_metrics"
}
