package com.dpis.module.viewport.runtime

import android.content.res.Configuration
import android.util.DisplayMetrics

enum class ResourceProjectionScope { DISPLAY, WINDOW, UNKNOWN }
enum class ConfigurationDensityPolicy { SOURCE, TARGET }
enum class MetricsDensityPolicy { SOURCE, TARGET }
enum class MetricsPixelPolicy { SOURCE, DISPLAY, WINDOW }

data class ResourceSourceBaseline(
    val widthDp: Int,
    val heightDp: Int,
    val smallestWidthDp: Int,
    val configurationDensityDpi: Int,
    val metricsDensityDpi: Int,
    val widthPx: Int,
    val heightPx: Int,
    val scope: ResourceProjectionScope,
)

data class ResourceProjectionTarget(
    val widthDp: Int,
    val heightDp: Int,
    val smallestWidthDp: Int,
    val densityDpi: Int,
    val widthPx: Int,
    val heightPx: Int,
)

data class ResourceProjectionDecision(
    val generation: Long,
    val scope: ResourceProjectionScope,
    val source: ResourceSourceBaseline?,
    val target: ResourceProjectionTarget?,
    val configurationDensityPolicy: ConfigurationDensityPolicy,
    val metricsDensityPolicy: MetricsDensityPolicy,
    val metricsPixelPolicy: MetricsPixelPolicy,
    val writable: Boolean,
    val reason: String,
) {
    fun configurationDensityDpi(): Int? = when {
        !writable -> null
        configurationDensityPolicy == ConfigurationDensityPolicy.SOURCE -> source?.configurationDensityDpi
        else -> target?.densityDpi
    }

    fun metricsDensityDpi(): Int? = when {
        !writable -> null
        metricsDensityPolicy == MetricsDensityPolicy.SOURCE -> source?.metricsDensityDpi
        else -> target?.densityDpi
    }

    fun applyConfiguration(configuration: Configuration): Boolean {
        if (!writable || target == null) return false
        val before = configurationSnapshot(configuration)
        configuration.screenWidthDp = target.widthDp
        configuration.screenHeightDp = target.heightDp
        configuration.smallestScreenWidthDp = target.smallestWidthDp
        configurationDensityDpi()?.let { configuration.densityDpi = it }
        return before != configurationSnapshot(configuration)
    }

    fun applyMetrics(metrics: DisplayMetrics, fontScale: Float = 1f): Boolean {
        if (!writable) return false
        val projectionTarget = target ?: return false
        var changed = false
        metricsDensityDpi()?.let { densityDpi ->
            val density = densityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
            if (metrics.densityDpi != densityDpi) {
                metrics.densityDpi = densityDpi
                changed = true
            }
            if (metrics.density.toBits() != density.toBits()) {
                metrics.density = density
                changed = true
            }
        }
        val effectiveFontScale = fontScale.takeIf { it > 0f } ?: 1f
        val scaledDensity = metrics.density * effectiveFontScale
        if (metrics.scaledDensity.toBits() != scaledDensity.toBits()) {
            metrics.scaledDensity = scaledDensity
            changed = true
        }
        when (metricsPixelPolicy) {
            MetricsPixelPolicy.SOURCE -> Unit
            MetricsPixelPolicy.DISPLAY, MetricsPixelPolicy.WINDOW -> {
                if (projectionTarget.widthPx > 0 && projectionTarget.heightPx > 0) {
                    if (metrics.widthPixels != projectionTarget.widthPx) {
                        metrics.widthPixels = projectionTarget.widthPx
                        changed = true
                    }
                    if (metrics.heightPixels != projectionTarget.heightPx) {
                        metrics.heightPixels = projectionTarget.heightPx
                        changed = true
                    }
                }
            }
        }
        return changed
    }

    companion object {
        @JvmStatic
        fun passThrough(generation: Long, scope: ResourceProjectionScope, reason: String) =
            ResourceProjectionDecision(
                generation, scope, null, null,
                ConfigurationDensityPolicy.SOURCE,
                MetricsDensityPolicy.SOURCE,
                MetricsPixelPolicy.SOURCE,
                false, reason,
            )

        private fun configurationSnapshot(configuration: Configuration): String =
            "${configuration.screenWidthDp}:${configuration.screenHeightDp}:" +
                "${configuration.smallestScreenWidthDp}:${configuration.densityDpi}"

    }
}
