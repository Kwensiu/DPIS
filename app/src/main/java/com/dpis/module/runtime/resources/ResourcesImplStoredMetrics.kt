package com.dpis.module.runtime.resources

import android.util.DisplayMetrics
import com.dpis.module.viewport.DensityOverride
import java.util.concurrent.ConcurrentHashMap

/**
 * Writes the resolved projection into the `DisplayMetrics` the application actually reads.
 *
 * `ResourcesImpl.updateConfiguration(Configuration, DisplayMetrics, CompatibilityInfo)`
 * is handed a scratch instance, not the one `Resources.getDisplayMetrics()` returns: on
 * device three consecutive calls arrived with three different instance identities while
 * the stored field stayed constant
 * (`viewport.metrics_identity/arg=4223743,9dbe70b,b7f99ec -> stored=3a21c0`). Writing the
 * projection into that argument therefore reached no reader, which is why the projected
 * `Configuration` took effect while the density did not, and why the read route had to be
 * installed just to reach the same value.
 *
 * Writing the stored field instead keeps the projection on the configuration route, which
 * runs once per configuration change. The read route can then stay closed: leaving DPIS
 * code on `Resources.getDisplayMetrics()` pushed QQ's asynchronous inflate passes back onto
 * the main thread (147 of 192 passes, against 0 of 208 with the route closed).
 */
internal object ResourcesImplStoredMetrics {
    private const val FIELD_NAME = "mMetrics"
    private const val RESOURCES_IMPL_CLASS_NAME = "android.content.res.ResourcesImpl"

    /** Resolved per class, because the field is looked up by reflection. */
    private val fieldByClass = ConcurrentHashMap<Class<*>, java.lang.reflect.Field?>()

    private fun metricsField(resourcesImplClass: Class<*>): java.lang.reflect.Field? =
        fieldByClass.getOrPut(resourcesImplClass) {
            runCatching {
                resourcesImplClass.getDeclaredField(FIELD_NAME).apply { isAccessible = true }
            }.getOrNull()
        }

    /**
     * Applies [densityDpi] and the font scale to the stored metrics of [resourcesImpl].
     *
     * Returns true when the stored instance was updated, false when the field could not be
     * resolved or did not hold a `DisplayMetrics`. A false result means the caller has not
     * reached the reader and must not claim the projection was applied.
     */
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

    /**
     * Applies the projection to a freshly created `Resources` instance.
     *
     * QQ treats `Configuration.densityDpi` and the density it captured from
     * `Resources.getDisplayMetrics()` at startup as the same value and calls
     * `killProcess` when they diverge
     * (`GlobalDisplayMetricsManager.checkChangeOfSysDensity`, decompiled: it compares
     * against `sOriginDisplayMetrics`, a snapshot of `context.getResources()
     * .getDisplayMetrics()` taken on first use). Reaching the snapshot means writing before
     * QQ touches it, which is why this runs when `Resources` is created rather than when
     * `updateConfiguration` arrives.
     *
     * Accepts either the `Resources` wrapper or the `ResourcesImpl` itself.
     */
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

    /**
     * The `ResourcesImpl` behind a `Resources`, or the argument when it is one already.
     *
     * `Resources` does not declare `mMetrics`; only `ResourcesImpl` does. Resolving the
     * implementation first keeps the field lookup off the wrapper class, which would
     * otherwise cache a permanent miss for `Resources` itself.
     */
    private fun resourcesImplOf(resources: Any): Any? {
        if (RESOURCES_IMPL_CLASS_NAME == resources.javaClass.name) return resources
        return runCatching {
            resources.javaClass.getDeclaredField("mResourcesImpl").apply {
                isAccessible = true
            }.get(resources)
        }.getOrNull()
    }

    @JvmStatic
    fun resetForTest() {
        fieldByClass.clear()
    }
}
