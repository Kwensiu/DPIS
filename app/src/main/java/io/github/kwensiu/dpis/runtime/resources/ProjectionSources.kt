package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.RouteSnapshot
import kotlin.math.roundToInt

internal object ProjectionSources {
    fun recordProjectionInvariant(
        packageName: String,
        route: RouteSnapshot,
        scope: String,
        reason: String,
    ) {
        RuntimeHotPathEvents.countRoute(
            "viewport_audit",
            "SOURCE_INVARIANT_FAILURE/$reason",
        )
        RuntimeHotPathEvents.countRouteOnce(
            "viewport_audit",
            "SOURCE_INVARIANT_FAILURE",
            "$packageName|${route.generation}|$scope|$reason",
            "package=$packageName, generation=${route.generation}, owner=${route.owner}, scope=$scope, reason=$reason",
        )
    }

    fun recordInvalidSource(packageName: String, scope: String, kind: String) {
        RuntimeHotPathEvents.countRouteOnce(
            "viewport_audit",
            "INVALID_SOURCE",
            "$packageName|$scope|$kind",
            "package=$packageName, scope=$scope, source=$kind",
        )
    }

    fun isValidConfigurationSource(config: Configuration): Boolean =
        config.screenWidthDp > 0 &&
                config.screenHeightDp > 0 &&
                config.smallestScreenWidthDp > 0 &&
                config.densityDpi > 0

    fun targetSmallestWidthDp(
        targetSpec: ViewportTargetSpec?,
        sourceSmallestWidthDp: Int,
    ): Int? {
        if (targetSpec == null || !targetSpec.isEnabled || sourceSmallestWidthDp <= 0) return null
        if (targetSpec.isAbsoluteDp) return targetSpec.absoluteWidthDp().takeIf { it > 0 }
        if (!targetSpec.isRelativeScale) return null
        return (sourceSmallestWidthDp * targetSpec.scaleMilliPercent() / 100000f)
            .roundToInt()
            .coerceAtLeast(1)
    }

    fun sourceSmallestWidthDp(metrics: DisplayMetrics?): Int? = metrics?.let {
        sourceSmallestWidthDpFromPixels(it.widthPixels, it.heightPixels, it.densityDpi)
    }

    fun targetDensityDpi(
        targetSpec: ViewportTargetSpec,
        sourceDensityDpi: Int,
        sourceSmallestWidthDp: Int,
    ): Int? {
        val targetSmallestWidthDp =
            targetSmallestWidthDp(targetSpec, sourceSmallestWidthDp) ?: return null
        if (sourceDensityDpi <= 0) return null
        return (sourceDensityDpi.toFloat() * sourceSmallestWidthDp / targetSmallestWidthDp)
            .roundToInt()
            .coerceAtLeast(1)
    }

    fun sourceSmallestWidthDpFromPixels(
        widthPixels: Int,
        heightPixels: Int,
        densityDpi: Int
    ): Int? {
        if (densityDpi <= 0 || widthPixels <= 0 || heightPixels <= 0) return null
        val density = densityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        return minOf(
            (widthPixels / density).roundToInt(),
            (heightPixels / density).roundToInt(),
        ).takeIf { it > 0 }
    }
}
