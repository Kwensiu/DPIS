package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.diagnostics.ProcessPerformanceOutcome
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadFallback
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import kotlin.math.abs

/** Owns font-only metrics writes and the shared scheduler scale decision. */
internal object FontMetricsRead {
    // Cached font metrics must compare Android's actual emulated framework field.
    @Suppress("DEPRECATION")
    fun reuseCached(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        config: Configuration,
        packageName: String?,
        store: DpisConfigStore?,
    ): Boolean {
        val targetFontFactor = FontScaleOverride.targetFactorForResources(store, packageName ?: "")
        val expectedFontScale = if (targetFontFactor > 0f) {
            targetFontFactor
        } else {
            if (config.fontScale > 0f) config.fontScale else 1.0f
        }
        return ResourcesMetricsReadReuse.applyCachedConfiguration(
            resourceScope,
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            expectedFontScale,
            metrics,
            System.nanoTime(),
            sourceDensityDpi = metrics.densityDpi,
            sourceDensityBits = metrics.density.toBits(),
            sourceScaledDensityBits = metrics.scaledDensity.toBits(),
            sourceWidthPx = metrics.widthPixels,
            sourceHeightPx = metrics.heightPixels,
        )
    }

    /**
     * Font-only resources reads have no viewport ownership to resolve. Keep
     * this path independent from marker, lane, window, and viewport caches.
     */
    // Preserve framework scaledDensity semantics while reading and projecting resources.
    @Suppress("DEPRECATION")
    fun apply(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        config: Configuration,
        packageName: String?,
        store: DpisConfigStore?,
        metricsTargetFontOverrideEnabled: Boolean,
    ) {
        val captureActive = RuntimeTransport.isCaptureActive
        val applyStartedAt = if (captureActive) System.nanoTime() else 0L
        val targetDensityDpi = if (config.densityDpi > 0) config.densityDpi else metrics.densityDpi
        if (targetDensityDpi <= 0) {
            recordMetricsApplyOutcome(
                captureActive,
                packageName,
                applyStartedAt,
                "skip_invalid_target_density",
                ProcessPerformanceOutcome.SKIPPED,
                "invalid_target_density",
            )
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "invalid_target_density",
                "source=ResourcesRead(getDisplayMetrics), reason=invalid_target_density",
            )
            return
        }
        val originalDensityDpi = metrics.densityDpi
        val originalDensity = metrics.density
        val originalScaledDensity = metrics.scaledDensity
        val originalWidthPixels = metrics.widthPixels
        val originalHeightPixels = metrics.heightPixels
        val targetFontFactor = FontScaleOverride.targetFactorForResources(store, packageName ?: "")
        /**
         * Skips unrelated font work but keeps an established per-Resources suppression.
         *
         * WHAT IT IS FOR. A settled viewport callback can still enter this function to preserve
         * font metrics, and an observed Compose conflict can remain active after the config
         * store no longer exposes a target factor.
         *
         * WHY THIS TESTS BOTH SOURCES. A configured factor starts or updates the font route;
         * without one, only suppression bound to this exact Resources object may justify a write.
         * Package-only suppression is intentionally not enough to mutate an unrelated object.
         *
         * WHEN TO OVERTURN. Remove the suppression exception if font conflicts stop sharing this
         * callback or the scheduler no longer stores per-Resources suppression state.
         */
        if (targetFontFactor <= 0f &&
            !ResourcesFontScheduler.hasActiveMetricsSuppression(resourceScope, packageName)
        ) {
            recordMetricsApplyOutcome(
                captureActive,
                packageName,
                applyStartedAt,
                "skip_font_off",
                ProcessPerformanceOutcome.SKIPPED,
                "font_off",
            )
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "font_off",
                "source=ResourcesRead(getDisplayMetrics), reason=font_off",
            )
            return
        }
        val expectedFontScale = if (metricsTargetFontOverrideEnabled && targetFontFactor > 0f) {
            targetFontFactor
        } else {
            if (config.fontScale > 0f) config.fontScale else 1.0f
        }
        if (ResourcesMetricsReadReuse.applyCachedConfiguration(
                resourceScope,
                config.screenWidthDp,
                config.screenHeightDp,
                config.smallestScreenWidthDp,
                expectedFontScale,
                metrics,
                System.nanoTime(),
                sourceDensityDpi = originalDensityDpi,
                sourceDensityBits = originalDensity.toBits(),
                sourceScaledDensityBits = originalScaledDensity.toBits(),
                sourceWidthPx = originalWidthPixels,
                sourceHeightPx = originalHeightPixels,
            )
        ) {
            recordMetricsApplyOutcome(
                captureActive,
                packageName,
                applyStartedAt,
                "reuse_cached_metrics",
                ProcessPerformanceOutcome.KEPT,
            )
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "reused_stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=reused_font_only_metrics",
            )
            return
        }
        // Skip font scheduler observe when targetFactor is zero (already checked above, but
        // keep the observe path consistent with the main apply path).
        if (!metricsTargetFontOverrideEnabled && targetFontFactor > 0f) {
            ResourcesFontScheduler.observeResourcesFontScale(
                resourceScope,
                packageName,
                if (config.fontScale > 0f) config.fontScale else 1.0f,
                targetFontFactor,
            )
        }
        val fontScale = resolveScale(
            resourceScope,
            packageName,
            if (config.fontScale > 0f) config.fontScale else 1.0f,
            targetFontFactor,
            metricsTargetFontOverrideEnabled,
        )
        val targetDensity = DensityOverride.densityFromDpi(targetDensityDpi)
        val targetScaledDensity = DensityOverride.scaledDensityFrom(targetDensityDpi, fontScale)
        val metricsChanged = originalDensityDpi != targetDensityDpi ||
                abs(originalDensity - targetDensity) > FontScaleOverride.EPSILON ||
                abs(originalScaledDensity - targetScaledDensity) > FontScaleOverride.EPSILON
        if (metricsChanged) {
            recordMetricsProbe(
                packageName,
                resourceScope,
                originalDensityDpi,
                originalDensity,
                originalScaledDensity,
                targetDensityDpi,
                targetDensity,
                targetScaledDensity,
            )
            DensityWriteTrace.instant(
                "font_only",
                targetDensityDpi,
                "from=${originalDensityDpi}",
            )
            metrics.densityDpi = targetDensityDpi
            metrics.density = targetDensity
            metrics.scaledDensity = targetScaledDensity
        }
        recordMetricsApplyOutcome(
            captureActive,
            packageName,
            applyStartedAt,
            "write_attempt",
            if (metricsChanged) ProcessPerformanceOutcome.APPLIED else ProcessPerformanceOutcome.KEPT,
            outcomePath = if (metricsChanged) "changed" else "same_value_noop",
        )
        logFontMetricsIfChanged(
            metricsChanged,
            packageName,
            if (config.densityDpi > 0) "configuration" else "metrics",
            config,
            originalDensityDpi,
            originalDensity,
            originalScaledDensity,
            originalWidthPixels,
            originalHeightPixels,
            metrics,
        )
        if (!metricsChanged) {
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "stable_metrics",
                "source=ResourcesRead(getDisplayMetrics), reason=stable_metrics",
            )
        }
        ResourcesReadFallback.rememberResolvedMetrics(
            resourceScope,
            metrics,
            originalDensityDpi,
            originalDensity,
            originalScaledDensity,
            originalWidthPixels,
            originalHeightPixels,
        )
    }

    private fun recordMetricsApplyOutcome(
        captureActive: Boolean,
        packageName: String?,
        startedAtNs: Long,
        path: String,
        outcome: ProcessPerformanceOutcome,
        reason: String? = null,
        outcomePath: String? = null,
    ) {
        if (!captureActive) return
        RuntimeHotPathEvents.recordBodySampleWithOutcome(
            packageName,
            "font.resources.metrics.apply",
            System.nanoTime() - startedAtNs,
            path,
            outcome,
            reason,
            outcomePath,
        )
    }

    fun resolveScale(
        resourceScope: Any?,
        packageName: String?,
        observedFontScale: Float,
        targetFontFactor: Float,
        metricsTargetFontOverrideEnabled: Boolean
    ): Float {
        if (metricsTargetFontOverrideEnabled && targetFontFactor > 0f) {
            return targetFontFactor
        }
        return ResourcesFontScheduler.maybeSuppressMetricsFontScale(
            resourceScope,
            packageName,
            observedFontScale,
            targetFontFactor
        )
    }

    // Diagnostics report the actual framework emulation value.
    @Suppress("DEPRECATION")
    private fun logFontMetricsIfChanged(
        metricsChanged: Boolean,
        packageName: String?,
        densitySource: String?,
        config: Configuration?,
        originalDensityDpi: Int,
        originalDensity: Float,
        originalScaledDensity: Float,
        originalWidthPixels: Int,
        originalHeightPixels: Int,
        metrics: DisplayMetrics
    ) {
        if (!metricsChanged) {
            return
        }
        ResourcesReadHooker.logIfChanged(
            packageName + ":ResourcesRead(getDisplayMetrics):font-only",
            ("DPIS_FONT ResourcesRead(getDisplayMetrics) override: package=" + packageName
                    + ", densitySource=" + densitySource
                    + ", config=" + ResourcesReadHooker.describeConfiguration(config)
                    + ", densityDpi "
                    + originalDensityDpi + " -> " + metrics.densityDpi
                    + ", density " + originalDensity + " -> " + metrics.density
                    + ", scaledDensity " + originalScaledDensity + " -> "
                    + metrics.scaledDensity
                    + ", widthPx " + originalWidthPixels + " -> " + metrics.widthPixels
                    + ", heightPx " + originalHeightPixels + " -> " + metrics.heightPixels)
        )
    }

    /**
     * Records which three-field state DPIS was about to overwrite and what it wrote.
     *
     * The capturing question is whether a density that the incoming configuration does not
     * describe ever reaches this route. That cannot be answered by logging only DPIS's own
     * target, so the pre-write values are part of the counter key. See the font-only
     * font-only apply path: DPIS derives its target from `config.densityDpi` alone and is
     * therefore a one-directional writer.
     */
    private fun recordMetricsProbe(
        packageName: String?,
        resourceScope: Any?,
        originalDensityDpi: Int,
        originalDensity: Float,
        originalScaledDensity: Float,
        targetDensityDpi: Int,
        targetDensity: Float,
        targetScaledDensity: Float,
    ) {
        val scope = Integer.toHexString(System.identityHashCode(resourceScope))
        val state = "from=${originalDensityDpi}/${originalDensity}/${originalScaledDensity}" +
                ",to=${targetDensityDpi}/${targetDensity}/${targetScaledDensity}"
        RuntimeHotPathEvents.countRouteOnce(
            METRICS_PROBE_ROUTE,
            "$originalDensityDpi->$targetDensityDpi",
            "$packageName|$scope|$state",
            "package=$packageName, scope=$scope, $state",
        )
    }

    private const val METRICS_PROBE_ROUTE = "font.metrics.write"
}
