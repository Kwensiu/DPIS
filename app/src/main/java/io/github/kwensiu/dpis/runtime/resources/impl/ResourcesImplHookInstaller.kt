package io.github.kwensiu.dpis.runtime.resources.impl

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.ProcessPerformanceOutcome
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.runtime.resources.ResourceProjectionCoordinator
import io.github.kwensiu.dpis.runtime.resources.ResourceProjectionEffects
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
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
    // ResourcesImpl and CompatibilityInfo are hidden framework hook targets with no public method equivalent.
    @Suppress("PrivateApi")
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: HookCapabilities,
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
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                "resources_impl_update_configuration",
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    val config = chain.getArg(0) as Configuration?
                    val metrics = chain.getArg(1) as DisplayMetrics?
                    recordConfigurationReplay(packageName, config)
                    recordReplayMetricsProbe(packageName, config, metrics, chain.thisObject)
                    val generation =
                        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
                    val identityBaseline = generation?.let {
                        ResourceProjectionRegistry.bind(
                            chain.thisObject,
                            packageName,
                            it,
                            config,
                            ResourcesImplStoredMetrics.snapshot(chain.thisObject),
                        )
                    }
                    if (viewportHandlingEnabled && identityBaseline == null) {
                        RuntimeHotPathEvents.countRouteOnce(
                            "resource_projection_baseline",
                            "rejected_geometry",
                            "resources_impl|" + packageName,
                            "package=" + packageName + ", source baseline is incomplete or inconsistent",
                        )
                    }
                    ResourcesMetricsReadReuse.invalidateConfigurationReads()
                    val viewportGateRejected = ResourceProjectionCoordinator.applyProduction(
                        packageName,
                        config,
                        metrics,
                        store,
                        policy,
                        viewportHandlingEnabled && identityBaseline != null,
                        chain.thisObject,
                    )
                    val result = chain.proceed()
                    recordReplayMetricsBoundary(
                        packageName,
                        config,
                        metrics,
                        chain.thisObject,
                        stage = "framework_after",
                    )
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
                    val storedMetricsApplied = applyStoredMetricsAfterUpdate(
                        chain.thisObject,
                        packageName,
                        config,
                        store,
                        policy,
                        viewportHandlingEnabled,
                        viewportGateRejected = viewportGateRejected,
                    )
                    recordReplayMetricsBoundary(
                        packageName,
                        config,
                        metrics,
                        chain.thisObject,
                        stage = "dpis_after",
                        storedMetricsApplied = storedMetricsApplied,
                    )
                    result
                })
            hookInstalled = true
            DpisLog.i("ResourcesImpl hook ready")
        }
    }

    /** Counts the replay decision and aggregates only capture-gated outcomes. */
    @JvmStatic
    fun recordConfigurationReplay(packageName: String?, config: Configuration?) {
        val captureActive = RuntimeTransport.isCaptureActive
        val startedAtNs = if (captureActive) System.nanoTime() else 0L
        val classification = classifyConfigurationReplay(packageName, config)
        if (classification == null) {
            if (captureActive) {
                val fontRoute = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.font
                when {
                    fontRoute == null -> recordReplaySkip(
                        packageName, startedAtNs, "skip_process_font_route_missing",
                        "process_font_route_missing",
                    )
                    !fontRoute.enabled -> recordReplaySkip(
                        packageName, startedAtNs, "skip_font_route_off", "font_route_off",
                    )
                    else -> recordReplaySkip(
                        packageName, startedAtNs, "skip_font_target_missing", "font_target_missing",
                    )
                }
            }
            return
        }
        RuntimeHotPathEvents.countRoute(REPLAY_ROUTE, classification)
        if (!captureActive) return
        val durationNs = System.nanoTime() - startedAtNs
        when (classification) {
            "null_config" -> RuntimeHotPathEvents.recordBodySampleWithOutcome(
                packageName,
                REPLAY_ROUTE,
                durationNs,
                "skip_null_config",
                ProcessPerformanceOutcome.SKIPPED,
                "null_config",
            )
            "font_already_target" -> RuntimeHotPathEvents.recordBodySampleWithOutcome(
                packageName,
                REPLAY_ROUTE,
                durationNs,
                "replay_classified",
                ProcessPerformanceOutcome.KEPT,
                outcomePath = "same_value_replay",
            )
            else -> RuntimeHotPathEvents.recordBodySample(
                packageName,
                REPLAY_ROUTE,
                durationNs,
                "rewrite_required",
            )
        }
    }

    private fun recordReplaySkip(
        packageName: String?,
        startedAtNs: Long,
        path: String,
        reason: String,
    ) {
        RuntimeHotPathEvents.recordBodySampleWithOutcome(
            packageName,
            REPLAY_ROUTE,
            System.nanoTime() - startedAtNs,
            path,
            ProcessPerformanceOutcome.SKIPPED,
            reason,
        )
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
        val arrivedAtTarget =
            kotlin.math.abs(config.fontScale - target) <= FontScaleOverride.EPSILON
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
        recordReplayMetricsBoundary(
            packageName,
            config,
            metrics,
            resourceScope,
            stage = "incoming",
        )
    }

    /**
     * Records the two ownership boundaries around framework updateConfiguration.
     *
     * The incoming object is the caller scratch metrics. The stored identity and value are read
     * after framework and after DPIS re-assertion, so one capture can distinguish an external
     * replacement from a failed DPIS write without changing the projection route.
     */
    @JvmStatic
    fun recordReplayMetricsBoundary(
        packageName: String?,
        config: Configuration?,
        incomingMetrics: DisplayMetrics?,
        resourceScope: Any?,
        stage: String,
        storedMetricsApplied: Boolean? = null,
    ) {
        if (!RuntimeTransport.isCaptureActive || config == null || incomingMetrics == null) return
        val stored = ResourcesImplStoredMetrics.peek(resourceScope)
        val incomingIdentity = System.identityHashCode(incomingMetrics)
        val storedIdentity = stored?.let(System::identityHashCode)
        val scope = Integer.toHexString(System.identityHashCode(resourceScope))
        val detail = buildString {
            append("package=$packageName, scope=$scope, stage=$stage")
            append(", configDpi=${config.densityDpi}, incomingDpi=${incomingMetrics.densityDpi}")
            append(", incomingIdentity=$incomingIdentity, storedIdentity=$storedIdentity")
            append(", sameIdentity=${storedIdentity == incomingIdentity}")
            append(", storedDpi=${stored?.densityDpi}")
            storedMetricsApplied?.let { append(", storedMetricsApplied=$it") }
        }
        RuntimeHotPathEvents.countRouteOnce(
            REPLAY_METRICS_BOUNDARY_ROUTE,
            "$stage|${config.densityDpi}|${incomingMetrics.densityDpi}|${stored?.densityDpi}",
            "$packageName|$scope|$detail",
            detail,
        )
        RuntimeHotPathEvents.event(
            packageName,
            "viewport",
            REPLAY_METRICS_BOUNDARY_ROUTE,
            stage,
            detail,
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
    ): Boolean {
        return ResourceProjectionCoordinator.apply(
            packageName,
            config,
            metrics,
            store,
            policy,
            viewportHandlingEnabled,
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
        viewportGateRejected: Boolean = false,
    ): Boolean {
        if (config == null || resourceScope == null) return false
        if (viewportGateRejected) {
            val storedMetrics = ResourcesImplStoredMetrics.peek(resourceScope) ?: return false
            return ResourceProjectionEffects.applyScaledDensityIfChanged(storedMetrics, config)
        }
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            ?: return false
        val decision = ResourceProjectionRegistry.decisionForResource(
            resourceScope,
            resourceScope,
            packageName,
            generation,
        )
        if (decision != null) {
            return ResourcesImplProjectionWriter.applyMain(
                resourceScope, decision, config.fontScale, null, null,
            )
        }
        /**
         * Re-asserts the settled density after a framework metrics replacement.
         *
         * WHAT IT IS FOR. updateConfiguration installs the caller scratch DisplayMetrics as this
         * ResourcesImpl stored metrics, restoring the physical density. In COMPAT the
         * Configuration keeps that physical density on purpose (apps comparing it restart), so
         * the metrics field is the only place the projection survives, and this branch used to
         * skip COMPAT entirely, leaving mMetrics physical until the next getter repaired it.
         *
         * WHY IT MATTERS BEYOND CORRECTNESS. Resources.Theme keys its attribute cache on the
         * metrics density. Leaving 480 and repairing to 436 on the next read makes the same
         * ResourcesImpl alternate between two densities, so every Theme lookup misses and
         * re-parses, and QQ RFW_AsyncInflate threads serialize on obtainStyledAttributes.
         * Measured with a 10-swipe scroll: dropped frames 36.5% -> 6.5% when the read route closed.
         *
         * WHY THE CONFIGURATION DENSITY STAYS config.densityDpi. Only the metrics field is
         * corrected here; the Configuration density is untouched so the restart guard stays happy.
         *
         * WHEN TO OVERTURN. Drop this branch if the framework stops replacing stored metrics in
         * updateConfiguration, or if the settled target proves unreliable across generations;
         * fall back to the previous COMPAT skip in that case.
         */
        val settled = SettledResourceState.settledTargetFor(packageName, generation)
        if (settled != null && settled.densityDpi > 0) {
            val targetSpec = ProcessRuntimeSnapshotRegistry.forPackage(packageName)
                ?.viewport?.targetSpec
            val scope = if (ViewportConfigurationScope.isWindowScoped(config)) {
                ViewportSourceSnapshot.SCOPE_WINDOW
            } else {
                ViewportSourceSnapshot.SCOPE_DISPLAY
            }
            val currentProjection = ResourceProjectionState.projectedConfigurationForRoute(
                packageName,
                generation,
                targetSpec,
                scope,
                config,
            )
            return ResourcesImplProjectionWriter.applySettledAfterUpdate(
                resourceScope,
                settled.densityDpi,
                config.fontScale,
                configuration = config,
                // Only a recorded projection or a positive Configuration density establishes
                // the dp-to-pixel geometry. A settled target alone is not provenance.
                configurationPixelDensityDpi = currentProjection?.pixelDensityDpi
                    ?: config.densityDpi.takeIf { it > 0 },
            )
        }
        val compatRoute = viewportHandlingEnabled &&
                ViewportModePolicy.resolve(policy, store, packageName) == ViewportApplyMode.COMPAT
        return !compatRoute && ResourcesImplProjectionWriter.applyMain(
            resourceScope, config.densityDpi, config.fontScale, configuration = config,
         )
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
        ResourceProjectionCoordinator.applyForTest(
            packageName,
            config,
            metrics,
            store,
            windowScoped,
            viewportHandlingEnabled,
            resourceScope ?: config,
        )
    }

    @JvmStatic
    fun shouldPublishResourcesImplResultForTest(
        packageName: String?,
        resolution: ViewportTargetResolution?,
        needsViewportUpdate: Boolean,
    ): Boolean = ResourceProjectionCoordinator.shouldPublishResourcesImplResultForTest(
        packageName, resolution, needsViewportUpdate,
    )

    private const val REPLAY_ROUTE = "resources_impl.replay"
    private const val REPLAY_METRICS_PROBE_ROUTE = "resources_impl.replay_metrics"
    private const val REPLAY_METRICS_BOUNDARY_ROUTE = "resources_impl.replay_metrics_boundary"
}
