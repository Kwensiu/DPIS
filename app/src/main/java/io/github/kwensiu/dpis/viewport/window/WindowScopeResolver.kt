package io.github.kwensiu.dpis.viewport.window

import android.content.res.Configuration

/** Ordered window classification. Explicit actual bounds are authoritative only when they prove a scope. */
object WindowScopeResolver {
    private val detectors = mutableListOf<WindowScopeDetector>(
        ColorOsWindowScopeDetector,
        GenericWindowScopeDetector,
    )


    /** Adds vendor or framework evidence without changing the common resolver contract. */
    @JvmStatic
    @Synchronized
    fun register(detector: WindowScopeDetector) {
        if (detector !in detectors) detectors.add(0, detector)
    }

    @JvmStatic
    @Synchronized
    fun resetForTest() {
        detectors.clear()
        detectors.add(ColorOsWindowScopeDetector)
        detectors.add(GenericWindowScopeDetector)
    }

    @JvmStatic
    fun resolve(configuration: Configuration?, taskInfo: Any? = null): WindowScopeDecision {
        return resolve(configuration, taskInfo, null)
    }

    @JvmStatic
    fun resolve(
        configuration: Configuration?,
        taskInfo: Any?,
        actualWindowBounds: android.graphics.Rect?,
    ): WindowScopeDecision {
        val input = WindowScopeInput(configuration, taskInfo, actualWindowBounds)
        val snapshot = synchronized(this) { detectors.toList() }
        val customDecision = snapshot
            .filter { it !== ColorOsWindowScopeDetector && it !== GenericWindowScopeDetector }
            .firstNotNullOfOrNull { it.detect(input) }
        if (customDecision != null) {
            return customDecision
        }
        val boundsDecision = actualWindowBoundsDecision(configuration, actualWindowBounds)
            ?: actualWindowBounds?.let {
                GenericWindowScopeDetector.detect(input)
            }?.takeIf { it.kind == WindowScopeKind.WINDOW }
        if (boundsDecision != null) {
            return boundsDecision
        }
        return snapshot.firstNotNullOfOrNull { it.detect(input) }
            ?: WindowScopeDecision(WindowScopeKind.UNKNOWN)
    }

    /**
     * Only conclusive actual-bounds evidence may short-circuit the ordered
     * detector chain. A bounds value that proves neither a smaller window nor a
     * full-display match says nothing about the scope, so the caller must keep
     * consulting the vendor and configuration detectors instead of treating the
     * launch as unclassifiable.
     */
    private fun actualWindowBoundsDecision(
        configuration: Configuration?,
        bounds: android.graphics.Rect?,
    ): WindowScopeDecision? {
        if (configuration == null || bounds == null ||
            configuration.screenWidthDp <= 0 || configuration.screenHeightDp <= 0 ||
            configuration.densityDpi <= 0
        ) {
            return null
        }
        val boundsWidth = bounds.right - bounds.left
        val boundsHeight = bounds.bottom - bounds.top
        if (boundsWidth <= 0 || boundsHeight <= 0) {
            return null
        }
        val platformDecision = GenericWindowScopeDetector.detect(
            WindowScopeInput(configuration, actualWindowBounds = bounds),
        )
        return platformDecision?.takeIf {
            it.evidence == WindowScopeEvidence.PLATFORM_MAX_BOUNDS ||
                it.kind == WindowScopeKind.WINDOW
        }
    }

    @JvmStatic
    fun isWindowScoped(configuration: Configuration?, taskInfo: Any? = null): Boolean {
        return resolve(configuration, taskInfo).kind == WindowScopeKind.WINDOW
    }

    @JvmStatic
    fun isWindowScoped(
        configuration: Configuration?,
        taskInfo: Any?,
        actualWindowBounds: android.graphics.Rect?,
    ): Boolean = resolve(configuration, taskInfo, actualWindowBounds).kind == WindowScopeKind.WINDOW
}
