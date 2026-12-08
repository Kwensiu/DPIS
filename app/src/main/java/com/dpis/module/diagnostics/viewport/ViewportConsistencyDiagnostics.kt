package com.dpis.module.diagnostics.viewport

import android.graphics.Rect
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.window.WindowFrameOverride
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.state.VirtualDisplayState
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
        val capturePath = RuntimeTransport.activeEventPath()
        return capturePath.isNotBlank() && recordSnapshot(
            packageName,
            resolvedBounds,
            invalidatedState,
            capturePath,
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
