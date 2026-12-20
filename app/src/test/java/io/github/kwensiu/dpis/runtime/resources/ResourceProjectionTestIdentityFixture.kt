package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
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
        // Identity baselines are generation bound: without an installed process route there is
        // no generation to bind to, and the caller must observe the fail-closed path.
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            ?: return null
        val identity = identitiesForPackage.getOrPut(packageName) {
            TestResourcesImpl(copyMetrics(metrics))
        }
        ResourceProjectionRegistry.bind(
            identity,
            packageName,
            generation,
            configuration,
            metrics,
        )
        return identity
    }

    fun replaceStoredMetrics(resourceScope: Any?, metrics: DisplayMetrics) {
        requireNotNull(resourceScope as? TestResourcesImpl).mMetrics = metrics
    }

    fun clear() {
        byMetrics.clear()
        ResourceProjectionRegistry.clearForHotReload()
        SettledResourceState.clearForTest()
    }

    private fun copyMetrics(source: DisplayMetrics) = DisplayMetrics().apply {
        widthPixels = source.widthPixels
        heightPixels = source.heightPixels
        densityDpi = source.densityDpi
        density = source.density
        writeScaledDensity(source.readScaledDensity())
        xdpi = source.xdpi
        ydpi = source.ydpi
    }

    private class TestResourcesImpl(@JvmField var mMetrics: DisplayMetrics)
}
