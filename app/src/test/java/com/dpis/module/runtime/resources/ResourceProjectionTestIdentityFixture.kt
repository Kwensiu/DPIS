package com.dpis.module.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.viewport.runtime.ResourceProjectionRegistry
import com.dpis.module.viewport.runtime.ResourceProjectionScope
import java.util.IdentityHashMap

internal class ResourceProjectionTestIdentityFixture {
    private val byMetrics = IdentityHashMap<DisplayMetrics, MutableMap<String, TestResourcesImpl>>()

    fun bind(
        packageName: String?,
        configuration: Configuration?,
        metrics: DisplayMetrics?,
        scope: ResourceProjectionScope = ResourceProjectionScope.UNKNOWN,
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
            scope,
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
