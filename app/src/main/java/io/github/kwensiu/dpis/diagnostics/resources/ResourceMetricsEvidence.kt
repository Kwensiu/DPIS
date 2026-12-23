package io.github.kwensiu.dpis.diagnostics.resources

import android.annotation.SuppressLint
import android.os.Process
import android.util.DisplayMetrics
import java.util.concurrent.atomic.AtomicLong

/**
 * Correlation details for the low-frequency ResourcesImpl replay and creation boundaries.
 * Sequence ids are process-local and exist only while a diagnostic capture is active.
 */
object ResourceMetricsEvidence {
    private val nextSequence = AtomicLong()

    @JvmStatic
    fun beginReplay(metrics: DisplayMetrics?): Long =
        if (metrics == null || !io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport.isCaptureActive) {
            0L
        } else {
            nextSequence.incrementAndGet()
        }

    @JvmStatic
    fun beginSeed(metrics: DisplayMetrics?): Long =
        if (metrics == null || !io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport.isCaptureActive) {
            0L
        } else {
            nextSequence.incrementAndGet()
        }

    @JvmStatic
    fun observeBoundary(stage: String, stored: DisplayMetrics?, replay: Long): Boolean =
        replay > 0L && stored != null && stage.isNotEmpty()

    @JvmStatic
    @SuppressLint("DefaultLocale")
    fun seedDetail(
        seed: Long,
        implementation: Any?,
        metrics: DisplayMetrics?,
        conversionDensityDpi: Int?,
    ): String {
        if (seed <= 0L) return ""
        return ", seedId=$seed, pid=${pid()}, implementationIdentity=${identity(implementation)}, " +
                "metricsIdentity=${identity(metrics)}, conversionDensityDpi=$conversionDensityDpi" +
                metricsDetail("seedMetrics", metrics)
    }

    @JvmStatic
    @SuppressLint("DefaultLocale")
    fun appendValues(builder: StringBuilder, label: String, metrics: DisplayMetrics?) {
        builder.append(metricsDetail(label, metrics))
    }

    @JvmStatic
    fun pid(): Int = try {
        Process.myPid()
    } catch (_: RuntimeException) {
        0
    }

    @Suppress("DEPRECATION")
    private fun metricsDetail(label: String, metrics: DisplayMetrics?): String {
        if (metrics == null) return ", ${label}Metrics=none"
        return ", ${label}Metrics=${metrics.widthPixels}x${metrics.heightPixels}@${metrics.densityDpi}, " +
                "${label}Density=${metrics.density}, ${label}ScaledDensity=${metrics.scaledDensity}"
    }

    private fun identity(value: Any?): String =
        value?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "none"
}
