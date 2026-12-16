package io.github.kwensiu.dpis.runtime.resources


import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.diagnostics.resources.ResourceProjectionDiagnostics
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import kotlin.math.abs
import kotlin.math.roundToInt

internal object ResourceProjectionGeometry {
    fun acceptsDisplayResult(
        result: ViewportOverride.Result?,
        widthPixels: Int,
        heightPixels: Int,
    ): Boolean {
        return !(result == null || widthPixels <= 0 || heightPixels <= 0) && abs(resultPixels(result).first - widthPixels) <= 2 &&
                abs(resultPixels(result).second - heightPixels) <= 2
    }

    fun rejectsSystemMarker(
        reason: String?,
        result: ViewportOverride.Result?,
        widthPixels: Int,
        heightPixels: Int,
        publishedWidthPixels: Int? = null,
        publishedHeightPixels: Int? = null,
    ): Boolean = reason?.startsWith(ViewportTargetResolution.REASON_SYSTEM_MARKER) == true &&
            result != null &&
            if (publishedWidthPixels != null && publishedHeightPixels != null) {
                abs(publishedWidthPixels - widthPixels) > 2 ||
                        abs(publishedHeightPixels - heightPixels) > 2
            } else {
                !acceptsDisplayResult(result, widthPixels, heightPixels)
            }

    /**
     * A display-scoped system marker is only valid for the same physical
     * rectangle that it published. VirtualDisplayState can temporarily carry
     * an inset rectangle during startup, so it is not a sufficient authority
     * for this check.
     */
    fun systemMarkerPixelsMatchInput(
        packageName: String?,
        resolution: ViewportTargetResolution,
        widthPixels: Int,
        heightPixels: Int,
    ): Boolean {
        val record = resolution.record ?: return true
        if (record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
            !record.displayScoped()
        ) {
            return true
        }
        val published = record.virtualDisplayResult ?: return false
        ResourceProjectionDiagnostics.systemMarkerEntered(
            packageName, published, widthPixels, heightPixels, resolution,
        )
        return abs(published.widthPx - widthPixels) <= 2 &&
                abs(published.heightPx - heightPixels) <= 2
    }

    fun resultPixels(result: ViewportOverride.Result): Pair<Int, Int> =
        Pair(
            kotlin.math.round(result.widthDp * (result.densityDpi / 160f)).toInt(),
            kotlin.math.round(result.heightDp * (result.densityDpi / 160f)).toInt(),
        )

    fun canonicalDisplayResult(
        result: ViewportOverride.Result?,
        stableTarget: VirtualDisplayOverride.Result?,
        windowScoped: Boolean,
        ownPixelsMatchDisplay: Boolean,
        metrics: DisplayMetrics?,
    ): ViewportOverride.Result? {
        if (result == null || windowScoped || !ownPixelsMatchDisplay ||
            stableTarget == null || metrics == null ||
            abs(metrics.widthPixels - stableTarget.widthPx) > 2 ||
            abs(metrics.heightPixels - stableTarget.heightPx) > 2 ||
            result.widthDp != stableTarget.widthDp ||
            result.smallestWidthDp != stableTarget.smallestWidthDp ||
            result.densityDpi != stableTarget.densityDpi ||
            abs(result.heightDp - stableTarget.heightDp) > 1
        ) {
            return result
        }
        return ViewportOverride.Result(
            stableTarget.widthDp,
            stableTarget.heightDp,
            stableTarget.smallestWidthDp,
            stableTarget.densityDpi,
        )
    }

    /** Preserve a published relative display width for a shorter window callback. */
    fun resolveWindowLikeBorrowResult(
        config: Configuration?,
        resolution: ViewportTargetResolution?,
        windowScoped: Boolean,
    ): ViewportOverride.Result? {
        if (config == null || windowScoped || resolution?.record?.viewportResult == null ||
            !resolution.spec.isRelativeScale
        ) return null
        val displayResult = resolution.record.viewportResult
        val matchesTargetWidth = config.screenWidthDp == displayResult.widthDp &&
                config.smallestScreenWidthDp == displayResult.smallestWidthDp
        val shorterThanDisplay = config.screenHeightDp > 0 &&
                config.screenHeightDp < displayResult.heightDp
        if (!matchesTargetWidth || !shorterThanDisplay) return null
        return ViewportOverride.Result(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            displayResult.densityDpi,
        )
    }

    fun differsFromPublishedDisplay(
        packageName: String?,
        config: Configuration,
        resolution: ViewportTargetResolution,
        metrics: DisplayMetrics?,
        routeGeneration: Long,
    ): Boolean {
        if (config.screenWidthDp <= 0 || config.screenHeightDp <= 0 ||
            metrics == null || metrics.widthPixels <= 0 || metrics.heightPixels <= 0
        ) {
            return false
        }
        val reference = ViewportConfigurationScope.publishedRelativeResult(packageName, resolution)
            ?: resolution.record?.viewportResult
            ?: return false
        val displayDensity = reference.densityDpi
        if (displayDensity > 0) {
            val publishedDisplayWidthPx =
                (reference.widthDp * displayDensity / 160f).roundToInt()
            val publishedDisplayHeightPx =
                (reference.heightDp * displayDensity / 160f).roundToInt()
            if (abs(metrics.widthPixels - publishedDisplayWidthPx) <= 2 &&
                metrics.heightPixels < publishedDisplayHeightPx
            ) {
                return false
            }
        }
        val resolvedPackageName = packageName ?: return false
        val display = VirtualDisplayState.findDisplayRecordForTarget(
            resolvedPackageName,
            resolution.spec,
            true,
            routeGeneration,
        )?.virtualDisplayResult
        if (display != null &&
            abs(metrics.widthPixels - display.widthPx) <= 2 &&
            abs(metrics.heightPixels - display.heightPx) <= 2
        ) {
            return false
        }
        if (display != null &&
            abs(metrics.widthPixels - display.widthPx) <= 2 &&
            metrics.heightPixels < display.heightPx
        ) {
            return false
        }
        return ViewportConfigurationScope.isDifferentDisplayAspect(
            config.screenWidthDp,
            config.screenHeightDp,
            reference.widthDp,
            reference.heightDp,
        )
    }
}
