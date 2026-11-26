package com.dpis.module.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.resources.state.ResourceProjectionRegistry
import java.util.IdentityHashMap

internal class ResourceProjectionTestIdentityFixture {
    private val byMetrics = IdentityHashMap<DisplayMetrics, MutableMap<String, TestResourcesImpl>>()

    fun bind(
        packageName: String?,
        configuration: Configuration?,
        metrics: DisplayMetrics?,
    ): Any? {
        if (configuration == null || metrics == null || packageName.isNullOrBlank()) return null
        val identitiesForPackage = byMetrics.getOrPut(metrics) { mutableMapOf() }
        val identity = identitiesForPackage.getOrPut(packageName) {
            TestResourcesImpl(copyMetrics(metrics))
        }
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        ResourceProjectionRegistry.bind(
            identity,
            packageName,
            generation,
            configuration,
            metrics,
        )
        return identity
    }

    fun clear() {
        byMetrics.clear()
        ResourceProjectionRegistry.clearForHotReload()
    }

    private fun copyMetrics(source: DisplayMetrics) = DisplayMetrics().apply {
        widthPixels = source.widthPixels
        heightPixels = source.heightPixels
        densityDpi = source.densityDpi
        density = source.density
        scaledDensity = source.scaledDensity
        xdpi = source.xdpi
        ydpi = source.ydpi
    }

    private class TestResourcesImpl(@JvmField val mMetrics: DisplayMetrics)
}
