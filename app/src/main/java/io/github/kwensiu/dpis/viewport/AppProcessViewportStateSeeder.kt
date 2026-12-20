package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection

object AppProcessViewportStateSeeder {
    @JvmStatic
    fun seedDisplayBaseline(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        requestedMode: String?,
        systemHooksEnabled: Boolean,
        generation: Long,
    ) {
        try {
            val resources = Resources.getSystem()
            seedDisplayBaseline(
                packageName,
                targetSpec,
                requestedMode,
                systemHooksEnabled,
                resources.configuration,
                resources.displayMetrics,
                generation,
                scopeIdentity = resources,
            )
        } catch (throwable: Throwable) {
            DpisLog.e(
                "DPIS_VIEWPORT app-process state seed failed: package=$packageName",
                throwable
            )
        }
    }

    @JvmStatic
    @JvmOverloads
    fun seedDisplayBaseline(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        requestedMode: String?,
        systemHooksEnabled: Boolean,
        config: Configuration?,
        metrics: DisplayMetrics?,
        generation: Long,
        scopeIdentity: Any? = null,
    ): ViewportRuntimeRecord? {
        if (packageName.isNullOrBlank() || config == null || metrics == null || targetSpec == null ||
            !targetSpec.isEnabled() || generation <= 0L
        ) return null
        val mode = EffectiveModeResolver.resolveViewportMode(requestedMode, systemHooksEnabled)
        if (ViewportApplyMode.OFF == mode) return null
        val normalizedSource = normalizeSource(config, metrics, targetSpec)
        val sourceWidthDp = normalizedSource.widthDp
        val sourceHeightDp = normalizedSource.heightDp
        val sourceSmallestWidthDp = normalizedSource.smallestWidthDp
        val sourceDensityDpi = normalizedSource.densityDpi
        val sourceWidthPx = metrics.widthPixels
        val sourceHeightPx = metrics.heightPixels
        val targetSmallestWidthDp = resolveTargetSmallestWidthDp(targetSpec, sourceSmallestWidthDp)
        val virtualDisplay = VirtualDisplayPlan.deriveAbsoluteResultFromPhysicalPixels(
            sourceWidthDp,
            sourceHeightDp,
            sourceSmallestWidthDp,
            sourceWidthPx,
            sourceHeightPx,
            targetSmallestWidthDp,
        ) ?: return null
        val viewportResult = ViewportOverride.Result(
            virtualDisplay.widthDp,
            virtualDisplay.heightDp,
            virtualDisplay.smallestWidthDp,
            virtualDisplay.densityDpi,
        )
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            sourceWidthDp,
            sourceHeightDp,
            sourceSmallestWidthDp,
            sourceDensityDpi,
            sourceWidthPx,
            sourceHeightPx,
        )
        AppProcessDensityProjection.registerDisplayBaseline(
            packageName,
            generation,
            targetSpec,
            normalizedSource.baselineConfiguration(config),
            normalizedSource.baselineMetrics(metrics),
            scopeIdentity,
        )
        val record = VirtualDisplayState.publish(
            packageName,
            targetSpec,
            source,
            viewportResult,
            virtualDisplay,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            generation,
        )
        DpisLog.i(
            "DPIS_VIEWPORT app-process state seeded: package=$packageName, targetSpec=$targetSpec" +
                    ", targetSmallestWidthDp=$targetSmallestWidthDp" +
                    ", source=wDp=$sourceWidthDp,hDp=$sourceHeightDp,swDp=$sourceSmallestWidthDp" +
                    ",dpi=$sourceDensityDpi,wPx=$sourceWidthPx,hPx=$sourceHeightPx" +
                    ",sourceNormalization=${normalizedSource.normalization}" +
                    ", result=wDp=${virtualDisplay.widthDp},hDp=${virtualDisplay.heightDp}" +
                    ",swDp=${virtualDisplay.smallestWidthDp},dpi=${virtualDisplay.densityDpi}" +
                    ",wPx=${virtualDisplay.widthPx},hPx=${virtualDisplay.heightPx}",
        )
        return record
    }

    private data class NormalizedSource(
        val widthDp: Int,
        val heightDp: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
        val normalization: String,
    ) {
        fun baselineConfiguration(original: Configuration): Configuration {
            if (normalization == "physical") return original
            return Configuration(original).also {
                it.screenWidthDp = widthDp
                it.screenHeightDp = heightDp
                it.smallestScreenWidthDp = smallestWidthDp
            }
        }

        @Suppress("DEPRECATION") // Preserve caller font scale from the framework's legacy metrics value.
        fun baselineMetrics(original: DisplayMetrics): DisplayMetrics {
            if (normalization == "physical") return original
            return DisplayMetrics().also {
                it.widthPixels = original.widthPixels
                it.heightPixels = original.heightPixels
                it.xdpi = original.xdpi
                it.ydpi = original.ydpi
                it.densityDpi = densityDpi
                it.density = DensityOverride.densityFromDpi(densityDpi)
                it.scaledDensity = DensityOverride.scaledDensityFrom(
                    densityDpi,
                    if (original.density > 0f) original.scaledDensity / original.density else 1.0f,
                )
            }
        }
    }

    private fun normalizeSource(
        config: Configuration,
        metrics: DisplayMetrics,
        targetSpec: ViewportTargetSpec,
    ): NormalizedSource {
        val raw = NormalizedSource(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            metrics.densityDpi,
            "physical",
        )
        if (!targetSpec.isRelativeScale() ||
            raw.widthDp <= 0 || raw.heightDp <= 0 || raw.smallestWidthDp <= 0 ||
            raw.densityDpi <= 0 || metrics.widthPixels <= 0 || metrics.heightPixels <= 0
        ) return raw

        val scale = targetSpec.scaleMilliPercent() / 100000f
        if (scale <= 0f) return raw
        val expectedProjectedDensityDpi =
            kotlin.math.round(config.densityDpi / scale).toInt()
        if (config.densityDpi <= 0 || metrics.densityDpi != expectedProjectedDensityDpi) {
            return raw
        }
        val sourceWidthDp = maxOf(1, kotlin.math.round(raw.widthDp / scale).toInt())
        val sourceHeightDp = maxOf(1, kotlin.math.round(raw.heightDp / scale).toInt())
        val sourceSmallestWidthDp = maxOf(1, kotlin.math.round(raw.smallestWidthDp / scale).toInt())
        val sourceDensityDpi = maxOf(1, kotlin.math.round(raw.densityDpi * scale).toInt())
        val expectedWidthPx = kotlin.math.round(sourceWidthDp * sourceDensityDpi / 160f).toInt()
        val expectedHeightPx = kotlin.math.round(sourceHeightDp * sourceDensityDpi / 160f).toInt()
        val targetSmallestWidthDp =
            maxOf(1, kotlin.math.round(sourceSmallestWidthDp * scale).toInt())
        if (targetSmallestWidthDp != raw.smallestWidthDp ||
            kotlin.math.abs(expectedWidthPx - metrics.widthPixels) > 2 ||
            kotlin.math.abs(expectedHeightPx - metrics.heightPixels) > 2
        ) return raw
        return NormalizedSource(
            sourceWidthDp,
            sourceHeightDp,
            sourceSmallestWidthDp,
            sourceDensityDpi,
            "projected-input->physical",
        )
    }

    private fun resolveTargetSmallestWidthDp(
        targetSpec: ViewportTargetSpec?,
        sourceSmallestWidthDp: Int
    ): Int {
        if (targetSpec == null || !targetSpec.isEnabled() || sourceSmallestWidthDp <= 0) return 0
        if (targetSpec.isAbsoluteDp()) return targetSpec.absoluteWidthDp()
        if (targetSpec.isRelativeScale()) {
            return maxOf(
                1,
                kotlin.math.round(sourceSmallestWidthDp * targetSpec.scaleMilliPercent() / 100000f)
                    .toInt()
            )
        }
        return 0
    }
}
