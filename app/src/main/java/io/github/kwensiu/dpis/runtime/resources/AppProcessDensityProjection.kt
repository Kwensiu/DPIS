package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.diagnostics.viewport.ViewportRuntimeAudit
import io.github.kwensiu.dpis.viewport.EffectiveModeResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.BaselineKey
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.ConfigurationBaseline
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.ConfigurationSource
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.MetricsBaseline
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.RouteSnapshot
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import java.util.concurrent.ConcurrentHashMap

object AppProcessDensityProjection {
    data class ViewportRouteContext(
        val packageName: String,
        val generation: Long,
        val owner: RuntimeOwner,
        val mode: String,
        val targetSpec: ViewportTargetSpec,
        val requestedMode: String = mode,
        val autoFallbackAllowed: Boolean = false,
    ) {
        val appProcessProjectionCandidate: Boolean
            get() = (owner == RuntimeOwner.APP_PROCESS && mode == ViewportApplyMode.COMPAT) ||
                    (owner == RuntimeOwner.UNRESOLVED && autoFallbackAllowed)
    }

    /** Returns the target width from the settled projection or its recorded DISPLAY baseline. */
    @JvmStatic
    fun targetSmallestWidthDpFor(packageName: String?, generation: Long): Int? {
        if (packageName.isNullOrBlank()) return null
        SettledResourceState.settledTargetFor(packageName, generation)
            ?.smallestWidthDp
            ?.takeIf { it > 0 }
            ?.let { return it }
        return ResourceProjectionState.configurationBaselineByScope.entries
            .firstOrNull { (key, baseline) ->
                key.packageName == packageName &&
                    key.scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
                    baseline.generation == generation
            }
            ?.let { (_, baseline) ->
                targetSmallestWidthDp(baseline.targetSpec, baseline.source.smallestWidthDp)
            }
    }

    @JvmStatic
    fun registerDisplayBaseline(
        packageName: String,
        generation: Long,
        targetSpec: ViewportTargetSpec,
        config: Configuration,
        metrics: DisplayMetrics,
        scopeIdentity: Any? = null,
    ) {
        if (!ProjectionSources.isValidConfigurationSource(config) ||
            !ResourcesMetricsReadReuse.isValidViewportSource(metrics)
        ) return
        val key = BaselineKey(packageName, ViewportSourceSnapshot.SCOPE_DISPLAY, scopeIdentity)
        ResourceProjectionState.configurationBaselineByScope[key] = ConfigurationBaseline(
            generation, targetSpec, ConfigurationSource.from(config),
        )
        sourceSmallestWidthDp(metrics)?.let { smallestWidthDp ->
            ResourceProjectionState.metricsBaselineByScope[key] = MetricsBaseline(
                generation, targetSpec, metrics.densityDpi, smallestWidthDp,
                metrics.widthPixels, metrics.heightPixels,
            )
        }
    }
    /**
     * This compatibility query reads the null-identity baseline. Identity-bound projection
     * uses its own baseline; using a projected density as source would compound scaling.
     */
    @JvmStatic
    fun sourceDensityDpiFor(
        packageName: String?,
        scope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ): Int? {
        if (packageName.isNullOrBlank()) return null
        val baseline =
            ResourceProjectionState.metricsBaselineByScope[BaselineKey(packageName, scope)]
                ?: return null
        return baseline.sourceDensityDpi.takeIf { it > 0 }
    }

    private val fallbackRoutesByPackage = ConcurrentHashMap<String, RouteSnapshot>()

    @JvmStatic
    fun applyConfiguration(
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        scope: String = ViewportSourceSnapshot.SCOPE_UNKNOWN,
        scopeIdentity: Any? = null,
        frozenRoute: ViewportRouteContext? = null,
    ): Boolean {
        if (config == null || packageName.isNullOrBlank() || store == null) return false
        if (!ProjectionSources.isValidConfigurationSource(config)) {
            ProjectionSources.recordInvalidSource(packageName, scope, "configuration")
            return false
        }
        val route = frozenRoute?.toSnapshot() ?: routeSnapshot(store, packageName, policy)
        return ConfigurationProjection.apply(
            config, packageName, store, policy, scope, scopeIdentity, frozenRoute, route,
        )
    }

    @JvmStatic
    fun applyMetrics(
        metrics: DisplayMetrics?,
        packageName: String?,
        store: DpisConfigStore?,
        fontScale: Float? = null,
        policy: HookRuntimePolicy? = null,
        scope: String = ViewportSourceSnapshot.SCOPE_UNKNOWN,
        scopeIdentity: Any? = null,
        frozenRoute: ViewportRouteContext? = null,
    ): Boolean {
        if (metrics == null || packageName.isNullOrBlank() || store == null) return false
        if (!ResourcesMetricsReadReuse.isValidViewportSource(metrics)) {
            ProjectionSources.recordInvalidSource(packageName, scope, "metrics")
            return false
        }
        val route = frozenRoute?.toSnapshot() ?: routeSnapshot(store, packageName, policy)
        return MetricsProjection.apply(
            metrics,
            packageName,
            store,
            fontScale,
            policy,
            scope,
            scopeIdentity,
            frozenRoute,
            route,
        )
    }

    @JvmStatic
    fun targetSmallestWidthDp(
        targetSpec: ViewportTargetSpec?,
        sourceSmallestWidthDp: Int,
    ): Int? = ProjectionSources.targetSmallestWidthDp(targetSpec, sourceSmallestWidthDp)

    @JvmStatic
    fun sourceSmallestWidthDp(metrics: DisplayMetrics?): Int? =
        ProjectionSources.sourceSmallestWidthDp(metrics)

    @JvmStatic
    fun freezeRoute(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): ViewportRouteContext? {
        if (store == null || packageName.isNullOrBlank()) return null
        return routeSnapshot(store, packageName, policy).let {
            ViewportRouteContext(
                packageName, it.generation, it.owner, it.mode, it.targetSpec,
                it.requestedMode, it.autoFallbackAllowed,
            )
        }
    }

    private fun routeSnapshot(
        store: DpisConfigStore,
        packageName: String,
        policy: HookRuntimePolicy?,
    ): RouteSnapshot {
        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.let { snapshot ->
            return RouteSnapshot(
                targetSpec = snapshot.viewport.targetSpec,
                mode = snapshot.viewport.mode,
                generation = snapshot.generation,
                owner = snapshot.viewport.owner,
                requestedMode = snapshot.viewport.requestedMode,
                autoFallbackAllowed = snapshot.viewport.autoFallbackAllowed,
            )
        }
        fallbackRoutesByPackage[packageName]?.let { return it }
        val systemHooksEnabled = policy?.systemServerHooksEnabled ?: store.isSystemServerHooksEnabled()
        val requestedMode = store.getTargetViewportApplyMode(packageName)
        val mode = EffectiveModeResolver.resolveViewportMode(
            requestedMode,
            systemHooksEnabled,
        )
        val resolved = RouteSnapshot(
            targetSpec = store.getTargetViewportSpec(packageName),
            mode = mode,
            generation = 0L,
            owner = if (mode == ViewportApplyMode.SYSTEM) {
                RuntimeOwner.UNRESOLVED
            } else {
                RuntimeOwner.APP_PROCESS
            },
            requestedMode = ViewportApplyMode.normalize(requestedMode),
            autoFallbackAllowed =
                ViewportApplyMode.normalize(requestedMode) == ViewportApplyMode.AUTO &&
                        mode == ViewportApplyMode.SYSTEM,
        )
        return fallbackRoutesByPackage.putIfAbsent(packageName, resolved) ?: resolved
    }

    @JvmStatic
    fun isCompatRoute(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): Boolean {
        return !(store == null || packageName.isNullOrBlank()) &&
                routeSnapshot(store, packageName, policy).let {
                    it.mode == ViewportApplyMode.COMPAT || it.autoFallbackAllowed
                }
    }

    @JvmStatic
    fun shouldProbeSystemServerOwnership(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): Boolean {
        if (store == null || packageName.isNullOrBlank()) return false
        val route = routeSnapshot(store, packageName, policy)
        return route.mode == ViewportApplyMode.SYSTEM && route.targetSpec.isRelativeScale()
    }

    @JvmStatic
    fun resetForHotReload() {
        ResourceProjectionState.configurationProjectionByScope.clear()
        ResourceProjectionState.metricsProjectionByScope.clear()
        ResourceProjectionState.configurationBaselineByScope.clear()
        ResourceProjectionState.metricsBaselineByScope.clear()
        fallbackRoutesByPackage.clear()
        ResourceProjectionState.lastRejectedMetricsSourceByPackage.clear()
        SettledResourceState.clearForHotReload()
        ViewportRuntimeAudit.resetForHotReload()
    }

    @JvmStatic
    fun resetForTest() {
        ResourceProjectionState.configurationProjectionByScope.clear()
        ResourceProjectionState.metricsProjectionByScope.clear()
        ResourceProjectionState.configurationBaselineByScope.clear()
        ResourceProjectionState.metricsBaselineByScope.clear()
        fallbackRoutesByPackage.clear()
        ResourceProjectionState.lastRejectedMetricsSourceByPackage.clear()
        SettledResourceState.clearForTest()
        ViewportRuntimeAudit.resetForTest()
    }

    private fun ViewportRouteContext.toSnapshot() = RouteSnapshot(
        targetSpec = targetSpec,
        mode = mode,
        generation = generation,
        owner = owner,
        requestedMode = requestedMode,
        autoFallbackAllowed = autoFallbackAllowed,
    )
}
