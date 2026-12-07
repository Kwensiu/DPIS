package com.dpis.module.viewport.platform.resources

import android.util.DisplayMetrics

/** Generic composition point for the single Resources.getDisplayMetrics hook. */
internal object DisplayMetricsProviderRegistry {
    @Volatile
    private var provider: ((String?, DisplayMetrics) -> DisplayMetrics?)? = null

    @Synchronized
    fun install(provider: (String?, DisplayMetrics) -> DisplayMetrics?) {
        this.provider = provider
    }

    @Synchronized
    fun clear() {
        provider = null
    }

    fun select(
        packageName: String?,
        metrics: DisplayMetrics,
        fallback: (DisplayMetrics) -> DisplayMetrics,
    ): DisplayMetrics = provider?.invoke(packageName, metrics) ?: fallback(metrics)
}
