package io.github.kwensiu.dpis.diagnostics.viewport

import android.graphics.Rect
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.window.WindowFrameOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import java.util.concurrent.ConcurrentHashMap

/** Low-frequency snapshots that correlate physical window bounds with virtual display state. */
object ViewportConsistencyDiagnostics {
    private const val ROUTE = "viewport_consistency"
    private val lastSnapshots = ConcurrentHashMap<String, String>()


    @JvmStatic
    fun observeWindowBounds(
        packageName: String?,
        bounds: Rect?,
        invalidatedState: VirtualDisplayOverride.Result?,
    ): Boolean {
        val resolvedBounds = bounds ?: return false
        if (resolvedBounds.isEmpty || !RuntimeTransport.isCaptureActive) return false
        val correlationId = RuntimeTransport.activeCorrelationId()
        if (correlationId.isBlank() || correlationId == "unknown") return false
        return recordSnapshot(
            packageName,
            resolvedBounds,
            invalidatedState,
            correlationId,
        )
    }

    private fun recordSnapshot(
        packageName: String?,
        bounds: Rect,
        invalidatedState: VirtualDisplayOverride.Result?,
        capturePath: String,
    ): Boolean {
        val runtimeSnapshot = packageName?.let { ProcessRuntimeSnapshotRegistry.forPackage(it) }
        val state = if (packageName != null && runtimeSnapshot != null) {
            VirtualDisplayState.findDisplayRecordForTarget(
                packageName,
                runtimeSnapshot.viewport.targetSpec,
                includeSystemServer = true,
                routeGeneration = runtimeSnapshot.generation,
            )?.virtualDisplayResult
        } else {
            null
        }
        val detail = buildString {
            append("source=WindowMetrics.getBounds")
            append(", bounds=").append(bounds.right - bounds.left)
                .append('x').append(bounds.bottom - bounds.top)
            append(", left=").append(bounds.left).append(", top=").append(bounds.top)
            if (state == null) {
                append(", virtualDisplayState=none")
            } else {
                append(", virtualDisplayState=")
                    .append(state.widthPx).append('x').append(state.heightPx)
                append(", virtualDensityDpi=").append(state.densityDpi)
                append(", virtualSmallestWidthDp=").append(state.smallestWidthDp)
            }
            if (invalidatedState != null) {
                append(", invalidatedVirtualDisplayState=")
                    .append(invalidatedState.widthPx).append('x').append(invalidatedState.heightPx)
            }
            append(", windowFrameOverrideEnabled=")
                .append(runCatching { WindowFrameOverride.isEnabled() }.getOrDefault(false))
        }
        val key = packageName.orEmpty()
        val detailSnapshot = "$capturePath|$detail"
        if (lastSnapshots.put(key, detailSnapshot) == detailSnapshot) return false
        RuntimeHotPathEvents.probe(packageName, "viewport", ROUTE, detail)
        return true
    }

    @JvmStatic
    fun resetForTest() {
        lastSnapshots.clear()
    }
}
