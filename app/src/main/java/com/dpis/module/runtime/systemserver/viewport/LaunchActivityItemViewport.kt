package com.dpis.module.runtime.systemserver.viewport

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Process
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.systemserver.selection.PackageUidResolver
import com.dpis.module.viewport.PerAppDisplayEnvironment
import com.dpis.module.viewport.PerAppDisplayOverrideCalculator
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportSourceSnapshot
import kotlin.math.roundToInt

/**
 * LaunchActivityItem is hooked before and after construction. The second pass
 * must keep the first result: dp rebuilt from the density the first pass wrote
 * does not invert the scale.
 */
object LaunchActivityItemViewport {
    @JvmStatic
    fun resolve(
        packageName: String?,
        baseConfiguration: Configuration?,
        widthPx: Int,
        heightPx: Int,
        config: PerAppDisplayConfig?,
        userId: Int? = null,
        actualWindowBounds: Rect? = null,
    ): PerAppDisplayEnvironment? {
        if (baseConfiguration == null || config == null) {
            return null
        }
        val alreadyApplied = alreadyAppliedRelativeScale(
            packageName, baseConfiguration, widthPx, heightPx, config, userId, actualWindowBounds,
        )
        if (alreadyApplied != null) {
            return alreadyApplied
        }
        if (alreadyAtAbsoluteTarget(baseConfiguration, config)) {
            return environmentKeepingCurrentDp(baseConfiguration, widthPx, heightPx)
        }
        val physicalConfiguration = configurationForPhysicalDisplay(
            baseConfiguration, widthPx, heightPx,
        )
        val environment = PerAppDisplayOverrideCalculator.calculate(
            physicalConfiguration, widthPx, heightPx, config.targetViewportSpec,
        )
        return RelativeViewport.gateLaunchViewportMarker(
            packageName,
            baseConfiguration,
            environment,
            config,
            userId,
            actualWindowBounds,
        )
    }

    private fun alreadyAtAbsoluteTarget(
        configuration: Configuration?,
        config: PerAppDisplayConfig?,
    ): Boolean {
        if (configuration == null || config == null ||
            !config.targetViewportSpec.isAbsoluteDp()
        ) {
            return false
        }
        val targetWidthDp = config.targetViewportSpec.absoluteWidthDp()
        return targetWidthDp > 0 &&
                configuration.smallestScreenWidthDp == targetWidthDp &&
                configuration.screenWidthDp > 0 &&
                configuration.screenHeightDp > 0 &&
                configuration.densityDpi > 0
    }

    private fun environmentKeepingCurrentDp(
        configuration: Configuration,
        widthPx: Int,
        heightPx: Int,
    ): PerAppDisplayEnvironment = PerAppDisplayEnvironment(
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.smallestScreenWidthDp,
        configuration.densityDpi,
        widthPx,
        heightPx,
    )

    private fun alreadyAppliedRelativeScale(
        packageName: String?,
        configuration: Configuration?,
        widthPx: Int,
        heightPx: Int,
        config: PerAppDisplayConfig?,
        userId: Int? = null,
        actualWindowBounds: Rect? = null,
    ): PerAppDisplayEnvironment? {
        if (packageName == null || configuration == null || config == null ||
            !config.targetViewportSpec.isRelativeScale()
        ) {
            return null
        }
        val scope = if (ViewportConfigurationScope.isWindowScoped(
                configuration,
                null,
                actualWindowBounds,
            )
        ) {
            ViewportSourceSnapshot.SCOPE_WINDOW
        } else {
            ViewportSourceSnapshot.SCOPE_DISPLAY
        }
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            config.targetViewportSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
            userId ?: currentUserId(),
        )
        if (!markerResultMatchesPixels(marker, widthPx, heightPx)) {
            // A persisted marker may outlive a window/display transition. Do
            // not treat an impossible result (for example 299x658@650 for a
            // 1080x2376 display) as already applied; that would dispatch a
            // wrong configuration and force a visible second relaunch.
            return null
        }
        if (RelativeViewport.isAlreadyApplied(configuration, scope, marker)) {
            return environmentKeepingCurrentDp(configuration, widthPx, heightPx)
        }
        if (scope == ViewportSourceSnapshot.SCOPE_WINDOW &&
            RelativeViewport.isAlreadyApplied(
                configuration,
                ViewportSourceSnapshot.SCOPE_DISPLAY,
                marker,
            )
        ) {
            return environmentKeepingCurrentDp(configuration, widthPx, heightPx)
        }
        return null
    }

    private fun markerResultMatchesPixels(
        marker: ViewportRuntimeMarkerBridge.ParseResult?,
        widthPx: Int,
        heightPx: Int,
    ): Boolean {
        val record = marker?.record ?: return true
        if (!marker.hit || record.resultWidthDp <= 0 || record.resultHeightDp <= 0 ||
            record.resultDensityDpi <= 0 || widthPx <= 0 || heightPx <= 0
        ) {
            return true
        }
        val expectedWidth = (record.resultWidthDp * record.resultDensityDpi / 160f).roundToInt()
        val expectedHeight = (record.resultHeightDp * record.resultDensityDpi / 160f).roundToInt()
        val widthTolerance = pixelRoundingTolerance(record.resultWidthDp, record.resultDensityDpi)
        val heightTolerance = pixelRoundingTolerance(record.resultHeightDp, record.resultDensityDpi)
        return kotlin.math.abs(expectedWidth - widthPx) <= widthTolerance &&
            kotlin.math.abs(expectedHeight - heightPx) <= heightTolerance
    }

    /**
     * The marker stores integer dp and density values, while the source display
     * pixels are exact. Their reverse conversion can therefore accumulate the
     * two half-unit rounding errors. Keep a small floor for normal density
     * rounding, then scale the bound with the stored result dimensions.
     */
    private fun pixelRoundingTolerance(resultDp: Int, resultDensityDpi: Int): Int =
        maxOf(2, (resultDp + resultDensityDpi + 319) / 320 + 1)

    private fun currentUserId(): Int = try {
        PackageUidResolver.userIdFromUid(Process.myUid()) ?: 0
    } catch (_: RuntimeException) {
        0
    }

    private fun configurationForPhysicalDisplay(
        source: Configuration?,
        widthPx: Int,
        heightPx: Int,
    ): Configuration? {
        if (source == null || widthPx <= 0 || heightPx <= 0 || source.densityDpi <= 0) {
            return source
        }
        val physical = Configuration(source)
        // The copy constructor used in tests can leave densityDpi at zero;
        // preserve the incoming density before deriving the physical display.
        physical.densityDpi = source.densityDpi
        physical.screenWidthDp =
            (widthPx * 160.0f / source.densityDpi).roundToInt().coerceAtLeast(1)
        physical.screenHeightDp =
            (heightPx * 160.0f / source.densityDpi).roundToInt().coerceAtLeast(1)
        physical.smallestScreenWidthDp = minOf(physical.screenWidthDp, physical.screenHeightDp)
        return physical
    }
}
