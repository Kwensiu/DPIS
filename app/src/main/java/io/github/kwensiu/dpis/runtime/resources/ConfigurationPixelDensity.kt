package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.state.ConfigurationProjectionProvenance
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState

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
        val scope = if (ViewportConfigurationScope.isWindowScoped(config)) {
            ViewportSourceSnapshot.SCOPE_WINDOW
        } else {
            ViewportSourceSnapshot.SCOPE_DISPLAY
        }
        // Only the original callback object can carry the Manager's full lane classification.
        // A later read must independently confirm the scope before reusing the record.
        if (write != null && write.config === config && scope == write.projection.scope &&
            write.projection.matches(packageName, generation, target, scope, config)
        ) {
            if (created || !write.creating) {
                ResourceProjectionRegistry.rememberManagerProjection(implementation, write.projection)
            }
            return write.projection.conversionDensityDpi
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
        if (write?.creating == true && write.projection.matches(
                packageName, generation, target, scope, config,
            )
        ) return null
        return sourceDensity
    }
}
