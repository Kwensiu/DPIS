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
    private val configurationProjectionByPackage = ConcurrentHashMap<String, ConfigurationProjection>()
    private val metricsProjectionByPackage = ConcurrentHashMap<String, MetricsProjection>()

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
        val previous = configurationProjectionByPackage[packageName]
        val previousProjection = previous?.takeIf { config.densityDpi == it.output.densityDpi }
        val alreadyProjected = previousProjection?.matchesOutput(config) == true
        val source = previousProjection?.let { projection ->
            if (alreadyProjected) projection.source else ConfigurationSource.fromProjected(config, projection)
        } ?: ConfigurationSource.from(config)
        val targetDensityDpi = targetDensityDpi(
            route.targetSpec,
            source.densityDpi,
            source.smallestWidthDp,
        ) ?: return false
        val target = source.project(targetDensityDpi)
        if (previous?.let { alreadyProjected && it.targetSpec == route.targetSpec && it.output == target } == true) {
            return true
        }
        DensityWriteTrace.instant(
            "config_projection",
            targetDensityDpi,
            "from=${source.densityDpi},alreadyProjected=$alreadyProjected",
        )
        target.applyTo(config)
        configurationProjectionByPackage[packageName] = ConfigurationProjection(
            route.targetSpec,
            source,
            target,
        )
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
                DensityWriteTrace.instant(
                    "app_process_system_metrics",
                    systemServerTargetDensityDpi,
                    "from=${metrics.densityDpi}",
                )
                metrics.densityDpi = systemServerTargetDensityDpi
                metrics.density = systemServerTargetDensityDpi /
                    DisplayMetrics.DENSITY_DEFAULT.toFloat()
                metrics.scaledDensity = metrics.density * resolvedFontScale
                return true
            }
        }
        if (!shouldApplyMetrics(store, packageName, metrics, route, policy)) return false
        val previous = metricsProjectionByPackage[packageName]
        val sourceDensityDpi = if (previous != null && metrics.densityDpi == previous.outputDensityDpi) {
            previous.sourceDensityDpi
        } else {
            metrics.densityDpi
        }
        val sourceSmallestWidthDp = if (previous != null && metrics.densityDpi == previous.outputDensityDpi) {
            sourceSmallestWidthDp(
                metrics.widthPixels,
                metrics.heightPixels,
                sourceDensityDpi,
            )
        } else {
            sourceSmallestWidthDp(metrics)
        } ?: return false
        val targetDensityDpi = targetDensityDpi(
            route.targetSpec,
            sourceDensityDpi,
            sourceSmallestWidthDp,
        ) ?: return false
        val alreadyProjected = previous != null &&
            metrics.densityDpi == previous.outputDensityDpi &&
            metrics.widthPixels == previous.widthPixels &&
            metrics.heightPixels == previous.heightPixels
        val resolvedFontScale = fontScale?.takeIf { it > 0f } ?: if (metrics.density > 0f) {
            metrics.scaledDensity / metrics.density
        } else {
            1f
        }
        if (previous?.let {
                alreadyProjected && it.targetSpec == route.targetSpec &&
                    targetDensityDpi == it.outputDensityDpi
            } == true
        ) {
            metrics.scaledDensity = metrics.density * resolvedFontScale
            return true
        }
        DensityWriteTrace.instant(
            "app_process_metrics",
            targetDensityDpi,
            "from=${sourceDensityDpi},alreadyProjected=$alreadyProjected",
        )
        metrics.densityDpi = targetDensityDpi
        metrics.density = targetDensityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        metrics.scaledDensity = metrics.density * resolvedFontScale
        metricsProjectionByPackage[packageName] = MetricsProjection(
            route.targetSpec,
            sourceDensityDpi,
            metrics.widthPixels,
            metrics.heightPixels,
            targetDensityDpi,
        )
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
        // Keep projection baselines while Android reuses already projected framework objects.
    }

    @JvmStatic
    fun resetForTest() {
        configurationProjectionByPackage.clear()
        metricsProjectionByPackage.clear()
    }

    private data class ConfigurationSource(
        val widthDp: Int,
        val heightDp: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
    ) {
        fun project(targetDensityDpi: Int): ConfigurationResult {
            val scale = densityDpi.toFloat() / targetDensityDpi
            return ConfigurationResult(
                scaleDp(widthDp, scale),
                scaleDp(heightDp, scale),
                scaleDp(smallestWidthDp, scale),
                targetDensityDpi,
            )
        }

        companion object {
            fun from(config: Configuration) = ConfigurationSource(
                config.screenWidthDp,
                config.screenHeightDp,
                config.smallestScreenWidthDp,
                config.densityDpi,
            )

            fun fromProjected(
                config: Configuration,
                previous: ConfigurationProjection,
            ): ConfigurationSource {
                val scale = previous.output.densityDpi.toFloat() / previous.source.densityDpi
                return ConfigurationSource(
                    scaleDp(config.screenWidthDp, scale),
                    scaleDp(config.screenHeightDp, scale),
                    scaleDp(config.smallestScreenWidthDp, scale),
                    previous.source.densityDpi,
                )
            }
        }
    }

    private data class ConfigurationResult(
        val widthDp: Int,
        val heightDp: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
    ) {
        fun applyTo(config: Configuration) {
            config.screenWidthDp = widthDp
            config.screenHeightDp = heightDp
            config.smallestScreenWidthDp = smallestWidthDp
            config.densityDpi = densityDpi
        }
    }

    private data class ConfigurationProjection(
        val targetSpec: ViewportTargetSpec,
        val source: ConfigurationSource,
        val output: ConfigurationResult,
    ) {
        fun matchesOutput(config: Configuration): Boolean =
            config.screenWidthDp == output.widthDp &&
                config.screenHeightDp == output.heightDp &&
                config.smallestScreenWidthDp == output.smallestWidthDp &&
                config.densityDpi == output.densityDpi
    }

    private data class MetricsProjection(
        val targetSpec: ViewportTargetSpec,
        val sourceDensityDpi: Int,
        val widthPixels: Int,
        val heightPixels: Int,
        val outputDensityDpi: Int,
    )

    private data class RouteSnapshot(
        val targetSpec: ViewportTargetSpec,
        val mode: String,
    )

    private fun sourceSmallestWidthDp(metrics: DisplayMetrics): Int? =
        sourceSmallestWidthDp(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)

    private fun sourceSmallestWidthDp(widthPixels: Int, heightPixels: Int, densityDpi: Int): Int? {
        if (densityDpi <= 0 || widthPixels <= 0 || heightPixels <= 0) return null
        val density = densityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        return minOf(
            (widthPixels / density).roundToInt(),
            (heightPixels / density).roundToInt(),
        ).takeIf { it > 0 }
    }

    private fun scaleDp(value: Int, scale: Float): Int =
        if (value == Configuration.SCREEN_WIDTH_DP_UNDEFINED) value
        else (value * scale).roundToInt()
}
