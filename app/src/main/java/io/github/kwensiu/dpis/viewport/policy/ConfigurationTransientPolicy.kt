package io.github.kwensiu.dpis.viewport.policy

import android.content.res.Configuration

/**
 * Rejects a configuration that cannot describe a real device display.
 *
 * Platform observers deliver intermediate configurations while a window is
 * being laid out. Projecting one of those produces a result that no real
 * callback can build on, so the Resources routes skip it.
 *
 * A rejection must be conclusive, because a false positive silently disables
 * the route for a real device. The policy therefore requires two independent
 * signals that agree: a density outside the platform's density range and a dp
 * rectangle outside the range any real screen reports. A genuinely compact
 * watch or a large tablet has a normal density and keeps its route.
 *
 * See `docs/modern-runtime-resync.md` and `docs/legacy-runtime-resync.md` for
 * the diagnostic captures that established these bounds.
 */
object ConfigurationTransientPolicy {
    /** Densest density bucket defined by the platform. */
    const val MAX_PLAUSIBLE_DENSITY_DPI = 1120

    /** No real Android screen reports a dp rectangle smaller than this. */
    private const val MIN_PLAUSIBLE_WIDTH_DP = 60
    private const val MIN_PLAUSIBLE_HEIGHT_DP = 60

    /** No real Android screen reports a dp rectangle larger than this. */
    private const val MAX_PLAUSIBLE_WIDTH_DP = 1600
    private const val MAX_PLAUSIBLE_HEIGHT_DP = 3400

    @JvmStatic
    fun isTransient(config: Configuration?): Boolean {
        if (config == null) return false
        val density = config.densityDpi
        // A callback that carries no dimensions still carries a valid density;
        // font and metrics handling must keep working for it.
        if (density <= 0) return false
        if (density <= MAX_PLAUSIBLE_DENSITY_DPI) return false
        val widthDp = config.screenWidthDp
        val heightDp = config.screenHeightDp
        if (widthDp <= 0 || heightDp <= 0) return false
        val tinySurface = widthDp < MIN_PLAUSIBLE_WIDTH_DP || heightDp < MIN_PLAUSIBLE_HEIGHT_DP
        val hugeSurface = widthDp > MAX_PLAUSIBLE_WIDTH_DP || heightDp > MAX_PLAUSIBLE_HEIGHT_DP
        return tinySurface || hugeSurface
    }
}
