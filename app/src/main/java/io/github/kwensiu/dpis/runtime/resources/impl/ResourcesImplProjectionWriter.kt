package io.github.kwensiu.dpis.runtime.resources.impl

import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision

/** Single entry point for reader-facing ResourcesImpl.mMetrics writes. */
object ResourcesImplProjectionWriter {
    @JvmStatic
    fun applyDeferred(resourcesImpl: Any?, densityDpi: Int, fontScale: Float): Boolean =
        ResourcesImplStoredMetrics.apply(
            resourcesImpl, densityDpi, fontScale, path = "deferred",
        )

    @JvmStatic
    fun applyWindowBorrow(
        resourcesImpl: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int,
        heightPx: Int,
    ): Boolean = ResourcesImplStoredMetrics.apply(
        resourcesImpl,
        densityDpi,
        fontScale,
        widthPx,
        heightPx,
        path = "windowBorrow",
    )

    @JvmStatic
    fun applyStableTarget(
        resourcesImpl: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int,
        heightPx: Int,
    ): Boolean = ResourcesImplStoredMetrics.apply(
        resourcesImpl,
        densityDpi,
        fontScale,
        widthPx,
        heightPx,
        path = "stableTarget",
    )
    @JvmStatic
    fun applyMain(resourcesImpl: Any?, densityDpi: Int, fontScale: Float): Boolean =
        ResourcesImplStoredMetrics.apply(
            resourcesImpl, densityDpi, fontScale, path = "main",
        )

    @JvmStatic
    fun applySettledAfterUpdate(
        resourcesImpl: Any?,
        densityDpi: Int,
        fontScale: Float,
    ): Boolean = ResourcesImplStoredMetrics.apply(
        resourcesImpl, densityDpi, fontScale, path = "settledAfterUpdate",
    )

    @JvmStatic
    fun applyCreationSeed(resources: Any?, densityDpi: Int, fontScale: Float): Boolean =
        ResourcesImplStoredMetrics.applyToResources(resources, densityDpi, fontScale)


    @JvmStatic
    fun applyMain(
        resourcesImpl: Any?,
        decision: ResourceProjectionDecision,
        fontScale: Float,
        widthPx: Int?,
        heightPx: Int?,
    ): Boolean {
        if (widthPx != null && heightPx != null && widthPx > 0 && heightPx > 0) {
            val density = decision.metricsDensityDpi() ?: return false
            return ResourcesImplStoredMetrics.apply(
                resourcesImpl,
                density,
                fontScale,
                widthPx,
                heightPx,
                path = "main",
            )
        }
        return ResourcesImplStoredMetrics.applyDecision(resourcesImpl, decision, fontScale)
    }
}
