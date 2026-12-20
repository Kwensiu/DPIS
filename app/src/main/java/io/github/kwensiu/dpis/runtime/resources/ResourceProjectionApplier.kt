package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.viewport.model.MetricsPixelPolicy
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision

object ResourceProjectionApplier {
    @JvmStatic
    fun applyConfiguration(
        decision: ResourceProjectionDecision,
        configuration: Configuration,
    ): Boolean {
        if (!decision.writable || decision.target == null) return false
        val before = configurationSnapshot(configuration)
        val target = decision.target
        configuration.screenWidthDp = target.widthDp
        configuration.screenHeightDp = target.heightDp
        configuration.smallestScreenWidthDp = target.smallestWidthDp
        decision.configurationDensityDpi()?.let { configuration.densityDpi = it }
        return before != configurationSnapshot(configuration)
    }

    @JvmStatic
    // Compare the actual framework metric field used by resource emulation.
    @Suppress("DEPRECATION")
    fun metricsAlreadyMatch(
        decision: ResourceProjectionDecision,
        metrics: DisplayMetrics,
        fontScale: Float = 1f,
    ): Boolean {
        if (!decision.writable || decision.target == null) return false
        val targetDensity = decision.metricsDensityDpi() ?: return false
        val effectiveFontScale = fontScale.takeIf { it > 0f } ?: 1f
        val target = decision.target
        val expectedDensity = targetDensity / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        val expectedScaledDensity = expectedDensity * effectiveFontScale
        val pixelsMatch = when (decision.metricsPixelPolicy) {
            MetricsPixelPolicy.SOURCE -> true
            MetricsPixelPolicy.DISPLAY, MetricsPixelPolicy.WINDOW ->
                target.widthPx <= 0 || target.heightPx <= 0 ||
                        (metrics.widthPixels == target.widthPx && metrics.heightPixels == target.heightPx)
        }
        return metrics.densityDpi == targetDensity &&
                metrics.density.toBits() == expectedDensity.toBits() &&
                metrics.scaledDensity.toBits() == expectedScaledDensity.toBits() &&
                pixelsMatch
    }

    @JvmStatic
    // Keep scaledDensity writes aligned with framework resource emulation.
    @Suppress("DEPRECATION")
    fun applyMetrics(
        decision: ResourceProjectionDecision,
        metrics: DisplayMetrics,
        fontScale: Float = 1f,
    ): Boolean {
        if (!decision.writable) return false
        val target = decision.target ?: return false
        var changed = false
        decision.metricsDensityDpi()?.let { densityDpi ->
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
        when (decision.metricsPixelPolicy) {
            MetricsPixelPolicy.SOURCE -> Unit
            MetricsPixelPolicy.DISPLAY, MetricsPixelPolicy.WINDOW -> {
                if (target.widthPx > 0 && target.heightPx > 0) {
                    if (metrics.widthPixels != target.widthPx) {
                        metrics.widthPixels = target.widthPx
                        changed = true
                    }
                    if (metrics.heightPixels != target.heightPx) {
                        metrics.heightPixels = target.heightPx
                        changed = true
                    }
                }
            }
        }
        return changed
    }

    private fun configurationSnapshot(configuration: Configuration): String =
        "${configuration.screenWidthDp}:${configuration.screenHeightDp}:" +
                "${configuration.smallestScreenWidthDp}:${configuration.densityDpi}"
}
