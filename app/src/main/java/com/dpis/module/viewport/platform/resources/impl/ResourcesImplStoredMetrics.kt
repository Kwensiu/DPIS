package com.dpis.module.viewport.platform.resources.impl

import android.util.DisplayMetrics
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.viewport.DensityOverride
import com.dpis.module.viewport.model.ResourceProjectionDecision
import com.dpis.module.viewport.platform.resources.FieldLookupCache
import com.dpis.module.viewport.runtime.ResourceProjectionApplier

/** Writes the resolved projection into the DisplayMetrics applications read. */
internal object ResourcesImplStoredMetrics {
    private const val RESOURCES_IMPL_CLASS_NAME = "android.content.res.ResourcesImpl"
    private val metricsFields = FieldLookupCache("mMetrics")
    private val implementationFields = FieldLookupCache("mResourcesImpl")

    private fun metricsField(resourcesImplClass: Class<*>): java.lang.reflect.Field? =
        metricsFields.get(resourcesImplClass)

    /**
     * Returns the live stored Metrics for read-only comparison, without allocating.
     *
     * WHY THIS EXISTS. [snapshot] builds a fresh DisplayMetrics on every call, and QQ drives
     * this read path thousands of times per second during scroll. Allocating that many objects
     * turned the hot path into steady GC pressure even after the write itself was skipped.
     *
     * WHY IT IS SAFE. Callers may only read fields from the result. The returned instance is
     * the live mMetrics, so a concurrent writer can change it between two field reads; the
     * comparison callers perform here tolerates that (worst case it takes the slow repair
     * path once). Anything that needs a stable copy across writes must still use [snapshot].
     *
     * WHEN TO OVERTURN. If a caller starts mutating the returned instance, or needs a value
     * frozen across a framework callback, switch it back to [snapshot].
     */
    @JvmStatic
    fun peek(resources: Any?): DisplayMetrics? {
        if (resources == null) return null
        val resourcesImpl = resourcesImplOf(resources) ?: return null
        val field = metricsField(resourcesImpl.javaClass) ?: return null
        return try {
            field.get(resourcesImpl) as? DisplayMetrics
        } catch (_: Throwable) {
            null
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
        path: String = "deferred",
    ): Boolean {
        if (resourcesImpl == null || densityDpi <= 0) return false
        val field = metricsField(resourcesImpl.javaClass) ?: return false
        val stored = runCatching { field.get(resourcesImpl) as? DisplayMetrics }.getOrNull()
            ?: return false
        val density = DensityOverride.densityFromDpi(densityDpi)
        val scaledDensity =
            DensityOverride.scaledDensityFrom(densityDpi, if (fontScale > 0f) fontScale else 1f)
        val pixelsMatch = (widthPx == null || heightPx == null || widthPx <= 0 || heightPx <= 0 ||
                (stored.widthPixels == widthPx && stored.heightPixels == heightPx))
        if (stored.densityDpi == densityDpi &&
            stored.density == density &&
            stored.scaledDensity == scaledDensity &&
            pixelsMatch
        ) {
            return false
        }
        val densityBefore = stored.densityDpi
        stored.densityDpi = densityDpi
        stored.density = density
        stored.scaledDensity = scaledDensity
        if (widthPx != null && heightPx != null && widthPx > 0 && heightPx > 0) {
            stored.widthPixels = widthPx
            stored.heightPixels = heightPx
        }
        RuntimeHotPathEvents.countRoute(
            "resources_impl.stored_metrics_write",
            "from=" + densityBefore + "_to=" + densityDpi + "_path=" + path,
        )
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
        val densityBefore = stored.densityDpi
        val applied = ResourceProjectionApplier.applyMetrics(decision, stored, fontScale)
        if (applied) {
            RuntimeHotPathEvents.countRoute(
                "resources_impl.stored_metrics_write",
                "from=" + densityBefore + "_to=" + stored.densityDpi + "_path=decision",
            )
        }
        return applied
    }

    /** Returns the ResourcesImpl identity for a Resources wrapper at the platform boundary. */
    @JvmStatic
    fun implementationOf(resources: Any?): Any? = resources?.let(::resourcesImplOf)

    /** Returns the identity of the DisplayMetrics object stored in ResourcesImpl.mMetrics. */
    @JvmStatic
    fun storedMetricsIdentity(resources: Any?): Int? {
        if (resources == null) return null
        val resourcesImpl = resourcesImplOf(resources) ?: return null
        val field = metricsField(resourcesImpl.javaClass) ?: return null
        return runCatching { field.get(resourcesImpl)?.let(System::identityHashCode) }.getOrNull()
    }

    /** Returns the identity of the ResourcesImpl associated with a Resources wrapper. */
    @JvmStatic
    fun implementationIdentity(resources: Any?): Int? =
        resources?.let(::resourcesImplOf)?.let(System::identityHashCode)

    /** Seeds stored metrics before application code reads a newly created resource. */
    @JvmStatic
    fun applyToResources(
        resources: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int? = null,
        heightPx: Int? = null,
    ): Boolean {
        return !(resources == null || densityDpi <= 0) && apply(
            resourcesImplOf(resources),
            densityDpi,
            fontScale,
            widthPx,
            heightPx
        )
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
