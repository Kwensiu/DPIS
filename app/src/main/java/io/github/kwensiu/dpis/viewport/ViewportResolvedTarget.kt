package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState

object ViewportResolvedTarget {
    @JvmStatic
    fun viewportResult(
        resolution: ViewportTargetResolution?,
        windowScoped: Boolean,
    ): ViewportOverride.Result? =
        viewportResult(resolution, windowScoped, null)

    @JvmStatic
    fun viewportResult(
        resolution: ViewportTargetResolution?,
        windowScoped: Boolean,
        sourceConfig: Configuration?,
    ): ViewportOverride.Result? {
        val result = resolution?.record?.viewportResult
        if (windowScoped || result == null || result.widthDp <= 0 || result.heightDp <= 0 ||
            result.smallestWidthDp <= 0 || result.densityDpi <= 0
        ) return null
        return result.takeIf { sameOrientation(sourceConfig, it) }
    }

    private fun sameOrientation(
        sourceConfig: Configuration?,
        result: ViewportOverride.Result?,
    ): Boolean {
        if (sourceConfig == null || sourceConfig.screenWidthDp <= 0 || sourceConfig.screenHeightDp <= 0 ||
            result == null || result.widthDp <= 0 || result.heightDp <= 0
        ) return true
        val sourceCompare = sourceConfig.screenWidthDp.compareTo(sourceConfig.screenHeightDp)
        val resultCompare = result.widthDp.compareTo(result.heightDp)
        return sourceCompare == 0 || resultCompare == 0 || sourceCompare == resultCompare
    }

    @JvmStatic
    fun viewportResult(result: VirtualDisplayOverride.Result?): ViewportOverride.Result? {
        if (result == null || result.widthDp <= 0 || result.heightDp <= 0 ||
            result.smallestWidthDp <= 0 || result.densityDpi <= 0
        ) return null
        return ViewportOverride.Result(
            result.widthDp,
            result.heightDp,
            result.smallestWidthDp,
            result.densityDpi,
        )
    }

    @JvmStatic
    fun virtualDisplayResult(
        resolution: ViewportTargetResolution?,
        targetViewportWidth: Int?,
    ): VirtualDisplayOverride.Result? {
        val record = resolution?.record ?: return null
        if (record.virtualDisplayResult != null) return record.virtualDisplayResult
        val packageName = record.packageName ?: return null
        val targetSpec = resolution.spec
        val routeGeneration = record.routeGeneration
        return VirtualDisplayState.getForTarget(
            packageName,
            targetSpec,
            targetViewportWidth,
            routeGeneration,
        )
    }


    @JvmStatic
    fun appProcessWindowMetricsResult(
        config: Configuration?,
        resolution: ViewportTargetResolution?,
        targetViewportWidth: Int?,
    ): ViewportOverride.Result? {
        if (config == null || resolution == null || !resolution.isAppProcessBorrowTarget ||
            targetViewportWidth == null || targetViewportWidth <= 0
        ) return null
        // A borrowed window owns its configuration density; the published display density
        // must not leak into its metrics while only the window geometry is projected.
        val densityDpi = config.densityDpi.takeIf { it > 0 } ?: ViewportOverride.derive(
            config,
            targetViewportWidth,
            false,
            null
        )?.densityDpi ?: 0
        if (densityDpi <= 0) return null
        return ViewportOverride.Result(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            densityDpi,
        )
    }
}
