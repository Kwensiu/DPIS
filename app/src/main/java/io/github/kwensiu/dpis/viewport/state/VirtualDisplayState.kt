package io.github.kwensiu.dpis.viewport.state

import android.graphics.Rect
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride

object VirtualDisplayState {
    private const val MAX_RECORDS = 24
    private const val MARKER_PIXEL_TOLERANCE = 2
    private val records = object : LinkedHashMap<String, ViewportRuntimeRecord>(
        MAX_RECORDS,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, ViewportRuntimeRecord>?,
        ): Boolean = size > MAX_RECORDS
    }

    @Volatile
    private var stateVersion: Long = 0L

    @JvmStatic
    fun resetForHotReload() {
        synchronized(records) { records.clear() }
        stateVersion++
        ResourcesMetricsReadReuse.bump()
    }

    @JvmStatic
    fun findBySignature(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        signature: String,
        routeGeneration: Long,
    ): ViewportRuntimeRecord? = synchronized(records) {
        records[recordKey(packageName, routeGeneration, targetSpec.fingerprint(), signature)]
    }

    @JvmStatic
    fun setUnlessDerivedFromTargetConfig(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        result: VirtualDisplayOverride.Result?,
        sourceSmallestWidthDp: Int,
        targetWidthDp: Int?,
        routeGeneration: Long,
    ): Boolean {
        if (result == null) return false
        val currentResult =
            findDisplayRecordForTarget(packageName, targetSpec, true, routeGeneration)
                ?.virtualDisplayResult
        if (currentResult != null && targetWidthDp != null && targetWidthDp > 0 &&
            sourceSmallestWidthDp == targetWidthDp && currentResult.smallestWidthDp == targetWidthDp &&
            result.densityDpi != currentResult.densityDpi
        ) return false
        stateVersion++
        return true
    }

    @JvmStatic
    fun publish(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        source: ViewportSourceSnapshot,
        viewportResult: ViewportOverride.Result,
        virtualDisplayResult: VirtualDisplayOverride.Result?,
        provenance: String?,
        routeGeneration: Long,
    ): ViewportRuntimeRecord? {
        if (!targetSpec.isEnabled || !source.validForTargetResolution()) return null
        val previous = findDisplayRecordForTarget(packageName, targetSpec, true, routeGeneration)
        val resultSignature = ViewportRuntimeMarkerBridge.configurationSignature(
            viewportResult.widthDp,
            viewportResult.heightDp,
            viewportResult.smallestWidthDp,
            viewportResult.densityDpi,
            source.scope,
        )
        val record = ViewportRuntimeRecord(
            packageName,
            targetSpec,
            source.sourceSignature(),
            viewportResult.smallestWidthDp,
            viewportResult,
            virtualDisplayResult,
            resultSignature,
            provenance,
            RuntimeClock.elapsedRealtimeMillis(),
            source.scope,
            routeGeneration,
        )
        putRecord(
            recordKey(
                packageName,
                routeGeneration,
                record.targetFingerprint,
                record.sourceSignature,
            ),
            record,
        )
        putRecord(
            recordKey(
                packageName,
                routeGeneration,
                record.targetFingerprint,
                record.resultSignature,
            ),
            record,
        )
        putRecord(
            recordKey(
                packageName,
                routeGeneration,
                record.targetFingerprint,
                signatureForSmallestWidth(viewportResult.smallestWidthDp),
            ),
            record,
        )
        stateVersion++
        if (previous != null && publishedResultChanged(
                previous,
                viewportResult,
                virtualDisplayResult,
                provenance,
            )
        ) {
            ResourcesMetricsReadReuse.bump()
        }
        return record
    }

    @JvmStatic
    fun importMarker(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        parseResult: ViewportRuntimeMarkerBridge.ParseResult?,
        routeGeneration: Long,
    ): ViewportRuntimeRecord? {
        val parsed = parseResult ?: return null
        if (!parsed.hit) return null
        val marker = parsed.record ?: return null
        val sourceSignature = marker.sourceSignature ?: return null
        if (marker.scope != ViewportSourceSnapshot.SCOPE_DISPLAY) return null
        val complete = marker.resultWidthDp > 0 && marker.resultHeightDp > 0 &&
                marker.resultSmallestWidthDp > 0 && marker.resultDensityDpi > 0
        val viewportResult = if (complete) {
            ViewportOverride.Result(
                marker.resultWidthDp,
                marker.resultHeightDp,
                marker.resultSmallestWidthDp,
                marker.resultDensityDpi,
            )
        } else {
            ViewportOverride.Result(
                marker.effectiveSmallestWidthDp,
                marker.effectiveSmallestWidthDp,
                marker.effectiveSmallestWidthDp,
                0,
            )
        }
        val density = marker.resultDensityDpi / 160f
        val markerWidthPx = kotlin.math.round(marker.resultWidthDp * density).toInt()
        val markerHeightPx = kotlin.math.round(marker.resultHeightDp * density).toInt()
        val existing = findBySignature(packageName, targetSpec, sourceSignature, routeGeneration)
        val previousDisplay =
            findDisplayRecordForTarget(packageName, targetSpec, true, routeGeneration)
        val virtualDisplayResult = if (complete && markerWidthPx > 0 && markerHeightPx > 0) {
            val existingDisplay = existing?.virtualDisplayResult
            VirtualDisplayOverride.Result(
                marker.resultWidthDp,
                marker.resultHeightDp,
                marker.resultSmallestWidthDp,
                marker.resultDensityDpi,
                existingDisplay?.widthPx?.takeIf { kotlin.math.abs(it - markerWidthPx) <= MARKER_PIXEL_TOLERANCE }
                    ?: markerWidthPx,
                existingDisplay?.heightPx?.takeIf { kotlin.math.abs(it - markerHeightPx) <= MARKER_PIXEL_TOLERANCE }
                    ?: markerHeightPx,
            )
        } else null
        val record = ViewportRuntimeRecord(
            packageName,
            targetSpec,
            sourceSignature,
            marker.effectiveSmallestWidthDp,
            viewportResult,
            virtualDisplayResult,
            marker.resultSignature,
            marker.provenance,
            marker.elapsedRealtimeMillis,
            ViewportSourceSnapshot.SCOPE_DISPLAY,
            routeGeneration,
        )
        putRecord(
            recordKey(
                packageName,
                routeGeneration,
                record.targetFingerprint,
                record.sourceSignature,
            ),
            record,
        )
        putRecord(
            recordKey(
                packageName,
                routeGeneration,
                record.targetFingerprint,
                record.resultSignature,
            ),
            record,
        )
        putRecord(
            recordKey(
                packageName,
                routeGeneration,
                record.targetFingerprint,
                signatureForSmallestWidth(record.effectiveSmallestWidthDp),
            ),
            record,
        )
        stateVersion++
        if (previousDisplay != null &&
            publishedResultChanged(
                previousDisplay,
                viewportResult,
                virtualDisplayResult,
                marker.provenance,
            )
        ) {
            ResourcesMetricsReadReuse.bump()
        }
        return record
    }

    @JvmStatic
    fun findForSource(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        source: ViewportSourceSnapshot,
        routeGeneration: Long,
    ): ViewportRuntimeRecord? =
        findBySignature(packageName, targetSpec, source.sourceSignature(), routeGeneration)

    @JvmStatic
    fun findDisplayRecordForTarget(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        includeSystemServer: Boolean,
        routeGeneration: Long,
    ): ViewportRuntimeRecord? = synchronized(records) {
        records.values.lastOrNull { record ->
            record.matchesPackageAndTarget(packageName, targetSpec) && record.displayScoped() &&
                    record.routeGeneration == routeGeneration &&
                    (includeSystemServer || record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER)
        }
    }

    @JvmStatic
    fun getStableTargetResult(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        sourceSmallestWidthDp: Int,
        targetWidthDp: Int?,
        routeGeneration: Long,
    ): VirtualDisplayOverride.Result? {
        if (targetWidthDp == null || targetWidthDp <= 0 || sourceSmallestWidthDp != targetWidthDp) return null
        return findDisplayRecordForTarget(packageName, targetSpec, true, routeGeneration)
            ?.takeIf { it.effectiveSmallestWidthDp == targetWidthDp }
            ?.virtualDisplayResult
    }

    @JvmStatic
    fun getForTarget(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        targetWidthDp: Int?,
        routeGeneration: Long,
    ): VirtualDisplayOverride.Result? =
        findDisplayRecordForTarget(packageName, targetSpec, true, routeGeneration)
            ?.virtualDisplayResult
            ?.takeIf { targetWidthDp == null || it.smallestWidthDp == targetWidthDp }

    @JvmStatic
    fun stateVersion(): Long = stateVersion

    @JvmStatic
    fun isSystemServerOwned(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        routeGeneration: Long,
    ): Boolean = findDisplayRecordForTarget(packageName, targetSpec, true, routeGeneration)
        ?.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER

    @JvmStatic
    fun invalidateIfFullscreenBoundsConflict(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        routeGeneration: Long,
        bounds: Rect?,
    ): VirtualDisplayOverride.Result? {
        if (bounds == null) return null
        return invalidateIfFullscreenBoundsConflict(
            packageName,
            targetSpec,
            routeGeneration,
            bounds.left,
            bounds.top,
            bounds.right,
            bounds.bottom,
        )
    }

    @JvmStatic
    fun invalidateIfFullscreenBoundsConflict(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        routeGeneration: Long,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): VirtualDisplayOverride.Result? {
        val key = findDisplayRecordForTarget(packageName, targetSpec, true, routeGeneration)?.let {
            recordKey(packageName, routeGeneration, it.targetFingerprint, it.sourceSignature)
        } ?: return null
        val result = synchronized(records) { records[key]?.virtualDisplayResult }
            ?: return null
        if (right <= left || bottom <= top || left != 0 || top != 0) return null
        if (result.widthPx == right - left && result.heightPx == bottom - top) return null
        synchronized(records) {
            records.entries.removeIf {
                it.value.packageName == packageName && it.value.routeGeneration == routeGeneration && it.value.matchesPackageAndTarget(
                    packageName,
                    targetSpec,
                )
            }
        }
        stateVersion++
        ResourcesMetricsReadReuse.bump()
        return result
    }

    @JvmStatic
    fun signatureForSmallestWidth(smallestWidthDp: Int): String = "sw:" + maxOf(0, smallestWidthDp)

    @JvmStatic
    fun recordCountForTest(): Int = synchronized(records) { records.size }

    private fun recordKey(
        packageName: String,
        routeGeneration: Long,
        targetFingerprint: String?,
        signature: String?,
    ): String = "$packageName|$routeGeneration|$targetFingerprint|$signature"

    private fun putRecord(key: String, record: ViewportRuntimeRecord) {
        synchronized(records) { records[key] = record }
    }

    /**
     * A republished result with the same six published fields changes no display outcome, so the
     * metrics reuse entry recorded against it stays valid. Any change makes the cached read
     * answer stale, so it must be dropped before the next Resources callback.
     */
    private fun publishedResultChanged(
        previous: ViewportRuntimeRecord,
        viewportResult: ViewportOverride.Result,
        virtualDisplayResult: VirtualDisplayOverride.Result?,
        provenance: String?,
    ): Boolean {
        if (previous.provenance != (provenance
                ?: ViewportRuntimeRecord.PROVENANCE_APP_PROCESS)
        ) return true
        val previousViewport = previous.viewportResult
        if (previousViewport == null ||
            previousViewport.widthDp != viewportResult.widthDp ||
            previousViewport.heightDp != viewportResult.heightDp ||
            previousViewport.smallestWidthDp != viewportResult.smallestWidthDp ||
            previousViewport.densityDpi != viewportResult.densityDpi
        ) return true
        val previousDisplay = previous.virtualDisplayResult
        if (previousDisplay == null || virtualDisplayResult == null) {
            return (previousDisplay == null) != (virtualDisplayResult == null)
        }
        return previousDisplay.widthDp != virtualDisplayResult.widthDp ||
                previousDisplay.heightDp != virtualDisplayResult.heightDp ||
                previousDisplay.smallestWidthDp != virtualDisplayResult.smallestWidthDp ||
                previousDisplay.densityDpi != virtualDisplayResult.densityDpi ||
                previousDisplay.widthPx != virtualDisplayResult.widthPx ||
                previousDisplay.heightPx != virtualDisplayResult.heightPx
    }

}
