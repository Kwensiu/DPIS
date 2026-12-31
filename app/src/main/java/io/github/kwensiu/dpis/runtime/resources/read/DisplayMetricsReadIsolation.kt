package io.github.kwensiu.dpis.runtime.resources.read

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.model.MetricsDensityPolicy
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionScope
import io.github.kwensiu.dpis.viewport.policy.ConfigurationTransientPolicy
import io.github.kwensiu.dpis.viewport.state.IdentityWeakMap
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind

/** Per getter binding. A caller may rewrite public fields after the getter has returned. */
internal class DisplayMetricsReadIsolation(
    private val systemResources: Resources = system,
    private val copyMetrics: (DisplayMetrics) -> DisplayMetrics = { source ->
        DisplayMetrics().apply { setTo(source) }
    },
) {
    private companion object {
        // Capture before registration. Legacy can rebind after getSystem is already hooked.
        val system: Resources by lazy { Resources.getSystem() }
    }

    private class Repair(
        val generation: Long,
        val foreignDpi: Int,
        val foreignDensity: Float,
        val targetDpi: Int,
        val width: Int,
        val height: Int,
    ) {
        @Volatile
        var repeated = false

        fun matchesTarget(metrics: DisplayMetrics, currentGeneration: Long): Boolean =
            generation == currentGeneration && targetDpi == metrics.densityDpi &&
                    width == metrics.widthPixels && height == metrics.heightPixels

        // For a DPI correction the integer is the signal. Only a density-only repair
        // needs the incoming float to repeat before we stop returning the live object.
        fun matchesWrite(beforeDpi: Int, beforeDensity: Float): Boolean =
            beforeDpi == foreignDpi && (foreignDpi != targetDpi || beforeDensity == foreignDensity)
    }

    // DisplayMetrics equality and hashCode depend on the very fields being rewritten.
    private val repairs = IdentityWeakMap<Repair>()

    @Volatile
    private var observedRepair = false

    fun forget(metrics: DisplayMetrics) {
        if (observedRepair && repairs[metrics] != null) repairs.remove(metrics)
    }

    fun isLiveDisplay(
        resources: Resources,
        metrics: DisplayMetrics,
        config: Configuration,
        packageName: String,
    ): Boolean = resources !== systemResources &&
            ViewportConfigurationScope.isValidDisplayConfiguration(config) &&
            config.fontScale.isFinite() && !ConfigurationTransientPolicy.isTransient(config) &&
            !WindowBoundsState.isWindowScopedForConfiguration(packageName, config) &&
            ResourcesImplStoredMetrics.peek(resources) === metrics

    fun afterRead(
        resources: Resources,
        metrics: DisplayMetrics,
        config: Configuration,
        beforeDpi: Int,
        beforeDensity: Float,
        packageName: String,
        generation: Long,
        decision: ResourceProjectionDecision?,
        settledDisplayRead: Boolean = false,
    ): DisplayMetrics {
        val dpi = metrics.densityDpi
        val repaired = beforeDpi > 0 && (beforeDpi != dpi ||
                (beforeDensity.isFinite() && beforeDensity > 0f && beforeDensity != metrics.density))
        if (!repaired && !observedRepair) return metrics
        val previous = repairs[metrics]
        if (!repaired && previous == null) return metrics
        if (beforeDpi <= 0 || !ResourcesMetricsReadReuse.isValidViewportSource(metrics) ||
            metrics.density != DensityOverride.densityFromDpi(dpi) ||
            (!settledDisplayRead && ViewportConfigurationScope.resolveKind(config) != WindowScopeKind.DISPLAY) ||
            !isLiveDisplay(resources, metrics, config, packageName) ||
            !ownsDisplay(packageName, generation, decision, config, dpi, settledDisplayRead)
        ) {
            if (previous != null) repairs.remove(metrics)
            return metrics
        }
        if (previous == null || !previous.matchesTarget(metrics, generation) ||
            (!previous.repeated && repaired && !previous.matchesWrite(beforeDpi, beforeDensity))
        ) {
            // A single repair can be ordinary framework initialization or a configuration change.
            if (repaired) {
                repairs[metrics] = Repair(
                    generation, beforeDpi, beforeDensity, dpi, metrics.widthPixels, metrics.heightPixels,
                )
                observedRepair = true
            } else if (previous != null) {
                repairs.remove(metrics)
            }
            return metrics
        }
        if (!previous.repeated) {
            if (!repaired) return metrics
            previous.repeated = true
            RuntimeHotPathEvents.event(
                packageName, "viewport", "resources_read_display_metrics_override",
                "isolated_repeated_write", "from=$beforeDpi, density=$beforeDensity, target=$dpi, generation=$generation",
            )
        }
        // Never reuse an escaped mutable copy. Each read starts from the current font and pixels.
        return copyMetrics(metrics)
    }

    private fun ownsDisplay(
        packageName: String,
        generation: Long,
        decision: ResourceProjectionDecision?,
        config: Configuration,
        dpi: Int,
        settledDisplayRead: Boolean,
    ): Boolean {
        val route = ProcessRuntimeSnapshotRegistry.forPackage(packageName) ?: return false
        if (route.generation != generation || route.viewport.owner == RuntimeOwner.NONE) return false
        if (decision != null) {
            return decision.generation == generation && decision.scope == ResourceProjectionScope.DISPLAY &&
                    decision.metricsDensityPolicy == MetricsDensityPolicy.TARGET &&
                    decision.metricsDensityDpi() == dpi && decision.configurationDensityDpi() == config.densityDpi
        }
        if (config.densityDpi != dpi) return false
        // Modern has already resolved DISPLAY and applied this generation's settled target.
        // Legacy's generic fallback may also handle windows or fonts, so require target evidence.
        if (settledDisplayRead) return true
        val target = SettledResourceState.settledTargetFor(packageName, generation)?.densityDpi
            ?: VirtualDisplayState.getForTarget(packageName, route.viewport.targetSpec, null, generation)?.densityDpi
        return target == dpi
    }
}
