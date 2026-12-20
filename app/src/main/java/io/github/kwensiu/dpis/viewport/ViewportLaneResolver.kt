package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState

/** Single ownership decision for a Resources callback's physical rectangle. */
object ViewportLaneResolver {
    enum class Lane { DISPLAY, INSET_CONTENT, WINDOW, UNKNOWN }

    data class Decision(
        val lane: Lane,
        val markerDisplayPixelsMatch: Boolean,
        val reason: String,
    ) {
        val allowsDisplayResult: Boolean
            get() = lane == Lane.DISPLAY && markerDisplayPixelsMatch
    }

    @JvmStatic
    fun resolve(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        marker: ViewportRuntimeRecord?,
    ): Decision {
        return resolveInternal(
            packageName,
            config,
            metrics?.widthPixels ?: 0,
            metrics?.heightPixels ?: 0,
            marker?.provenance,
            marker?.displayScoped() == true,
            marker?.virtualDisplayResult?.widthPx,
            marker?.virtualDisplayResult?.heightPx,
        )
    }

    @JvmStatic
    fun resolve(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        marker: ViewportRuntimeMarkerBridge.MarkerRecord?,
    ): Decision {
        return resolveInternal(
            packageName,
            config,
            metrics?.widthPixels ?: 0,
            metrics?.heightPixels ?: 0,
            marker?.provenance,
            marker?.scope == ViewportSourceSnapshot.SCOPE_DISPLAY,
            marker?.resultWidthDp?.let { dp ->
                marker.resultDensityDpi.takeIf { it > 0 }?.let { dpi ->
                    kotlin.math.round(dp * (dpi / 160f)).toInt()
                }
            },
            marker?.resultHeightDp?.let { dp ->
                marker.resultDensityDpi.takeIf { it > 0 }?.let { dpi ->
                    kotlin.math.round(dp * (dpi / 160f)).toInt()
                }
            },
        )
    }

    private fun resolveInternal(
        packageName: String?,
        config: Configuration?,
        width: Int,
        height: Int,
        provenance: String?,
        displayScoped: Boolean,
        markerWidth: Int?,
        markerHeight: Int?,
    ): Decision {
        val markerMatches = markerWidth != null && markerHeight != null &&
            kotlin.math.abs(markerWidth - width) <= 2 &&
            kotlin.math.abs(markerHeight - height) <= 2
        if (config != null &&
            (ViewportConfigurationScope.isWindowScoped(config) ||
                WindowBoundsState.matchesWindowConfiguration(packageName, config))
        ) {
            return Decision(Lane.WINDOW, markerMatches, "window_configuration")
        }
        if (provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
            displayScoped && markerMatches
        ) {
            return Decision(Lane.DISPLAY, true, "system_marker_pixels")
        }
        if (WindowBoundsState.matchesWindowMetrics(packageName, width, height)) {
            return Decision(Lane.WINDOW, markerMatches, "window_metrics")
        }
        if (isInsetContent(packageName, config, width, height)) {
            return Decision(Lane.INSET_CONTENT, markerMatches, "inset_content")
        }
        if (provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
            displayScoped && markerWidth != null && markerHeight != null && width > 0 && height > 0
        ) {
            return Decision(Lane.UNKNOWN, false, "marker_shape_mismatch")
        }
        return Decision(Lane.UNKNOWN, markerMatches, "insufficient_evidence")
    }

    private fun isInsetContent(
        packageName: String?,
        config: Configuration?,
        width: Int,
        height: Int,
    ): Boolean {
        if (width <= 0 || height <= 0 ||
            !WindowBoundsState.matchesDisplayPixels(packageName, width, height)
        ) {
            return false
        }
        val configHeight = config?.let {
            if (it.densityDpi > 0 && it.screenHeightDp > 0) {
                kotlin.math.round(it.screenHeightDp * (it.densityDpi / 160f)).toInt()
            } else 0
        } ?: 0
        return configHeight > 0 && kotlin.math.abs(configHeight - height) > 2
    }
}
