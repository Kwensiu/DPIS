package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.hooks.ViewportRouteDecision
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState

/**
 * Resolves the effective viewport target for a package and configuration source.
 *
 * The resolver deliberately keeps three sources distinct: a fresh display
 * baseline, an already-published runtime record, and an app-process consumer
 * view. Collapsing those sources causes relative scaling to compound after a
 * transformed Configuration is observed again.
 */
object TargetViewportWidthResolver {
    // Resource callbacks are hot-path calls. Non-relative results are stable for
    // a short scroll session, while relative results must always see new display
    // records and therefore bypass this cache.
    private const val RESOLVE_CACHE_TTL_NS = 1_000_000_000L
    @Volatile
    private var resolveCacheEntry: ResolveCacheEntry? = null

    @Volatile
    private var relativeBaselineCache: RelativeBaselineCache? = null

    @JvmStatic
    fun resolve(store: DpisConfigStore?, packageName: String?): Int? {
        if (store == null || packageName.isNullOrEmpty()) return null
        return resolve(store, packageName, ViewportPropertyBridge.readTargetWidthDp(packageName))
    }

    @JvmStatic
    fun resolveForTest(store: DpisConfigStore, packageName: String, runtimeOverride: Int?) =
        resolve(store, packageName, runtimeOverride)

    @JvmStatic
    fun resolve(
        store: DpisConfigStore?,
        packageName: String?,
        source: ViewportSourceSnapshot?
    ): ViewportTargetResolution {
        if (store == null || packageName.isNullOrEmpty()) return ViewportTargetResolution.none("missing-store-or-package")
        val width = source?.widthDp ?: 0
        val height = source?.heightDp ?: 0
        val smallest = source?.smallestWidthDp ?: 0
        val density = source?.densityDpi ?: 0
        val scope = source?.scope ?: "null-source"
        val origin = source?.origin ?: "null-source"
        // Origin is part of the key because resources_read cannot publish a
        // fresh baseline while resources_impl can, even with identical metrics.
        val routeGeneration = ProcessRuntimeSnapshotRegistry
            .forPackage(packageName)?.generation
            ?: return ViewportTargetResolution.none("missing-route-generation")
        val stateGeneration = VirtualDisplayState.stateVersion()
        val cached = resolveCacheEntry
        if (cached != null &&
            cached.packageName == packageName &&
            cached.widthDp == width &&
            cached.heightDp == height &&
            cached.smallestWidthDp == smallest &&
            cached.densityDpi == density &&
            cached.scope == scope &&
            cached.origin == origin &&
            cached.routeGeneration == routeGeneration &&
            cached.stateGeneration == stateGeneration &&
            System.nanoTime() - cached.createdAtNanos < RESOLVE_CACHE_TTL_NS
        ) return cached.resolution
        val targetSpec = store.getTargetViewportSpec(packageName)
        val canonical = relativeBaselineCache
        if (targetSpec.isRelativeScale() == true &&
            canonical != null &&
            canonical.packageName == packageName &&
            canonical.targetFingerprint == targetSpec.fingerprint() &&
            canonical.routeGeneration == routeGeneration &&
            (canonical.stateGeneration == stateGeneration ||
                    (canonical.sourceWidthPixels > 0 && canonical.sourceHeightPixels > 0 &&
                            source?.widthPx == canonical.sourceWidthPixels &&
                            source.heightPx == canonical.sourceHeightPixels)) &&
            System.nanoTime() - canonical.createdAtNanos < RESOLVE_CACHE_TTL_NS &&
            (source?.displayScoped() == true ||
                    source?.origin == ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL) &&
            source.widthDp == canonical.effectiveSmallestWidthDp &&
            source.smallestWidthDp == canonical.effectiveSmallestWidthDp
        ) {
            return ViewportTargetResolution.resolved(
                targetSpec,
                canonical.effectiveSmallestWidthDp,
                source,
                "already-applied-relative-scale",
            )
        }
        val snapshot = ProcessRuntimeSnapshotRegistry
            .forPackage(packageName)?.viewport
        val resolved = resolveUncached(store, packageName, source, snapshot)
        if (source != null &&
            source.displayScoped() &&
            targetSpec.isRelativeScale() == true &&
            resolved.hasTarget() &&
            (resolved.reason == ViewportTargetResolution.REASON_APP_PROCESS_RELATIVE_SCALE ||
                    resolved.reason == "relative-scale")
        ) {
            relativeBaselineCache = RelativeBaselineCache(
                packageName = packageName,
                targetFingerprint = targetSpec.fingerprint(),
                effectiveSmallestWidthDp = resolved.effectiveSmallestWidthDp,
                sourceWidthPixels = source.widthPx,
                sourceHeightPixels = source.heightPx,
                routeGeneration = routeGeneration,
                stateGeneration = stateGeneration,
                createdAtNanos = System.nanoTime(),
            )
        }
        resolveCacheEntry = ResolveCacheEntry(
            packageName,
            width,
            height,
            smallest,
            density,
            scope,
            origin,
            resolved,
            routeGeneration,
            stateGeneration,
            System.nanoTime()
        )
        return resolved
    }

    private fun resolveUncached(
        store: DpisConfigStore,
        packageName: String,
        source: ViewportSourceSnapshot?,
        frozenRoute: ViewportRouteDecision? = null,
    ): ViewportTargetResolution {
        val targetSpec = frozenRoute?.targetSpec ?: run {
            val runtimeSpec = ViewportPropertyBridge.readTargetSpec(packageName)
            if (runtimeSpec.isEnabled()) runtimeSpec else store.getTargetViewportSpec(packageName)
        }
        if (!targetSpec.isEnabled()) return ViewportTargetResolution.none("target-off")
        val requestedMode =
            frozenRoute?.requestedMode ?: store.getTargetViewportApplyMode(packageName)
        val normalizedRequestedMode = ViewportApplyMode.normalize(requestedMode)
        val mode = frozenRoute?.mode ?: EffectiveModeResolver.resolveViewportMode(
            requestedMode,
            store.isSystemServerHooksEnabled(),
        )
        if (ViewportApplyMode.OFF == mode) return ViewportTargetResolution.none("mode-off")
        val routeGeneration = ProcessRuntimeSnapshotRegistry
            .forPackage(packageName)?.generation
            ?: return ViewportTargetResolution.none("missing-route-generation")
        val compatMode =
            ViewportApplyMode.COMPAT == mode || frozenRoute?.autoFallbackAllowed == true
        if (source == null || !source.validForTargetResolution()) {
            return if (compatMode && targetSpec.isAbsoluteDp()) ViewportTargetResolution.resolved(
                targetSpec,
                targetSpec.absoluteWidthDp(),
                source,
                "absolute-dp"
            ) else ViewportTargetResolution.none("invalid-source")
        }
        /**
         * Resources.getSystem() can observe the display after the system route has
         * published it, and then the published display is authoritative.
         *
         * The dp equality check alone is not enough evidence. A window that has
         * already been projected to the target carries exactly the display's dp
         * values, so it looks identical to a display read while its pixels prove it
         * is a shorter window. Accepting it here returns a display target for a
         * window and lets the projection recompute a wrong height from those
         * window pixels, so the pixels have to agree as well.
         */
        if (targetSpec.isRelativeScale() &&
            source.displayScoped() &&
            sourceCoversVirtualDisplayPixels(packageName, targetSpec, source, routeGeneration) &&
            matchesCurrentVirtualDisplay(packageName, targetSpec, source, mode, routeGeneration)
        ) {
            return ViewportTargetResolution.resolved(
                targetSpec,
                VirtualDisplayState.findDisplayRecordForTarget(
                    packageName, targetSpec, true, routeGeneration,
                )?.effectiveSmallestWidthDp
                    ?: return ViewportTargetResolution.none("missing-display-record"),
                source,
                "current-virtual-display-target"
            )
        }
        val systemMarker = ViewportRuntimeMarkerBridge.read(
            packageName,
            targetSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        val systemMarkerRecord = systemMarker.record
        val systemMarkerAllowed = mode != ViewportApplyMode.COMPAT || targetSpec.isAbsoluteDp()
        resolveMarkerResultForAlreadyAppliedSource(
            packageName,
            targetSpec,
            source,
            routeGeneration,
        )?.let { return it }
        if (systemMarkerAllowed && systemMarker.hit &&
            systemMarkerRecord != null &&
            systemMarkerRecord.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
            systemMarkerRecord.scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            source.sourceSignature() == systemMarkerRecord.sourceSignature
        ) {
            val importedSystemRecord = VirtualDisplayState.importMarker(
                packageName,
                targetSpec,
                systemMarker,
                routeGeneration,
            )
            if (importedSystemRecord != null) {
                return ViewportTargetResolution.fromRecord(
                    importedSystemRecord,
                    "system-marker-source",
                )
            }
        }
        var record = VirtualDisplayState.findForSource(packageName, targetSpec, source, routeGeneration)
        if (record != null &&
            (systemMarkerAllowed ||
                record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER)
        ) {
            resolveMarkerResultForAlreadyAppliedSource(
                packageName,
                targetSpec,
                source,
                routeGeneration,
            )?.let { return it }
            if (targetSpec.isRelativeScale() &&
                record.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
                source.sourceSignature() == record.sourceSignature
            ) {
                return ViewportTargetResolution.fromRecord(record, "system-marker-source")
            }
            return if (targetSpec.isRelativeScale() && source.appProcessConsumerScoped()) {
                ViewportTargetResolution.fromAppProcessBorrowRecord(record)
            } else {
                ViewportTargetResolution.fromRecord(record, "local-source-record")
            }
        }
        record = VirtualDisplayState.findBySignature(
            packageName,
            targetSpec,
            VirtualDisplayState.signatureForSmallestWidth(source.smallestWidthDp),
            routeGeneration,
        )
        if (record != null &&
            (systemMarkerAllowed ||
                record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER)
        ) {
            resolveMarkerResultForAlreadyAppliedSource(
                packageName,
                targetSpec,
                source,
                routeGeneration,
            )?.let { return it }
            if (targetSpec.isRelativeScale() &&
                record.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
                source.sourceSignature() == record.sourceSignature
            ) {
                return ViewportTargetResolution.fromRecord(record, "system-marker-source")
            }
            return if (targetSpec.isRelativeScale() && source.appProcessConsumerScoped()) {
                ViewportTargetResolution.fromAppProcessBorrowRecord(record)
            } else {
                ViewportTargetResolution.fromRecord(record, "already-target-record")
            }
        }
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            targetSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis()
        )
        var imported: ViewportRuntimeRecord? = null
        if (marker.hit &&
            marker.record?.scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            (systemMarkerAllowed ||
                marker.record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER)
        ) {
            imported =
                VirtualDisplayState.importMarker(packageName, targetSpec, marker, routeGeneration)
            val markerRecord = marker.record
            if (targetSpec.isAbsoluteDp() || hasCompleteMarkerResult(markerRecord) || source.sourceSignature() == markerRecord.sourceSignature) return ViewportTargetResolution.fromRecord(
                imported,
                "system-marker"
            )
        } else if (systemMarkerAllowed && isStaleSystemMarker(marker)) {
            val stale = ViewportRuntimeMarkerBridge.readAllowingStale(
                packageName,
                targetSpec.fingerprint(),
                RuntimeClock.crossProcessMarkerMillis(),
            )
            if (stale.hit && hasCompleteMarkerResult(stale.record) &&
                stale.record?.scope == ViewportSourceSnapshot.SCOPE_DISPLAY
            ) {
                imported = VirtualDisplayState.importMarker(
                    packageName,
                    targetSpec,
                    stale,
                    routeGeneration
                )
                return ViewportTargetResolution.fromRecord(imported, "stale-system-marker")
            }
        }
        val compatAllowed = if (frozenRoute == null) {
            canDeriveCompatTarget(normalizedRequestedMode, mode, targetSpec, marker)
        } else {
            (frozenRoute.owner == RuntimeOwner.APP_PROCESS &&
                    mode == ViewportApplyMode.COMPAT) ||
                    (frozenRoute.owner == RuntimeOwner.UNRESOLVED &&
                            frozenRoute.autoFallbackAllowed)
        }
        var displayRecord =
            VirtualDisplayState.findDisplayRecordForTarget(
                packageName,
                targetSpec,
                includeSystemServer = systemMarkerAllowed,
                routeGeneration = routeGeneration,
            ) ?: imported
        if (targetSpec.isRelativeScale() &&
            displayRecord != null &&
            source.displayScoped() &&
            matchesPublishedDisplayResult(source, displayRecord)
        ) {
            return ViewportTargetResolution.fromRecord(
                displayRecord,
                "already-applied-display-record"
            )
        }
        val staleDisplayBorrow = targetSpec.isRelativeScale() &&
                source.appProcessConsumerScoped() &&
                displayRecord?.let { record ->
                    record.virtualDisplayResult?.let { display ->
                        source.widthPx > 0 && source.heightPx > 0 &&
                                kotlin.math.abs(source.widthPx - display.widthPx) <= 2 &&
                                kotlin.math.abs(source.heightPx - display.heightPx) <= 2 &&
                                !matchesPublishedDisplayResult(source, record)
                    }
                } == true
        if (targetSpec.isRelativeScale() && source.appProcessConsumerScoped() &&
            displayRecord != null && !staleDisplayBorrow
        ) {
            return ViewportTargetResolution.fromAppProcessBorrowRecord(displayRecord)
        }
        // A resources_read callback may consume a display record, but it must
        // never invent a new relative baseline without a display-scoped source.
        if (targetSpec.isRelativeScale() && source.displayScoped()) {
            val settled = SettledResourceState.settledTargetFor(packageName, routeGeneration)
            if (settledTargetMatchesSource(source, settled)) {
                return ViewportTargetResolution.resolved(
                    targetSpec,
                    settled!!.smallestWidthDp,
                    source,
                    "settled-target",
                )
            }
        }
        if (targetSpec.isRelativeScale() && source.appProcessConsumerScoped() && compatAllowed) {
            if (!source.canPublishFreshRelativeBaseline()) {
                if (source.origin != ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL &&
                    source.origin != ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER
                ) {
                    return ViewportTargetResolution.none("relative-scale-no-display-baseline")
                }
            }
            val effective = scaledTarget(source, targetSpec)
            return ViewportTargetResolution.resolved(
                targetSpec,
                effective,
                source,
                ViewportTargetResolution.REASON_APP_PROCESS_RELATIVE_SCALE
            )
        }
        if (source.windowScoped()) {
            if (displayRecord != null) return ViewportTargetResolution.fromRecord(
                displayRecord,
                "window-borrow"
            )
            if (compatAllowed && targetSpec.isAbsoluteDp()) return ViewportTargetResolution.resolved(
                targetSpec,
                targetSpec.absoluteWidthDp(),
                source,
                "absolute-window"
            )
            return ViewportTargetResolution.none("window-no-display-record")
        }
        if (!compatAllowed) return ViewportTargetResolution.none("system-route-no-compat-fallback")
        if (targetSpec.isAbsoluteDp()) return ViewportTargetResolution.resolved(
            targetSpec,
            targetSpec.absoluteWidthDp(),
            source,
            "absolute-dp"
        )
        if (!source.canPublishFreshRelativeBaseline()) return ViewportTargetResolution.none("source-not-fresh-baseline")
        val effective = scaledTarget(source, targetSpec)
        return ViewportTargetResolution.resolved(targetSpec, effective, source, "relative-scale")
    }

    private fun settledTargetMatchesSource(
        source: ViewportSourceSnapshot,
        target: ViewportOverride.Result?,
    ): Boolean = target != null &&
            target.widthDp == source.widthDp &&
            target.heightDp == source.heightDp &&
            target.smallestWidthDp == source.smallestWidthDp &&
            (target.densityDpi <= 0 || source.densityDpi <= 0 || target.densityDpi == source.densityDpi)

    private fun scaledTarget(source: ViewportSourceSnapshot, target: ViewportTargetSpec): Int =
        maxOf(
            1,
            Math.round(source.smallestWidthDp * target.scaleMilliPercent() / 100000f),
        )

    private fun matchesPublishedDisplayResult(
        source: ViewportSourceSnapshot,
        record: ViewportRuntimeRecord
    ): Boolean =
        record.viewportResult?.let {
            source.widthDp == it.widthDp &&
                    source.heightDp == it.heightDp &&
                    source.smallestWidthDp == it.smallestWidthDp
        } ?: false

    /**
     * A display read must cover the published display rectangle in pixels.
     *
     * `VirtualDisplayState` publishes the display result including its pixel size.
     * A window read that carries the same dp values but fewer pixels is a window,
     * not the display, and must not take the display-target shortcut.
     */
    @JvmStatic
    private fun sourceCoversVirtualDisplayPixels(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        source: ViewportSourceSnapshot,
        routeGeneration: Long,
    ): Boolean {
        val virtual = VirtualDisplayState.findDisplayRecordForTarget(
            packageName, targetSpec, true, routeGeneration,
        )?.virtualDisplayResult ?: return true
        if (virtual.widthPx <= 0 || virtual.heightPx <= 0) return true
        if (source.widthPx <= 0 || source.heightPx <= 0) return true
        val tolerance = 2
        return kotlin.math.abs(source.widthPx - virtual.widthPx) <= tolerance &&
            kotlin.math.abs(source.heightPx - virtual.heightPx) <= tolerance
    }

    private fun matchesCurrentVirtualDisplay(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        source: ViewportSourceSnapshot,
        mode: String,
        routeGeneration: Long,
    ): Boolean {
        return !(mode == ViewportApplyMode.COMPAT &&
                VirtualDisplayState.isSystemServerOwned(packageName, targetSpec, routeGeneration)) && VirtualDisplayState.findDisplayRecordForTarget(
            packageName, targetSpec, true, routeGeneration,
        )?.virtualDisplayResult?.let {
            source.widthDp == it.widthDp &&
                    source.heightDp == it.heightDp &&
                    source.smallestWidthDp == it.smallestWidthDp
        } ?: false
    }

    private fun canDeriveCompatTarget(
        requested: String,
        resolved: String,
        target: ViewportTargetSpec,
        marker: ViewportRuntimeMarkerBridge.ParseResult
    ): Boolean {
        if (ViewportApplyMode.COMPAT == resolved) return true
        if (ViewportApplyMode.SYSTEM == requested && ViewportApplyMode.SYSTEM == resolved && target.isAbsoluteDp()) return true
        return ViewportApplyMode.AUTO == requested && ViewportApplyMode.SYSTEM == resolved && isClearSystemRouteFailure(
            marker
        )
    }

    private fun isClearSystemRouteFailure(marker: ViewportRuntimeMarkerBridge.ParseResult?) =
        marker != null && !marker.hit && marker.reason in setOf(
            "empty",
            "target-mismatch",
            "package-mismatch",
            "malformed",
            "too-long",
            "stale"
        )

    private fun isStaleSystemMarker(marker: ViewportRuntimeMarkerBridge.ParseResult?) =
        marker?.hit == false && marker.reason == "stale"

    @JvmStatic
    fun resolve(
        targetViewportWidthDp: Int?,
        requestedMode: String?,
        systemServerHooksEnabled: Boolean,
        runtimeOverride: Int?
    ): Int? {
        if (runtimeOverride != null) {
            if (runtimeOverride > 0) return runtimeOverride
            if (ViewportApplyMode.FIELD_REWRITE != ViewportApplyMode.normalize(requestedMode)) return null
        }
        val mode =
            EffectiveModeResolver.resolveViewportMode(requestedMode, systemServerHooksEnabled)
        if (ViewportApplyMode.SYSTEM_EMULATION == ViewportApplyMode.normalize(requestedMode) && ViewportApplyMode.OFF == mode) return null
        return targetViewportWidthDp?.takeIf { it > 0 }
    }

    private fun resolve(store: DpisConfigStore, packageName: String, runtimeOverride: Int?) =
        resolve(
            store.getTargetViewportWidthDp(packageName),
            store.getTargetViewportApplyMode(packageName),
            store.isSystemServerHooksEnabled(),
            runtimeOverride
        )

    private fun resolveMarkerResultForAlreadyAppliedSource(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        source: ViewportSourceSnapshot,
        routeGeneration: Long,
    ): ViewportTargetResolution? {
        if (!targetSpec.isRelativeScale()) return null
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            targetSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        val record = marker.record
        if (!marker.hit || !hasCompleteMarkerResult(record) || record == null ||
            record.scope != ViewportSourceSnapshot.SCOPE_DISPLAY ||
            source.sourceSignature() != record.resultSignature
        ) return null
        val markerRecord = VirtualDisplayState.importMarker(
            packageName, targetSpec, marker, routeGeneration,
        )
        return ViewportTargetResolution.fromRecord(markerRecord, "system-marker-result")
    }

    private fun hasCompleteMarkerResult(record: ViewportRuntimeMarkerBridge.MarkerRecord?) =
        record != null && record.resultWidthDp > 0 && record.resultHeightDp > 0 && record.resultSmallestWidthDp > 0 && record.resultDensityDpi > 0

    @JvmStatic
    fun resetForHotReload() {
        resolveCacheEntry = null
        relativeBaselineCache = null
    }

    @JvmStatic
    fun resetResolveCacheForTest() {
        resolveCacheEntry = null
        relativeBaselineCache = null
    }

    private data class RelativeBaselineCache(
        val packageName: String,
        val targetFingerprint: String,
        val effectiveSmallestWidthDp: Int,
        val sourceWidthPixels: Int,
        val sourceHeightPixels: Int,
        val routeGeneration: Long,
        val stateGeneration: Long,
        val createdAtNanos: Long,
    )

    private data class ResolveCacheEntry(
        val packageName: String,
        val widthDp: Int,
        val heightDp: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
        val scope: String,
        val origin: String,
        val resolution: ViewportTargetResolution,
        val routeGeneration: Long,
        val stateGeneration: Long,
        val createdAtNanos: Long
    )
}
