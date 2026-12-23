package io.github.kwensiu.dpis.viewport.state

import android.content.res.Configuration
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec

/** Evidence that a ResourcesManager callback wrote a viewport projection. */
internal data class ConfigurationProjectionProvenance(
    val packageName: String?,
    val generation: Long?,
    val targetSpec: ViewportTargetSpec,
    val scope: String,
    val conversionDensityDpi: Int?,
    val outputWidthDp: Int,
    val outputHeightDp: Int,
    val outputSmallestWidthDp: Int,
    val outputConfigurationDensityDpi: Int,
) {
    fun matches(
        packageName: String?,
        generation: Long?,
        targetSpec: ViewportTargetSpec?,
        scope: String,
        config: Configuration,
    ): Boolean = this.packageName == packageName && this.generation == generation &&
            this.targetSpec == targetSpec && this.scope == scope &&
            outputWidthDp == config.screenWidthDp &&
            outputHeightDp == config.screenHeightDp &&
            outputSmallestWidthDp == config.smallestScreenWidthDp &&
            outputConfigurationDensityDpi == config.densityDpi
}
