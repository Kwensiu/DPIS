package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import io.github.kwensiu.dpis.viewport.state.ConfigurationProjectionProvenance
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState

/** Conversion density belongs to the dp writer, not necessarily to the stored Metrics. */
internal object ConfigurationPixelDensity {
    private class ManagerWrite(
        val config: Configuration,
        val projection: ConfigurationProjectionProvenance,
        val creating: Boolean,
    )

    private val activeWrite = ThreadLocal<ManagerWrite>()

    // The framework can call ResourcesImpl.updateConfiguration before creation returns an identity.
    fun duringManagerCall(
        config: Configuration,
        projection: ConfigurationProjectionProvenance?,
        creating: Boolean,
        proceed: () -> Any?,
    ): Any? {
        val previous = activeWrite.get()
        if (projection == null && (previous == null || previous.config === config)) return proceed()
        if (projection == null) activeWrite.remove()
        else activeWrite.set(ManagerWrite(config, projection, creating))
        return try {
            proceed()
        } finally {
            if (previous == null) activeWrite.remove() else activeWrite.set(previous)
        }
    }

    fun resolve(
        implementation: Any,
        packageName: String?,
        config: Configuration,
        created: Boolean,
        missingPixels: Boolean,
    ): Int? {
        val sourceDensity = config.densityDpi.takeIf { it > 0 }
        val write = activeWrite.get()
        if (!missingPixels && write == null) return sourceDensity
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName) ?: return sourceDensity
        val generation = snapshot.generation
        val target = snapshot.viewport.targetSpec
        val scope = callbackScope(packageName, generation, target, config)
        // ResourcesManager may copy its input Configuration before calling ResourcesImpl. The
        // manager's route/scope evidence is still valid for that synchronous callback when the
        // copied primitive output exactly matches the projection recorded by the manager.
        val managerWrite = write?.takeIf { !it.creating || created || it.config === config }
        val managerProjection = managerWrite?.projection?.takeIf { projection ->
            projection.matches(packageName, generation, target, scope, config)
        }
        if (managerWrite != null && managerProjection != null) {
            if (created || !managerWrite.creating) {
                ResourceProjectionRegistry.rememberManagerProjection(implementation, managerProjection)
            }
            return managerProjection.conversionDensityDpi
        }
        if (!missingPixels) return sourceDensity
        ResourceProjectionState.projectedConfiguration(
            implementation, packageName, generation, target, scope, config,
        )?.pixelDensityDpi?.let { return it }
        ResourceProjectionRegistry.managerProjectionFor(implementation)?.let {
            if (it.matches(packageName, generation, target, scope, config)) {
                return it.conversionDensityDpi
            }
        }
        // A copied override may belong to another resource. Leave an ambiguous hole for the
        // creation seed, which sees the actual returned implementation and the original input.
        val deferCreationSeed = write?.let { activeWrite ->
            activeWrite.creating && activeWrite.projection.matches(
                packageName, generation, target, scope, config,
            )
        } == true
        if (deferCreationSeed) return null
        return sourceDensity
    }

    /** Derive callback scope from callback-owned evidence, never from the manager projection. */
    private fun callbackScope(
        packageName: String?,
        generation: Long,
        target: ViewportTargetSpec,
        config: Configuration,
    ): String {
        val configurationWindowScoped =
            ViewportConfigurationScope.isWindowScoped(config) ||
                (WindowBoundsState.isWindowScopedForConfiguration(packageName, config) &&
                    !WindowBoundsState.matchesDisplayConfiguration(packageName, config))
        val relativeResult = if (!packageName.isNullOrBlank() && target.isRelativeScale()) {
            VirtualDisplayState.findDisplayRecordForTarget(
                packageName, target, includeSystemServer = true, routeGeneration = generation,
            )?.viewportResult
        } else {
            null
        }
        val likelyRelativeWindowScoped = relativeResult != null &&
            !WindowBoundsState.matchesDisplayConfiguration(packageName, config) &&
            (WindowBoundsState.isRecentWindow(packageName, relativeResult) ||
                ViewportConfigurationScope.isDifferentDisplayAspect(
                    config.screenWidthDp,
                    config.screenHeightDp,
                    relativeResult.widthDp,
                    relativeResult.heightDp,
                ))
        val settledDisplay = SettledResourceState.settledTargetFor(packageName, generation)
        val matchesSettledDisplay = settledDisplay != null &&
            settledDisplay.widthDp == config.screenWidthDp &&
            settledDisplay.heightDp == config.screenHeightDp &&
            settledDisplay.smallestWidthDp == config.smallestScreenWidthDp
        val displayConfigurationScoped = matchesSettledDisplay ||
            WindowBoundsState.matchesDisplayConfiguration(packageName, config)
        return when {
            configurationWindowScoped || likelyRelativeWindowScoped ->
                ViewportSourceSnapshot.SCOPE_WINDOW
            displayConfigurationScoped -> ViewportSourceSnapshot.SCOPE_DISPLAY
            else -> ViewportSourceSnapshot.SCOPE_UNKNOWN
        }
    }
}
