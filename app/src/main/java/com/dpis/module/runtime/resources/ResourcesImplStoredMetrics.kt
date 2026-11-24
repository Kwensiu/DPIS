package com.dpis.module.runtime.resources

import android.util.DisplayMetrics
import com.dpis.module.viewport.DensityOverride
import com.dpis.module.viewport.runtime.ResourceProjectionDecision
import java.util.concurrent.ConcurrentHashMap

/** Writes the resolved projection into the DisplayMetrics applications read. */
internal object ResourcesImplStoredMetrics {
    private const val FIELD_NAME = "mMetrics"
    private const val RESOURCES_IMPL_CLASS_NAME = "android.content.res.ResourcesImpl"
    private val fieldByClass = ConcurrentHashMap<Class<*>, java.lang.reflect.Field>()

    private fun findDeclaredFieldAcrossSuperclasses(
        type: Class<*>,
        name: String,
    ): java.lang.reflect.Field? {
        var current: Class<*>? = type
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching { field.apply { isAccessible = true } }.getOrNull()
            }
            current = current.superclass
        }
        return null
    }

    private fun metricsField(resourcesImplClass: Class<*>): java.lang.reflect.Field? {
        fieldByClass[resourcesImplClass]?.let { return it }
        return findDeclaredFieldAcrossSuperclasses(resourcesImplClass, FIELD_NAME)?.also {
            fieldByClass[resourcesImplClass] = it
        }
    }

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
        return decision.applyMetrics(stored, fontScale)
    }

    /** Seeds stored metrics before application code reads a newly created resource. */
    @JvmStatic
    fun applyToResources(
        resources: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int? = null,
        heightPx: Int? = null,
    ): Boolean {
        if (resources == null || densityDpi <= 0) return false
        return apply(resourcesImplOf(resources), densityDpi, fontScale, widthPx, heightPx)
    }

    /** Resolves mResourcesImpl before reflection because only it declares mMetrics. */
    private fun resourcesImplOf(resources: Any): Any? {
        if (RESOURCES_IMPL_CLASS_NAME == resources.javaClass.name ||
            metricsField(resources.javaClass) != null
        ) {
            return resources
        }
        val field = findDeclaredFieldAcrossSuperclasses(resources.javaClass, "mResourcesImpl")
            ?: return null
        return runCatching { field.get(resources) }.getOrNull()
    }

    @JvmStatic
    fun resetForTest() {
        fieldByClass.clear()
    }
}
