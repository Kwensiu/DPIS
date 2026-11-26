package com.dpis.module.resources.projection

import com.dpis.module.resources.model.ResourceProjectionDecision
import com.dpis.module.runtime.resources.ResourcesImplStoredMetrics

/** Single entry point for reader-facing ResourcesImpl.mMetrics writes. */
object ResourcesImplProjectionWriter {
    @JvmStatic
    fun applyDeferred(resourcesImpl: Any?, densityDpi: Int, fontScale: Float): Boolean =
        ResourcesImplStoredMetrics.apply(resourcesImpl, densityDpi, fontScale)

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
    )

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
            )
        }
        return ResourcesImplStoredMetrics.applyDecision(resourcesImpl, decision, fontScale)
    }
}
