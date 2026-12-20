package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import java.lang.reflect.Field

object ViewportOverride {
    /**
     * The minimum share of the published display height that still counts as the
     * same rectangle.
     *
     * A system-bar content area keeps roughly 93% of the display height, while a real
     * small window keeps about 81%. The threshold sits between those two so a content
     * area is never treated as a separate window and a real window never inherits the
     * display height.
     */
    private const val CONTENT_AREA_MIN_PERCENT = 90L

    class Result(
        @JvmField val widthDp: Int,
        @JvmField val heightDp: Int,
        @JvmField val smallestWidthDp: Int,
        @JvmField val densityDpi: Int,
    )

    @JvmStatic
    fun derive(config: Configuration?, targetWidthDp: Int): Result? =
        derive(config, targetWidthDp, false, null)

    @JvmStatic
    fun derive(
        config: Configuration?,
        targetWidthDp: Int,
        windowScoped: Boolean,
        stableTarget: VirtualDisplayOverride.Result?,
    ): Result? {
        if (config == null || targetWidthDp <= 0) return null
        if (windowScoped) return deriveWindowScoped(config, stableTarget)
        val maxBounds = FullscreenWindowBounds.maxBounds(config)
        return derive(
            config,
            targetWidthDp,
            false,
            null,
            maxBounds?.width() ?: 0,
            maxBounds?.height() ?: 0,
            !expandsToMaxBounds(FullscreenWindowBounds.windowingMode(config)),
        )
    }

    /** Fullscreen screenHeightDp is the app frame. Max bounds are the physical display. */
    @JvmStatic
    fun derive(
        config: Configuration?,
        targetWidthDp: Int,
        windowScoped: Boolean,
        stableTarget: VirtualDisplayOverride.Result?,
        maxWidthPx: Int,
        maxHeightPx: Int,
        smallerWindow: Boolean,
    ): Result? {
        if (config == null || targetWidthDp <= 0) return null
        if (windowScoped) return deriveWindowScoped(config, stableTarget)
        val fullDisplay = fullscreenSourceDp(
            config.screenWidthDp,
            config.screenHeightDp,
            config.densityDpi,
            maxWidthPx,
            maxHeightPx,
            smallerWindow,
        )
        val sourceWidth = fullDisplay?.widthDp
            ?: config.screenWidthDp.takeIf { it > 0 }
            ?: targetWidthDp
        val sourceHeight = fullDisplay?.heightDp
            ?: config.screenHeightDp.takeIf { it > 0 }
            ?: targetWidthDp
        val sourceSmallest = config.smallestScreenWidthDp.takeIf { it > 0 }
            ?: minOf(sourceWidth, sourceHeight)
        val viewportScale = targetWidthDp.toFloat() / sourceSmallest.toFloat()
        val targetWidth = maxOf(1, kotlin.math.round(sourceWidth * viewportScale).toInt())
        val targetHeight = maxOf(1, kotlin.math.round(sourceHeight * viewportScale).toInt())
        val targetDensityDpi = if (config.densityDpi > 0) {
            maxOf(
                1,
                kotlin.math.round(config.densityDpi * sourceSmallest.toFloat() / targetWidthDp)
                    .toInt()
            )
        } else {
            0
        }
        return Result(targetWidth, targetHeight, targetWidthDp, targetDensityDpi)
    }

    /** A full-width Resources frame can exclude system bars while the display remains taller. */
    @JvmStatic
    fun isInsetContentPixels(
        widthPx: Int,
        heightPx: Int,
        displayWidthPx: Int,
        displayHeightPx: Int,
    ): Boolean {
        if (widthPx <= 0 || heightPx <= 0 || displayWidthPx <= 0 || displayHeightPx <= 0) {
            return false
        }
        return kotlin.math.abs(widthPx - displayWidthPx) <= 2 && heightPx < displayHeightPx - 2
    }

    class FullDisplayDp(
        @JvmField val widthDp: Int,
        @JvmField val heightDp: Int,
    )

    @JvmStatic
    fun fullscreenSourceDp(
        screenWidthDp: Int,
        screenHeightDp: Int,
        densityDpi: Int,
        maxWidthPx: Int,
        maxHeightPx: Int,
        smallerWindow: Boolean,
    ): FullDisplayDp? {
        if (smallerWindow || densityDpi <= 0 || maxWidthPx <= 0 || maxHeightPx <= 0) {
            return null
        }
        val widthDp = maxOf(1, kotlin.math.round(maxWidthPx * 160f / densityDpi).toInt())
        val heightDp = maxOf(1, kotlin.math.round(maxHeightPx * 160f / densityDpi).toInt())
        if (widthDp <= screenWidthDp + 1 && heightDp <= screenHeightDp + 1) {
            return null
        }
        return FullDisplayDp(widthDp, heightDp)
    }

    /**
     * Max bounds are the whole display. Expand only when the window mode is
     * known to be fullscreen. An unreadable mode must not give a split window
     * that full height.
     */
    @JvmStatic
    fun expandsToMaxBounds(windowingMode: Int?): Boolean =
        windowingMode != null && windowingMode <= 1

    /**
     * True when the configuration already describes the stable target rectangle.
     *
     * A window callback may carry the content area (`1080x2208`) while the
     * configuration still holds the display height (`942dp` for `2379px`). Both
     * describe the same window at different measurement planes, so recomputing the
     * height from the shorter pixels would report a rectangle the app never
     * published. QQ's `GlobalDisplayMetricsManager` treats that height change as
     * tampering and kills its own process.
     *
     * The configuration is a published result when its width, height and density all
     * agree with the stable target; only then is its height authoritative.
     */
    @JvmStatic
    fun configurationCarriesStableResult(
        config: Configuration?,
        targetWidthDp: Int,
        stableTarget: VirtualDisplayOverride.Result?,
        physicalHeightPx: Int,
    ): Boolean {
        if (config == null || stableTarget == null) return false
        if (stableTarget.heightDp <= 0 || stableTarget.densityDpi <= 0) return false
        if (targetWidthDp > 0 && stableTarget.smallestWidthDp != targetWidthDp) return false
        val matchesConfiguration = config.screenWidthDp == stableTarget.widthDp &&
            config.screenHeightDp == stableTarget.heightDp &&
            config.smallestScreenWidthDp == stableTarget.smallestWidthDp &&
            config.densityDpi == stableTarget.densityDpi
        if (!matchesConfiguration) return false
        /**
         * A real window is materially shorter than the published display.
         *
         * The content area under the system bars is nearly the display height
         * (`2208` against `2379`, about 93%), while a small window is far shorter
         * (`1920` against `2376`, about 81%). Only the near-display case describes
         * the same rectangle at another measurement plane; a real window must still
         * take its own height.
         */
        if (stableTarget.heightPx <= 0 || physicalHeightPx <= 0) return false
        return physicalHeightPx.toLong() * 100L >= stableTarget.heightPx.toLong() * CONTENT_AREA_MIN_PERCENT
    }

    @JvmStatic
    fun deriveWindowScoped(
        config: Configuration?,
        targetWidthDp: Int,
        stableTarget: VirtualDisplayOverride.Result?,
        physicalWidthPx: Int,
        physicalHeightPx: Int,
    ): Result? {
        if (config == null || physicalWidthPx <= 0 || physicalHeightPx <= 0) {
            return derive(config, targetWidthDp, true, stableTarget)
        }
        if (configurationCarriesStableResult(config, targetWidthDp, stableTarget, physicalHeightPx)) {
            return Result(
                stableTarget!!.widthDp,
                stableTarget.heightDp,
                stableTarget.smallestWidthDp,
                stableTarget.densityDpi,
            )
        }
        var densityDpi = if (stableTarget != null && stableTarget.densityDpi > 0 &&
            (targetWidthDp <= 0 || stableTarget.smallestWidthDp == targetWidthDp)
        ) {
            stableTarget.densityDpi
        } else {
            config.densityDpi
        }
        if (targetWidthDp > 0 && config.smallestScreenWidthDp > 0 && config.densityDpi > 0 &&
            (stableTarget == null || stableTarget.smallestWidthDp != targetWidthDp)
        ) {
            densityDpi = densityForWindowTarget(
                config,
                targetWidthDp,
                physicalWidthPx,
                physicalHeightPx,
            )
        }
        if (densityDpi <= 0) {
            return derive(config, targetWidthDp, true, stableTarget)
        }
        val density = DensityOverride.densityFromDpi(densityDpi)
        val widthDp = maxOf(1, kotlin.math.round(physicalWidthPx / density).toInt())
        val heightDp = maxOf(1, kotlin.math.round(physicalHeightPx / density).toInt())
        return Result(widthDp, heightDp, minOf(widthDp, heightDp), densityDpi)
    }

    /**
     * A width that is already the target cannot be scaled again by
     * `density * width / target`. When that width and the physical pixels
     * share an aspect, the density is the one that fits those pixels.
     * A shorter window keeps the density it already has.
     */
    private fun densityForWindowTarget(
        config: Configuration,
        targetWidthDp: Int,
        physicalWidthPx: Int,
        physicalHeightPx: Int,
    ): Int {
        val scaledFromSource = maxOf(
            1,
            kotlin.math.round(
                config.densityDpi * config.smallestScreenWidthDp.toFloat() / targetWidthDp,
            ).toInt(),
        )
        if (config.smallestScreenWidthDp != targetWidthDp || config.screenWidthDp != targetWidthDp) {
            return scaledFromSource
        }
        val fitted = kotlin.math.round(physicalWidthPx * 160f / targetWidthDp).toInt()
        if (fitted <= 0 || config.screenHeightDp <= 0) return scaledFromSource
        val fittedHeight = kotlin.math.round(physicalHeightPx * 160f / fitted).toInt()
        return if (kotlin.math.abs(fittedHeight - config.screenHeightDp) <= 1) fitted else scaledFromSource
    }

    private fun deriveWindowScoped(
        config: Configuration,
        stableTarget: VirtualDisplayOverride.Result?,
    ): Result {
        val sourceWidth = config.screenWidthDp
        val sourceHeight = config.screenHeightDp
        val sourceSmallest = config.smallestScreenWidthDp
        val sourceDensityDpi = config.densityDpi
        if (stableTarget == null || stableTarget.densityDpi <= 0 ||
            sourceWidth <= 0 || sourceHeight <= 0 || sourceDensityDpi <= 0
        ) {
            return Result(sourceWidth, sourceHeight, sourceSmallest, sourceDensityDpi)
        }
        val sourceDensity = DensityOverride.densityFromDpi(sourceDensityDpi)
        val targetDensity = DensityOverride.densityFromDpi(stableTarget.densityDpi)
        val sourceWidthPx = maxOf(1, kotlin.math.round(sourceWidth * sourceDensity).toInt())
        val sourceHeightPx = maxOf(1, kotlin.math.round(sourceHeight * sourceDensity).toInt())
        val targetWidth = maxOf(1, kotlin.math.round(sourceWidthPx / targetDensity).toInt())
        val targetHeight = maxOf(1, kotlin.math.round(sourceHeightPx / targetDensity).toInt())
        return Result(
            targetWidth,
            targetHeight,
            minOf(targetWidth, targetHeight),
            stableTarget.densityDpi
        )
    }

    @JvmStatic
    fun apply(config: Configuration?, result: Result?) {
        apply(config, result, writeDensity = true)
    }

    /**
     * @param writeDensity when false the configuration keeps the process density
     * and only its dp extent is rewritten. Some apps validate
     * `Configuration.densityDpi` against the value they recorded and restart
     * themselves on a mismatch, while they still lay out correctly from the
     * scaled `DisplayMetrics`. Those apps need the extent change without the
     * density change.
     */
    @JvmStatic
    fun apply(config: Configuration?, result: Result?, writeDensity: Boolean) {
        if (config == null || result == null) return
        config.screenWidthDp = result.widthDp
        config.screenHeightDp = result.heightDp
        config.smallestScreenWidthDp = result.smallestWidthDp
        if (writeDensity && result.densityDpi > 0) config.densityDpi = result.densityDpi
        setIntFieldIfPresent(config, "compatScreenWidthDp", result.widthDp)
        setIntFieldIfPresent(config, "compatScreenHeightDp", result.heightDp)
        setIntFieldIfPresent(config, "compatSmallestScreenWidthDp", result.smallestWidthDp)
    }

    private fun setIntFieldIfPresent(config: Configuration, fieldName: String, value: Int) {
        try {
            val field: Field = Configuration::class.java.getField(fieldName)
            field.setInt(config, value)
        } catch (_: ReflectiveOperationException) {
            // Some SDK stubs do not expose compat fields.
        }
    }
}
