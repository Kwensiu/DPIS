package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import android.graphics.Rect
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind

class ViewportSourceSnapshot private constructor(
    @JvmField val widthDp: Int,
    @JvmField val heightDp: Int,
    @JvmField val smallestWidthDp: Int,
    @JvmField val densityDpi: Int,
    @JvmField val widthPx: Int,
    @JvmField val heightPx: Int,
    @JvmField val scope: String,
    @JvmField val trustedPixels: Boolean,
    @JvmField val origin: String,
) {
    companion object {
        const val SCOPE_DISPLAY = "display"
        const val SCOPE_WINDOW = "window"
        const val SCOPE_UNKNOWN = "unknown"
        const val ORIGIN_RESOURCES_IMPL = "resources_impl"
        const val ORIGIN_RESOURCES_MANAGER = "resources_manager"
        const val ORIGIN_RESOURCES_READ = "resources_read"
        const val ORIGIN_SYSTEM_DISPLAY_INFO = "system_display_info"
        const val ORIGIN_SYSTEM_CONFIGURATION = "system_configuration"

        /** Java-facing entry point: no window bounds, so scope comes from dp alone. */
        @JvmStatic
        fun fromConfiguration(
            origin: String?,
            config: Configuration?,
            metrics: DisplayMetrics?,
        ): ViewportSourceSnapshot? = fromConfiguration(origin, config, metrics, null)

        @JvmStatic
        fun fromConfiguration(
            origin: String?,
            config: Configuration?,
            metrics: DisplayMetrics?,
            actualWindowBounds: Rect?,
        ): ViewportSourceSnapshot? {
            if (config == null) return null
            val widthPx = metrics?.widthPixels ?: 0
            val heightPx = metrics?.heightPixels ?: 0
            /**
             * The bounds decide the scope whenever they are available.
             *
             * Without them this resolver only sees the configuration's dp values,
             * so an already-projected window (428x942@404) looks exactly like a
             * display and is classified as SCOPE_DISPLAY. The write side classifies
             * the same object as SCOPE_WINDOW because it does pass bounds. That
             * disagreement let a window read resolve as a display target and
             * recompute its height from callback pixels.
             */
            val scope =
                when (ViewportConfigurationScope.resolveKind(config, null, actualWindowBounds)) {
                    WindowScopeKind.DISPLAY -> SCOPE_DISPLAY
                    WindowScopeKind.WINDOW -> SCOPE_WINDOW
                    WindowScopeKind.UNKNOWN -> if (
                        actualWindowBounds == null &&
                        origin in setOf(ORIGIN_RESOURCES_IMPL, ORIGIN_RESOURCES_MANAGER) &&
                        ViewportConfigurationScope.isValidDisplayConfiguration(config)
                    ) {
                        SCOPE_DISPLAY
                    } else {
                        SCOPE_UNKNOWN
                    }
                }
            return ViewportSourceSnapshot(
                config.screenWidthDp,
                config.screenHeightDp,
                config.smallestScreenWidthDp,
                config.densityDpi,
                widthPx,
                heightPx,
                scope,
                widthPx > 0 && heightPx > 0,
                origin ?: SCOPE_UNKNOWN,
            )
        }

        @JvmStatic
        fun displayInfo(
            origin: String?,
            widthDp: Int,
            heightDp: Int,
            smallestWidthDp: Int,
            densityDpi: Int,
            widthPx: Int,
            heightPx: Int,
        ): ViewportSourceSnapshot = ViewportSourceSnapshot(
            widthDp,
            heightDp,
            smallestWidthDp,
            densityDpi,
            widthPx,
            heightPx,
            SCOPE_DISPLAY,
            widthPx > 0 && heightPx > 0,
            origin ?: ORIGIN_SYSTEM_DISPLAY_INFO,
        )

        @JvmStatic
        fun systemDisplayInfo(
            widthDp: Int,
            heightDp: Int,
            smallestWidthDp: Int,
            densityDpi: Int,
            widthPx: Int,
            heightPx: Int,
        ): ViewportSourceSnapshot = displayInfo(
            ORIGIN_SYSTEM_DISPLAY_INFO, widthDp, heightDp, smallestWidthDp,
            densityDpi, widthPx, heightPx,
        )
    }

    fun validForTargetResolution(): Boolean = widthDp > 0 && heightDp > 0 && smallestWidthDp > 0

    fun hasDensity(): Boolean = densityDpi > 0

    fun displayScoped(): Boolean = SCOPE_DISPLAY == scope

    fun windowScoped(): Boolean = SCOPE_WINDOW == scope

    fun appProcessConsumerScoped(): Boolean =
        ORIGIN_RESOURCES_IMPL == origin ||
            ORIGIN_RESOURCES_MANAGER == origin ||
            ORIGIN_RESOURCES_READ == origin

    fun canPublishFreshRelativeBaseline(): Boolean =
        validForTargetResolution() &&
                trustedPixels &&
                displayScoped() &&
                ORIGIN_RESOURCES_READ != origin

    fun sourceSignature(): String = ViewportRuntimeMarkerBridge.configurationSignature(
        widthDp,
        heightDp,
        smallestWidthDp,
        densityDpi,
        scope,
    )
}
