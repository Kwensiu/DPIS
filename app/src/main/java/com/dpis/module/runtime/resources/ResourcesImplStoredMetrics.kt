package com.dpis.module.runtime.resources

import android.util.DisplayMetrics
import com.dpis.module.resources.model.ResourceProjectionDecision
import com.dpis.module.resources.projection.ResourceProjectionApplier
import com.dpis.module.viewport.DensityOverride

/** Writes the resolved projection into the DisplayMetrics applications read. */
internal object ResourcesImplStoredMetrics {
    private const val RESOURCES_IMPL_CLASS_NAME = "android.content.res.ResourcesImpl"
    private val metricsFields = FieldLookupCache("mMetrics")
    private val implementationFields = FieldLookupCache("mResourcesImpl")

    private fun metricsField(resourcesImplClass: Class<*>): java.lang.reflect.Field? =
        metricsFields.get(resourcesImplClass)

    /** Copies the authoritative stored Metrics, not updateConfiguration's scratch argument. */
    @JvmStatic
    fun snapshot(resources: Any?): DisplayMetrics? {
        if (resources == null) return null
        val resourcesImpl = resourcesImplOf(resources) ?: return null
        val field = metricsField(resourcesImpl.javaClass) ?: return null
        val stored = runCatching { field.get(resourcesImpl) as? DisplayMetrics }.getOrNull()
            ?: return null
        return DisplayMetrics().apply {
            widthPixels = stored.widthPixels
            heightPixels = stored.heightPixels
            densityDpi = stored.densityDpi
            density = stored.density
            scaledDensity = stored.scaledDensity
            xdpi = stored.xdpi
            ydpi = stored.ydpi
        }
    }

    /** updateConfiguration passes scratch Metrics; readers use the stored mMetrics field. */
    @JvmStatic
    fun apply(
        resourcesImpl: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int? = null,
        heightPx: Int? = null,
    ): Boolean {
        if (resourcesImpl == null || densityDpi <= 0) return false
        val field = metricsField(resourcesImpl.javaClass) ?: return false
        val stored = runCatching { field.get(resourcesImpl) as? DisplayMetrics }.getOrNull()
            ?: return false
        val density = DensityOverride.densityFromDpi(densityDpi)
        val scaledDensity =
            DensityOverride.scaledDensityFrom(densityDpi, if (fontScale > 0f) fontScale else 1f)
        stored.densityDpi = densityDpi
        stored.density = density
        stored.scaledDensity = scaledDensity
        if (widthPx != null && heightPx != null && widthPx > 0 && heightPx > 0) {
            stored.widthPixels = widthPx
            stored.heightPixels = heightPx
        }
        return true
    }

    @JvmStatic
    fun applyDecision(
        resourcesImpl: Any?,
        decision: ResourceProjectionDecision,
        fontScale: Float,
    ): Boolean {
        if (resourcesImpl == null || !decision.writable) return false
        val field = metricsField(resourcesImpl.javaClass) ?: return false
        val stored = runCatching { field.get(resourcesImpl) as? DisplayMetrics }.getOrNull()
            ?: return false
        return ResourceProjectionApplier.applyMetrics(decision, stored, fontScale)
    }

    /** Returns the ResourcesImpl identity for a Resources wrapper at the platform boundary. */
    @JvmStatic
    fun implementationOf(resources: Any?): Any? = resources?.let(::resourcesImplOf)

    /** Seeds stored metrics before application code reads a newly created resource. */
    @JvmStatic
    fun applyToResources(
        resources: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int? = null,
        heightPx: Int? = null,
    ): Boolean {
        return !(resources == null || densityDpi <= 0) && apply(resourcesImplOf(resources), densityDpi, fontScale, widthPx, heightPx)
    }

    /** Cache fields only: a Resources wrapper can switch its implementation after an update. */
    private fun resourcesImplOf(resources: Any): Any? {
        if (RESOURCES_IMPL_CLASS_NAME == resources.javaClass.name ||
            metricsField(resources.javaClass) != null
        ) {
            return resources
        }
        val field = implementationFields.get(resources.javaClass)
            ?: return null
        return runCatching { field.get(resources) }.getOrNull()
    }

    @JvmStatic
    fun resetForTest() {
        metricsFields.clear()
        implementationFields.clear()
    }
}
