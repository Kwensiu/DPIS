package com.dpis.module.viewport

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DensityWriteTrace
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** App-process DPI projection shared by compat and system fallback paths. */
object AppProcessDensityProjection {
    private val lastMetricsTargetByPackage = ConcurrentHashMap<String, Int>()

    @JvmStatic
    fun applyConfiguration(
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
    ): Boolean {
        if (config == null || packageName.isNullOrBlank() || store == null) return false
        val route = routeSnapshot(store, packageName, policy)
        if (!shouldApplyConfiguration(store, packageName, policy, config, route)) return false
        val targetDensityDpi = targetDensityDpi(
            route.targetSpec,
            config.densityDpi,
            config.smallestScreenWidthDp,
        ) ?: return false
        if (config.densityDpi == targetDensityDpi) {
            return true
        }
        if (config.densityDpi > 0 && config.densityDpi != targetDensityDpi) {
            val scale = config.densityDpi.toFloat() / targetDensityDpi
            config.screenWidthDp = scaleDp(config.screenWidthDp, scale)
            config.screenHeightDp = scaleDp(config.screenHeightDp, scale)
            config.smallestScreenWidthDp = scaleDp(config.smallestScreenWidthDp, scale)
        }
        DensityWriteTrace.instant("config_projection", targetDensityDpi, "from=${config.densityDpi}")
        config.densityDpi = targetDensityDpi
        return true
    }

    @JvmStatic
    fun applyMetrics(
        metrics: DisplayMetrics?,
        packageName: String?,
        store: DpisConfigStore?,
        fontScale: Float? = null,
        policy: HookRuntimePolicy? = null,
    ): Boolean {
        if (metrics == null || packageName.isNullOrBlank() || store == null) return false
        val route = routeSnapshot(store, packageName, policy)
        if (route.mode == ViewportApplyMode.SYSTEM) {
            val systemServerTargetDensityDpi =
                RelativeViewportOwnership.systemServerWindowMetricsTargetDpi(
                    store,
                    packageName,
                    metrics.densityDpi,
                    metrics.widthPixels,
                    metrics.heightPixels,
                    policy,
                )
            if (systemServerTargetDensityDpi != null) {
                val resolvedFontScale = fontScale?.takeIf { it > 0f } ?: if (metrics.density > 0f) {
                    metrics.scaledDensity / metrics.density
                } else {
                    1f
                }
                metrics.densityDpi = systemServerTargetDensityDpi
                metrics.density = systemServerTargetDensityDpi /
                    DisplayMetrics.DENSITY_DEFAULT.toFloat()
                metrics.scaledDensity = metrics.density * resolvedFontScale
                return true
            }
        }
        if (!shouldApplyMetrics(store, packageName, metrics, route, policy)) return false
        val sourceDensityDpi = metrics.densityDpi
        val sourceSmallestWidthDp = sourceSmallestWidthDp(metrics) ?: return false
        val cacheKey = packageName + ":" + route.targetSpec
        val targetDensityDpi = lastMetricsTargetByPackage[cacheKey]
            ?: targetDensityDpi(
                route.targetSpec,
                sourceDensityDpi,
                sourceSmallestWidthDp,
            ) ?: return false
        if (metrics.densityDpi == targetDensityDpi) {
            val resolvedFontScale = fontScale?.takeIf { it > 0f }
            if (resolvedFontScale != null && metrics.density > 0f) {
                metrics.scaledDensity = metrics.density * resolvedFontScale
            }
            return true
        }
        val resolvedFontScale = fontScale?.takeIf { it > 0f } ?: if (metrics.density > 0f) {
            metrics.scaledDensity / metrics.density
        } else {
            1f
        }
        metrics.densityDpi = targetDensityDpi
        metrics.density = targetDensityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        metrics.scaledDensity = metrics.density * resolvedFontScale
        lastMetricsTargetByPackage[cacheKey] = targetDensityDpi
        return true
    }

    private fun targetDensityDpi(
        targetSpec: ViewportTargetSpec,
        sourceDensityDpi: Int,
        sourceSmallestWidthDp: Int,
    ): Int? {
        if (sourceDensityDpi <= 0 || sourceSmallestWidthDp <= 0) return null
        if (!targetSpec.isEnabled) return null
        val targetSmallestWidthDp = if (targetSpec.isRelativeScale) {
            (sourceSmallestWidthDp * targetSpec.scaleMilliPercent() / 100000f).roundToInt()
        } else {
            targetSpec.absoluteWidthDp()
        }
        if (targetSmallestWidthDp <= 0) return sourceDensityDpi
        return (sourceDensityDpi.toFloat() * sourceSmallestWidthDp / targetSmallestWidthDp)
            .roundToInt()
            .coerceAtLeast(1)
    }

    private fun shouldApplyConfiguration(
        store: DpisConfigStore,
        packageName: String,
        policy: HookRuntimePolicy?,
        config: Configuration,
        route: RouteSnapshot,
    ): Boolean {
        if (route.mode == ViewportApplyMode.SYSTEM &&
            route.targetSpec.isRelativeScale &&
            RelativeViewportOwnership.shouldDefer(store, packageName, policy, config)
        ) {
            return false
        }
        return route.mode != ViewportApplyMode.OFF
    }

    private fun shouldApplyMetrics(
        store: DpisConfigStore,
        packageName: String,
        metrics: DisplayMetrics,
        route: RouteSnapshot,
        policy: HookRuntimePolicy?,
    ): Boolean {
        if (route.mode == ViewportApplyMode.SYSTEM &&
            RelativeViewportOwnership.metricsCarryRelativeResult(
                store,
                packageName,
                metrics.densityDpi,
                metrics.widthPixels,
                metrics.heightPixels,
                policy,
            )
        ) {
            return false
        }
        return route.mode != ViewportApplyMode.OFF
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
            )
        }
        val systemHooksEnabled = policy?.systemServerHooksEnabled ?: store.isSystemServerHooksEnabled()
        val requestedMode = store.getTargetViewportApplyMode(packageName)
        return RouteSnapshot(
            targetSpec = store.getTargetViewportSpec(packageName),
            mode = EffectiveModeResolver.resolveViewportMode(
                requestedMode,
                systemHooksEnabled,
            ),
        )
    }

    @JvmStatic
    fun shouldProbeSystemServerOwnership(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): Boolean {
        if (store == null || packageName.isNullOrBlank()) return false
        val route = routeSnapshot(store, packageName, policy)
        return route.mode == ViewportApplyMode.SYSTEM && route.targetSpec.isRelativeScale
    }

    @JvmStatic
    fun resetForHotReload() {
        lastMetricsTargetByPackage.clear()
    }

    @JvmStatic
    fun resetForTest() {
        lastMetricsTargetByPackage.clear()
    }

    private data class RouteSnapshot(
        val targetSpec: ViewportTargetSpec,
        val mode: String,
    )

    private fun sourceSmallestWidthDp(metrics: DisplayMetrics): Int? {
        if (metrics.densityDpi <= 0 || metrics.widthPixels <= 0 || metrics.heightPixels <= 0) {
            return null
        }
        val density = metrics.density.takeIf { it > 0f }
            ?: metrics.densityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        return minOf(
            (metrics.widthPixels / density).roundToInt(),
            (metrics.heightPixels / density).roundToInt(),
        ).takeIf { it > 0 }
    }

    private fun scaleDp(value: Int, scale: Float): Int =
        if (value == Configuration.SCREEN_WIDTH_DP_UNDEFINED) value
        else (value * scale).roundToInt()
}
