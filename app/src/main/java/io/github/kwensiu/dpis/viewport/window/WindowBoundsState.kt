package io.github.kwensiu.dpis.viewport.window

import android.content.res.Configuration
import android.graphics.Rect
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState.DISPLAY_PIXEL_TOLERANCE
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState.matchesDisplay
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.round

/** Bounded physical window evidence shared by the app-process viewport hooks. */
object WindowBoundsState {
    private const val CONFIGURATION_ASPECT_TOLERANCE = 0.04f
    private const val FULLSCREEN_CONFIRMATION_COUNT = 2
    private const val MAX_TRACKED_METRICS_SOURCES = 8
    /**
     * The dp round trip can move a rectangle by a few pixels.
     *
     * The reference device reconstructs `2376px -> 792dp -> 942dp -> 2379px`, so the
     * published display is three pixels taller than the real surface. A one-pixel
     * tolerance left the fullscreen frame unmatched, the baseline unset, and the window
     * episode permanent.
     */
    private const val DISPLAY_PIXEL_TOLERANCE = 3
    private const val NEAR_FULLSCREEN_HEIGHT_RATIO = 0.9f

    private class PackageState(
        var displayBaseline: PhysicalBounds? = null,
        var activeWindow: PhysicalBounds? = null,
        var fullscreenStreak: Int = 0,
        val metricsSources: IdentityHashMap<Any, MetricsSourceState> = IdentityHashMap(),
    )

    private class MetricsSourceState(
        var observedWindow: Boolean = false,
    )

    data class PhysicalBounds(
        val width: Int,
        val height: Int,
    )

    private val states = LinkedHashMap<String, PackageState>()

    @JvmStatic
    @Synchronized
    fun record(packageName: String?, bounds: Rect?, metricsSource: Any?) {
        if (bounds == null) {
            return
        }
        recordInternal(
            packageName,
            bounds.left,
            bounds.top,
            bounds.right,
            bounds.bottom,
            metricsSource,
        )
    }

    /**
     * Records a metrics observation and reports whether stale display state may
     * be invalidated for this observation.
     *
     * A confirmed fullscreen episode may invalidate. Before any window exists,
     * only an origin rect that does not fit inside the stored display may.
     * A top-left split or freeform that still fits must not clear it.
     */
    @JvmStatic
    @Synchronized
    fun recordAndShouldInvalidateDisplay(
        packageName: String?,
        bounds: Rect?,
        metricsSource: Any?,
    ): Boolean {
        if (bounds == null || packageName.isNullOrBlank()) {
            return false
        }
        val hadActiveWindow = states[packageName]?.activeWindow != null
        recordInternal(
            packageName,
            bounds.left,
            bounds.top,
            bounds.right,
            bounds.bottom,
            metricsSource,
        )
        val episodeEnded = hadActiveWindow && states[packageName]?.activeWindow == null
        if (episodeEnded) {
            return true
        }
        if (hadActiveWindow) {
            return false
        }
        return originExceedsStoredDisplay(packageName, bounds)
    }

    @JvmStatic
    @Synchronized
    fun record(packageName: String?, left: Int, top: Int, right: Int, bottom: Int) {
        recordInternal(packageName, left, top, right, bottom, null)
    }

    @Synchronized
    private fun recordInternal(
        packageName: String?,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        metricsSource: Any?,
    ) {
        if (packageName.isNullOrBlank() || right <= left || bottom <= top) return
        val display = displayForPackage(packageName)
        val bounds = PhysicalBounds(right - left, bottom - top)
        val state = states.getOrPut(packageName) { PackageState() }
        val displayBounds = display?.let { PhysicalBounds(it.widthPx, it.heightPx) }
        val boundsAreTheDisplay = displayBounds != null && matchesDisplay(bounds, displayBounds)
        /**
         * A fullscreen surface establishes the baseline even when a window is active.
         *
         * The published display rectangle is reconstructed from dp and can be a few
         * pixels wider than the real surface (`1081x2379` against `1080x2376`), so the
         * baseline must come from [VirtualDisplayState] rather than from the observed
         * rectangle. Without this the baseline stays null after a window episode and the
         * episode can never end.
         */
        if (left == 0 && top == 0 && boundsAreTheDisplay) {
            state.displayBaseline = displayBounds
        }
        if (displayBounds != null && left == 0 && top == 0 && !boundsAreTheDisplay &&
            isNearFullscreenContentArea(bounds, displayBounds)
        ) {
            // A system-bar-excluded content area is not proof of a separate
            // window. In particular, ColorOS reports 1080x2208 for a
            // fullscreen surface on a 1080x2376 display.
            return
        }
        if (!boundsAreTheDisplay && left == 0 && top == 0 &&
            displayBounds != null &&
            state.displayBaseline == null &&
            (bounds.width > displayBounds.width || bounds.height > displayBounds.height)
        ) {
            // Stored pixels are a window. This larger origin rect is the display,
            // and it has to stay after that stored state is cleared.
            state.displayBaseline = bounds
        }
        val isFullscreen = left == 0 && top == 0 &&
            (state.displayBaseline?.let { matchesDisplay(bounds, it) } == true)
        val sourceState = metricsSource?.let { source ->
            state.metricsSources[source] ?: run {
                // WindowMetrics instances may be short-lived. Keep this
                // identity evidence bounded and fail closed if it churns.
                if (state.metricsSources.size >= MAX_TRACKED_METRICS_SOURCES) {
                    state.metricsSources.clear()
                }
                MetricsSourceState().also { state.metricsSources[source] = it }
            }
        }
        if (isFullscreen) {
            // WindowMetrics instances are often replaced across a real
            // fullscreen transition, so source identity is evidence only;
            // stable fullscreen geometry is confirmed across the global
            // observation sequence below. A single display-context callback
            // therefore cannot close the active episode by itself.
            state.fullscreenStreak++
            if (state.activeWindow != null
                && state.fullscreenStreak >= FULLSCREEN_CONFIRMATION_COUNT
            ) {
                state.activeWindow = null
                state.metricsSources.clear()
                // The active window episode ended. Invalidate once, after the
                // boundary is confirmed, so interleaved display metrics cannot
                // make resource reads alternate between two geometries.
                ResourcesMetricsReadReuse.bump()
            }
            return
        }

        sourceState?.let { it.observedWindow = true }
        val changed = state.activeWindow != bounds || state.fullscreenStreak > 0
        state.activeWindow = bounds
        state.fullscreenStreak = 0
        if (changed) {
            // Resources.getDisplayMetrics() may otherwise reuse fullscreen
            // values during the first read after a window transition.
            ResourcesMetricsReadReuse.bump()
        }
    }

    /** Returns true when bounded physical bounds contradict the display baseline. */
    @JvmStatic
    @Synchronized
    fun isRecentWindow(packageName: String?, reference: ViewportOverride.Result?): Boolean {
        if (packageName.isNullOrBlank() || reference == null
            || reference.widthDp <= 0 || reference.heightDp <= 0
        ) {
            return false
        }
        // Without a display baseline, bounds alone cannot prove that the
        // configuration belongs to a window rather than a new display.
        val state = states[packageName] ?: return false
        val window = state.activeWindow ?: return false
        val display = state.displayBaseline ?: displayForPackage(packageName)?.let {
            PhysicalBounds(it.widthPx, it.heightPx)
        } ?: return true
        if (display.width <= 0 || display.height <= 0) return true
        val referenceAspect = reference.widthDp.toFloat() / reference.heightDp.toFloat()
        val sourceAspect = window.width.toFloat() / window.height.toFloat()
        return window != display || abs(sourceAspect - referenceAspect) > 0.15f
    }

    /** Matches each Resources callback to the observed window with the same shape. */
    @JvmStatic
    @Synchronized
    fun matchesWindowConfiguration(packageName: String?, config: Configuration?): Boolean {
        if (packageName.isNullOrBlank() || config == null
            || config.screenWidthDp <= 0 || config.screenHeightDp <= 0
        ) {
            return false
        }
        val window = states[packageName]?.activeWindow ?: return false
        val configurationAspect = config.screenWidthDp.toFloat() / config.screenHeightDp
        val boundsAspect = window.width.toFloat() / window.height.toFloat()
        return abs(boundsAspect - configurationAspect) <= CONFIGURATION_ASPECT_TOLERANCE
    }

    /**
     * Keeps copied display-shaped launch data window-scoped only until the
     * fullscreen transition has started. Retained activeWindow evidence is
     * confirmation state after that point, not ownership for every callback.
     */
    @JvmStatic
    @Synchronized
    fun isWindowScopedForConfiguration(packageName: String?, config: Configuration?): Boolean {
        if (matchesWindowConfiguration(packageName, config)) {
            return true
        }
        if (packageName.isNullOrBlank() || config == null ||
            config.screenWidthDp <= 0 || config.screenHeightDp <= 0 ||
            config.densityDpi <= 0
        ) {
            return false
        }
        val state = states[packageName]
        if ((state?.fullscreenStreak ?: 0) > 0 && state?.activeWindow != null) {
            return false
        }
        val display = state?.displayBaseline ?: displayForPackage(packageName)?.let {
            PhysicalBounds(it.widthPx, it.heightPx)
        } ?: return false
        val width = round(config.screenWidthDp * (config.densityDpi / 160f)).toInt()
        val height = round(config.screenHeightDp * (config.densityDpi / 160f)).toInt()
        // Some floating-window implementations never expose WindowMetrics to
        // the app process. A configuration whose physical pixels differ from
        // the published display is still unambiguous window evidence.
        if (state?.activeWindow == null) {
            val bounds = PhysicalBounds(width, height)
            return isSystemServerOwned(packageName) &&
                width > 0 && height > 0 &&
                !matchesDisplay(width, height, display) &&
                !isNearFullscreenContentArea(bounds, display)
        }
        return matchesDisplay(width, height, display)
    }

    /**
     * Picks the pixels this callback should use.
     *
     * A size that is not the display replaces the remembered window. A size that
     * still matches the display keeps the remembered window when they share an
     * orientation, so one stale fullscreen read cannot drop an active window.
     * A remembered window in the other orientation is left in place and is not
     * returned; the caller uses the configuration's own size.
     */
    @JvmStatic
    @Synchronized
    fun pixelsForCallback(packageName: String?, ownWidth: Int, ownHeight: Int): PhysicalBounds? {
        if (packageName.isNullOrBlank()) return null
        val display = displayPixels(packageName)
        if (display != null && ownWidth > 0 && ownHeight > 0 &&
            !matchesDisplay(ownWidth, ownHeight, display)
        ) {
            recordInternal(packageName, 0, 0, ownWidth, ownHeight, null)
            return PhysicalBounds(ownWidth, ownHeight)
        }
        val window = states[packageName]?.activeWindow
        if (display != null && window != null &&
            ownWidth > 0 && ownHeight > 0 &&
            matchesDisplay(ownWidth, ownHeight, display) &&
            !sameOrientation(window, display)
        ) {
            return null
        }
        return window
    }

    /** Uses this configuration's own dp and density as its pixel size. */
    @JvmStatic
    fun pixelsForConfiguration(packageName: String?, config: Configuration?): PhysicalBounds? {
        if (config == null || config.densityDpi <= 0 ||
            config.screenWidthDp <= 0 || config.screenHeightDp <= 0
        ) {
            return currentWindowBounds(packageName)
        }
        val density = config.densityDpi / 160f
        return pixelsForCallback(
            packageName,
            round(config.screenWidthDp * density).toInt(),
            round(config.screenHeightDp * density).toInt(),
        )
    }

    /** Returns the latest non-fullscreen physical bounds for this package. */
    @JvmStatic
    @Synchronized
    fun currentWindowBounds(packageName: String?): PhysicalBounds? {
        if (packageName.isNullOrBlank()) return null
        return states[packageName]?.activeWindow
    }

    @JvmStatic
    @Synchronized
    fun hasActiveWindow(packageName: String?): Boolean {
        return currentWindowBounds(packageName) != null
    }

    @JvmStatic
    @Synchronized
    fun resetForHotReload() {
        states.clear()
    }

    @JvmStatic
    @Synchronized
    fun clearForTest() {
        resetForHotReload()
    }

    private fun originExceedsStoredDisplay(packageName: String?, bounds: Rect): Boolean {
        if (bounds.left != 0 || bounds.top != 0) {
            return false
        }
        val display = displayForPackage(packageName) ?: return false
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        return !(display.widthPx <= 0 || display.heightPx <= 0 || width <= 0 || height <= 0) &&
                (width > display.widthPx || height > display.heightPx)
    }

    /** True when this configuration independently represents the known display rectangle. */
    @JvmStatic
    fun matchesDisplayConfiguration(packageName: String?, config: Configuration?): Boolean {
        val bounds = configurationBounds(config) ?: return false
        val display = knownDisplayBounds(packageName) ?: return false
        return matchesDisplay(bounds, display)
    }

    private fun configurationBounds(config: Configuration?): PhysicalBounds? {
        if (config == null || config.densityDpi <= 0 ||
            config.screenWidthDp <= 0 || config.screenHeightDp <= 0
        ) {
            return null
        }
        val density = config.densityDpi / 160f
        return PhysicalBounds(
            round(config.screenWidthDp * density).toInt(),
            round(config.screenHeightDp * density).toInt(),
        )
    }

    /** True when these pixels match the package's known display baseline. */
    fun matchesDisplayPixels(packageName: String?, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val baseline = synchronized(this) { states[packageName]?.displayBaseline }
        return baseline != null && matchesDisplay(width, height, baseline) || matchesDisplayPixelsForPackage(packageName, width, height)
    }

    /**
     * Metrics can arrive before WindowConfiguration catches up. Treat a
     * known window rectangle as WINDOW evidence when it is not the display
     * rectangle, so display-scoped results cannot overwrite inset metrics.
     */
    fun matchesWindowMetrics(packageName: String?, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val window = currentWindowBounds(packageName) ?: return false
        return !(abs(width - window.width) > DISPLAY_PIXEL_TOLERANCE ||
                abs(height - window.height) > DISPLAY_PIXEL_TOLERANCE) && !matchesDisplayPixels(packageName, width, height)
    }

    private fun matchesDisplayPixelsForPackage(packageName: String?, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val display = displayPixels(packageName) ?: return false
        return matchesDisplay(width, height, display)
    }

    /** True when these pixels are the stored display, within one pixel. */
    @JvmStatic
    fun matchesDisplayPixels(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val display = displayPixels() ?: return false
        return matchesDisplay(width, height, display)
    }

    private fun knownDisplayBounds(packageName: String?): PhysicalBounds? =
        displayPixels(packageName) ?: synchronized(this) { states[packageName]?.displayBaseline }

    private fun displayPixels(packageName: String? = null): PhysicalBounds? {
        val display = displayForPackage(packageName) ?: return null
        if (display.widthPx <= 0 || display.heightPx <= 0) return null
        return PhysicalBounds(display.widthPx, display.heightPx)
    }

    private fun displayForPackage(packageName: String?): VirtualDisplayOverride.Result? {
        val name = packageName?.takeIf { it.isNotBlank() } ?: return null
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(name) ?: return null
        return VirtualDisplayState.findDisplayRecordForTarget(
            name,
            snapshot.viewport.targetSpec,
            true,
            snapshot.generation,
        )?.virtualDisplayResult
    }

    private fun isSystemServerOwned(packageName: String?): Boolean {
        val name = packageName?.takeIf { it.isNotBlank() } ?: return false
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(name) ?: return false
        return VirtualDisplayState.isSystemServerOwned(
            name, snapshot.viewport.targetSpec, snapshot.generation,
        )
    }

    private fun matchesDisplay(bounds: PhysicalBounds, display: PhysicalBounds): Boolean =
        matchesDisplay(bounds.width, bounds.height, display)

    private fun matchesDisplay(width: Int, height: Int, display: PhysicalBounds): Boolean {
        return abs(width - display.width) <= DISPLAY_PIXEL_TOLERANCE &&
                abs(height - display.height) <= DISPLAY_PIXEL_TOLERANCE
    }

    /**
     * A content area keeps the display width and a height close to the display's.
     *
     * The width comparison allows [DISPLAY_PIXEL_TOLERANCE] because the published
     * display rectangle is reconstructed from dp and can be a few pixels wider than the
     * surface it describes: `2376px -> 792dp -> 942dp -> 2379px` on the reference
     * device. An exact comparison let a 1080x2208 content area be stored as a window
     * against a 1081-wide display, and every fullscreen callback then became
     * window-scoped. The same tolerance already governs [matchesDisplay].
     */
    /**
     * A content area keeps the display width but is strictly shorter than the display.
     *
     * The width comparison allows [DISPLAY_PIXEL_TOLERANCE] because the published
     * display rectangle is reconstructed from dp and can be a few pixels wider than the
     * surface it describes: `2376px -> 792dp -> 942dp -> 2379px` on the reference
     * device. The same tolerance already governs [matchesDisplay].
     *
     * The height must also differ by more than that tolerance. Without this the real
     * fullscreen surface (`1080x2376`) counts as a content area of the published
     * display (`1081x2379`) and is discarded, so the baseline is never set and the
     * window episode never ends.
     */
    private fun isNearFullscreenContentArea(
        bounds: PhysicalBounds,
        display: PhysicalBounds,
    ): Boolean {
        return abs(bounds.width - display.width) <= DISPLAY_PIXEL_TOLERANCE &&
            bounds.height < display.height - DISPLAY_PIXEL_TOLERANCE &&
            bounds.height.toFloat() / display.height >= NEAR_FULLSCREEN_HEIGHT_RATIO
    }

    private fun sameOrientation(left: PhysicalBounds, right: PhysicalBounds): Boolean {
        val leftCompare = left.width.compareTo(left.height)
        val rightCompare = right.width.compareTo(right.height)
        return leftCompare == 0 || rightCompare == 0 || leftCompare == rightCompare
    }
}
