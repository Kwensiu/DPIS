package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import kotlin.math.abs

object VirtualDisplayReuse {
    private const val DISPLAY_PIXEL_TOLERANCE = 1

    @JvmStatic
    fun forMetrics(
        packageName: String?,
        config: Configuration,
        windowScoped: Boolean,
        metricsWidthPixels: Int,
        metricsHeightPixels: Int,
    ): VirtualDisplayOverride.Result? {
        val resolvedPackageName = packageName ?: return null
        val route = ProcessRuntimeSnapshotRegistry.forPackage(resolvedPackageName) ?: return null
        val targetSpec = route.viewport.targetSpec
        val current = VirtualDisplayState.findDisplayRecordForTarget(
            resolvedPackageName, targetSpec, true, route.generation,
        )?.virtualDisplayResult
        if (current != null &&
            configurationMatchesDisplay(config, current) &&
            current.widthPx == metricsWidthPixels &&
            abs(current.heightPx - metricsHeightPixels) > DISPLAY_PIXEL_TOLERANCE
        ) {
            return null
        }
        if (windowScoped || WindowBoundsState.hasActiveWindow(packageName)) {
            return null
        }
        if (current == null ||
            config.smallestScreenWidthDp <= 0 ||
            current.smallestWidthDp != config.smallestScreenWidthDp
        ) {
            return null
        }
        return current
    }

    private fun configurationMatchesDisplay(
        config: Configuration,
        display: VirtualDisplayOverride.Result,
    ): Boolean {
        if (config.densityDpi <= 0 || config.screenWidthDp <= 0 ||
            config.screenHeightDp <= 0 || display.widthPx <= 0 || display.heightPx <= 0
        ) {
            return false
        }
        val density = config.densityDpi / 160f
        val configurationWidthPixels = kotlin.math.round(config.screenWidthDp * density).toInt()
        val configurationHeightPixels = kotlin.math.round(config.screenHeightDp * density).toInt()
        return abs(configurationWidthPixels - display.widthPx) <= DISPLAY_PIXEL_TOLERANCE &&
                abs(configurationHeightPixels - display.heightPx) <= DISPLAY_PIXEL_TOLERANCE
    }
}
