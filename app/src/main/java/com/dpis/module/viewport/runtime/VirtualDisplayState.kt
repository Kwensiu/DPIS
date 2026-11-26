package com.dpis.module.viewport

import android.graphics.Rect
import com.dpis.module.resources.state.ResourcesMetricsReadReuse
import com.dpis.module.runtime.probe.RuntimeClock

object VirtualDisplayState {
    private const val MAX_RECORDS = 24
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
    private var current: VirtualDisplayOverride.Result? = null

    @Volatile
    private var generation: Long = 0L

    @Volatile
    private var currentProvenance: String? = null

    @JvmStatic
    fun resetForHotReload() {
        generation++
        current = null
        currentProvenance = null
        synchronized(records) {
            records.clear()
        }
        ResourcesMetricsReadReuse.bump()
    }

    @JvmStatic
    fun set(result: VirtualDisplayOverride.Result?) {
        replaceCurrent(result, ViewportRuntimeRecord.PROVENANCE_APP_PROCESS)
        if (result == null) {
            synchronized(records) {
                records.clear()
            }
            return
        }
        val targetSpec = ViewportTargetSpec.absoluteDp(result.smallestWidthDp)
        val viewportResult = ViewportOverride.Result(
            result.widthDp,
            result.heightDp,
            result.smallestWidthDp,
            result.densityDpi,
        )
        val record = ViewportRuntimeRecord(
            "*",
            targetSpec,
            legacySignature(result),
            result.smallestWidthDp,
            viewportResult,
            result,
            legacySignature(result),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            RuntimeClock.elapsedRealtimeMillis(),
            ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
        putRecord(recordKey("*", targetSpec.fingerprint(), legacySignature(result)), record)
        putRecord(
            recordKey(
                "*",
                targetSpec.fingerprint(),
                signatureForSmallestWidth(result.smallestWidthDp)
            ),
            record,
        )
    }

    @JvmStatic
    fun findBySignature(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        signature: String?,
        routeGeneration: Long = 0L,
    ): ViewportRuntimeRecord? {
        if (targetSpec == null || signature == null) {
            return null
        }
        synchronized(records) {
            val exact = if (packageName != null) {
                records[recordKey(packageName, targetSpec.fingerprint(), signature)]
            } else {
                null
            }
            return (exact ?: records[recordKey("*", targetSpec.fingerprint(), signature)])
                ?.takeIf { it.routeGeneration == routeGeneration }
        }
    }

    @JvmStatic
    fun setUnlessDerivedFromTargetConfig(
        result: VirtualDisplayOverride.Result?,
        sourceSmallestWidthDp: Int,
        targetWidthDp: Int?,
    ): Boolean {
        if (result == null) {
            return false
        }
        val currentResult = current
        if (currentResult != null &&
            targetWidthDp != null &&
            targetWidthDp > 0 &&
            sourceSmallestWidthDp == targetWidthDp &&
            currentResult.smallestWidthDp == targetWidthDp &&
            result.densityDpi != currentResult.densityDpi
        ) {
            return false
        }
        replaceCurrent(result, ViewportRuntimeRecord.PROVENANCE_APP_PROCESS)
        return true
    }

    @JvmStatic
    @JvmOverloads
    fun publish(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        source: ViewportSourceSnapshot?,
        viewportResult: ViewportOverride.Result?,
        virtualDisplayResult: VirtualDisplayOverride.Result?,
        provenance: String?,
        routeGeneration: Long = 0L,
    ): ViewportRuntimeRecord? {
        if (packageName.isNullOrBlank() ||
            targetSpec == null ||
            !targetSpec.isEnabled ||
            source == null ||
            !source.validForTargetResolution() ||
            viewportResult == null
        ) {
            return null
        }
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
        if (virtualDisplayResult != null) {
            replaceCurrent(virtualDisplayResult, provenance)
        }
        putRecord(
            recordKey(record.packageName, record.targetFingerprint, record.sourceSignature),
            record
        )
        putRecord(
            recordKey(record.packageName, record.targetFingerprint, record.resultSignature),
            record
        )
        putRecord(
            recordKey(
                record.packageName,
                record.targetFingerprint,
                signatureForSmallestWidth(viewportResult.smallestWidthDp),
            ),
            record,
        )
        return record
    }

    @JvmStatic
    fun importMarker(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        parseResult: ViewportRuntimeMarkerBridge.ParseResult?,
    ): ViewportRuntimeRecord? {
        if (packageName == null || targetSpec == null || parseResult == null || !parseResult.hit) {
            return null
        }
        val marker = parseResult.record ?: return null
        if (marker.scope != ViewportSourceSnapshot.SCOPE_DISPLAY) {
            return null
        }
        val hasCompleteResult = marker.resultWidthDp > 0 &&
                marker.resultHeightDp > 0 &&
                marker.resultSmallestWidthDp > 0 &&
                marker.resultDensityDpi > 0
        val viewportResult = if (hasCompleteResult) {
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
        val virtualDisplayResult = completeMarkerVirtualDisplayResult(
            marker, hasCompleteResult,
        )
        val record = ViewportRuntimeRecord(
            packageName,
            targetSpec,
            marker.sourceSignature,
            marker.effectiveSmallestWidthDp,
            viewportResult,
            virtualDisplayResult,
            marker.resultSignature,
            marker.provenance,
            marker.elapsedRealtimeMillis,
            ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
        if (virtualDisplayResult != null) {
            replaceCurrent(virtualDisplayResult, marker.provenance)
        }
        putRecord(recordKey(packageName, record.targetFingerprint, record.sourceSignature), record)
        putRecord(recordKey(packageName, record.targetFingerprint, record.resultSignature), record)
        putRecord(
            recordKey(
                packageName,
                record.targetFingerprint,
                signatureForSmallestWidth(record.effectiveSmallestWidthDp),
            ),
            record,
        )
        return record
    }

    @JvmStatic
    fun findForSource(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        source: ViewportSourceSnapshot?,
        routeGeneration: Long = 0L,
    ): ViewportRuntimeRecord? {
        if (source == null) {
            return null
        }
        return findBySignature(packageName, targetSpec, source.sourceSignature(), routeGeneration)
    }

    @JvmStatic
    fun findDisplayRecordForTarget(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        includeSystemServer: Boolean = true,
        routeGeneration: Long = 0L,
    ): ViewportRuntimeRecord? {
        if (packageName == null || targetSpec == null) {
            return null
        }
        synchronized(records) {
            return records.values.firstOrNull { record ->
                record.matchesPackageAndTarget(packageName, targetSpec) &&
                    record.displayScoped() &&
                    record.routeGeneration == routeGeneration &&
                    (includeSystemServer ||
                        record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER)
            }
        }
    }

    @JvmStatic
    fun getStableTargetResult(
        packageName: String?,
        sourceSmallestWidthDp: Int,
        targetWidthDp: Int?,
    ): VirtualDisplayOverride.Result? {
        if (packageName.isNullOrBlank() || targetWidthDp == null || targetWidthDp <= 0 ||
            sourceSmallestWidthDp != targetWidthDp
        ) return null
        synchronized(records) {
            return records.values.lastOrNull { record ->
                record.packageName == packageName &&
                    record.displayScoped() &&
                    record.effectiveSmallestWidthDp == targetWidthDp
            }?.virtualDisplayResult
        }
    }

    @JvmStatic
    fun getStableTargetResult(
        sourceSmallestWidthDp: Int,
        targetWidthDp: Int?,
    ): VirtualDisplayOverride.Result? {
        val currentResult = current
        if (currentResult == null ||
            targetWidthDp == null ||
            targetWidthDp <= 0 ||
            sourceSmallestWidthDp != targetWidthDp ||
            currentResult.smallestWidthDp != targetWidthDp
        ) {
            return null
        }
        return currentResult
    }

    @JvmStatic
    fun getForTarget(targetWidthDp: Int?): VirtualDisplayOverride.Result? {
        val currentResult = current
        if (currentResult == null ||
            targetWidthDp == null ||
            targetWidthDp <= 0 ||
            currentResult.smallestWidthDp != targetWidthDp
        ) {
            return null
        }
        return currentResult
    }

    @JvmStatic
    fun generation(): Long = generation

    @JvmStatic
    fun get(): VirtualDisplayOverride.Result? = current

    /** Returns only a display-scoped result owned by the requested package. */
    @JvmStatic
    fun getForPackage(packageName: String?): VirtualDisplayOverride.Result? {
        if (packageName.isNullOrBlank()) return null
        synchronized(records) {
            return records.values.lastOrNull { record ->
                record.packageName == packageName && record.displayScoped()
            }?.virtualDisplayResult
        }
    }
    @JvmStatic
    fun currentIsSystemServerOwned(): Boolean =
        currentProvenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER

    /** Invalidates a freeform display result once fullscreen bounds contradict it. */
    @JvmStatic
    fun invalidateIfFullscreenBoundsConflict(bounds: Rect?): VirtualDisplayOverride.Result? {
        if (bounds == null) {
            return null
        }
        return invalidateIfFullscreenBoundsConflict(
            bounds.left, bounds.top, bounds.right, bounds.bottom
        )
    }

    @JvmStatic
    fun invalidateIfFullscreenBoundsConflict(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): VirtualDisplayOverride.Result? {
        val result = current
        if (result == null || right <= left || bottom <= top || left != 0 || top != 0) {
            return null
        }
        val boundsWidth = right - left
        val boundsHeight = bottom - top
        if (result.widthPx == boundsWidth && result.heightPx == boundsHeight) {
            return null
        }
        synchronized(this) {
            val currentResult = current
            if (currentResult == null ||
                currentResult.widthPx == boundsWidth && currentResult.heightPx == boundsHeight
            ) {
                return null
            }
            generation++
            current = null
            currentProvenance = null
            synchronized(records) {
                records.clear()
            }
            ResourcesMetricsReadReuse.bump()
            return currentResult
        }
    }

    @JvmStatic
    fun signatureForSmallestWidth(smallestWidthDp: Int): String {
        return "sw:" + maxOf(0, smallestWidthDp)
    }

    @JvmStatic
    fun recordCountForTest(): Int {
        synchronized(records) {
            return records.size
        }
    }

    private fun completeMarkerVirtualDisplayResult(
        marker: ViewportRuntimeMarkerBridge.MarkerRecord,
        hasCompleteResult: Boolean,
    ): VirtualDisplayOverride.Result? {
        if (!hasCompleteResult) {
            return null
        }
        val density = marker.resultDensityDpi / 160f
        val markerWidthPx = kotlin.math.round(marker.resultWidthDp * density).toInt()
        val markerHeightPx = kotlin.math.round(marker.resultHeightDp * density).toInt()
        if (markerWidthPx <= 0 || markerHeightPx <= 0) {
            return null
        }
        val currentResult = current
        // Reuse exact pixels only when they agree with the complete marker;
        // app-resource metrics can otherwise leak a system-bar-inset height.
        val matchingCurrentResult = currentResult?.takeIf {
            kotlin.math.abs(it.widthPx - markerWidthPx) <= MARKER_PIXEL_TOLERANCE &&
                kotlin.math.abs(it.heightPx - markerHeightPx) <= MARKER_PIXEL_TOLERANCE
        }
        return VirtualDisplayOverride.Result(
            marker.resultWidthDp,
            marker.resultHeightDp,
            marker.resultSmallestWidthDp,
            marker.resultDensityDpi,
            matchingCurrentResult?.widthPx ?: markerWidthPx,
            matchingCurrentResult?.heightPx ?: markerHeightPx,
        )
    }

    private fun legacySignature(result: VirtualDisplayOverride.Result?): String {
        return signatureForSmallestWidth(result?.smallestWidthDp ?: 0)
    }

    private const val MARKER_PIXEL_TOLERANCE = 2

    private fun replaceCurrent(
        result: VirtualDisplayOverride.Result?,
        provenance: String?,
    ) {
        // A resolved metrics reuse entry is only worth invalidating when the published result
        // actually changed. Re-incrementing on an identical replacement discarded a reuse entry
        // that was still correct, which forced the next read through the full viewport resolve
        // for no state change. `sameResult` is the same predicate that already guards this
        // object's own generation, so reuse stays bounded by the TTL and by `matchesSource`.
        if (!sameResult(current, result) || currentProvenance != provenance) {
            generation++
            ResourcesMetricsReadReuse.bump()
        }
        current = result
        currentProvenance = provenance
    }

    private fun sameResult(
        left: VirtualDisplayOverride.Result?,
        right: VirtualDisplayOverride.Result?,
    ): Boolean = when {
        left === right -> true
        left == null || right == null -> false
        else -> left.widthDp == right.widthDp &&
                left.heightDp == right.heightDp &&
                left.smallestWidthDp == right.smallestWidthDp &&
                left.densityDpi == right.densityDpi &&
                left.widthPx == right.widthPx &&
                left.heightPx == right.heightPx
    }

    private fun recordKey(
        packageName: String?,
        targetFingerprint: String?,
        signature: String?,
    ): String = "$packageName|$targetFingerprint|$signature"

    private fun putRecord(key: String, record: ViewportRuntimeRecord) {
        synchronized(records) {
            records[key] = record
        }
    }
}
