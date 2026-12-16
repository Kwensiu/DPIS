package io.github.kwensiu.dpis.viewport.state

import io.github.kwensiu.dpis.viewport.ViewportOverride
import java.util.concurrent.ConcurrentHashMap

/** Owns generation-bound results that Resources, Display, and read hooks consume. */
object SettledResourceState {
    private val targets = ConcurrentHashMap<String, ViewportOverride.Result>()
    private val displayDensities = ConcurrentHashMap<String, Int>()

    @Volatile
    var cachedDisplayDensityDpi: Int = 0
        private set

    @JvmStatic
    fun recordSettledTarget(
        packageName: String?,
        generation: Long,
        result: ViewportOverride.Result?
    ) {
        if (packageName.isNullOrBlank() || result == null) return
        if (result.widthDp <= 0 || result.heightDp <= 0 || result.densityDpi <= 0) return
        targets[key(packageName, generation)] = result
    }

    @JvmStatic
    fun settledTargetFor(packageName: String?, generation: Long): ViewportOverride.Result? =
        packageName?.takeIf { it.isNotBlank() }?.let { targets[key(it, generation)] }

    @JvmStatic
    fun recordSettledDisplayDensity(
        packageName: String?,
        generation: Long,
        densityDpi: Int,
        scope: String?,
    ) {
        if (packageName.isNullOrBlank() || densityDpi <= 0 ||
            scope != io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot.SCOPE_DISPLAY
        ) return
        displayDensities[key(packageName, generation)] = densityDpi
        cachedDisplayDensityDpi = densityDpi
    }

    @JvmStatic
    fun settledDisplayDensityFor(packageName: String?, generation: Long): Int? =
        packageName?.takeIf { it.isNotBlank() }?.let { displayDensities[key(it, generation)] }

    @JvmStatic
    fun clearForHotReload() {
        targets.clear()
        displayDensities.clear()
        cachedDisplayDensityDpi = 0
    }

    @JvmStatic
    fun clearForTest() = clearForHotReload()

    private fun key(packageName: String, generation: Long): String = "$packageName|$generation"
}
