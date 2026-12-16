package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.webapk.WebApkCarrierResolver
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import kotlin.math.round

/** Identifies relative viewport configurations owned by system_server. */
object RelativeViewportOwnership {
    /** Marker-derived ownership snapshot shared across one Resources callback. */
    data class OwnershipContext(
        val record: ViewportRuntimeMarkerBridge.MarkerRecord?,
    ) {
        val systemServerOwned: Boolean
            get() = record?.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER
    }

    @JvmStatic
    fun resolveContext(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): OwnershipContext = OwnershipContext(relativeResult(store, packageName, policy))

    /**
     * Same question as [configurationAlreadyCarriesTarget], answered from a context the
     * caller already resolved.
     *
     * WHAT IT IS FOR. A caller that has already read the ownership context should not
     * resolve it again per callback; this overload lets it ask the comparison directly.
     *
     * WHY THE EXTRA GUARD EXISTS. A window-scoped configuration whose dimensions differ
     * from the recorded window is mid-resize, and its values describe the window rather
     * than the published display result. Treating it as "already carries the target"
     * would keep the stale window values and skip the derive step that should follow
     * the resize.
     *
     * WHEN TO OVERTURN. Together with the other overload, once one projection at
     * resource creation covers every callback and no mid-episode configuration can
     * still show the target.
     */
    @JvmStatic
    fun configurationAlreadyCarriesTarget(
        context: OwnershipContext,
        packageName: String?,
        config: Configuration?,
    ): Boolean {
        if (!context.systemServerOwned || belongsToActiveWindow(packageName, config)) return false
        if (alreadyCarriesRelativeResult(context, config) &&
            WindowBoundsState.isWindowScopedForConfiguration(packageName, config) &&
            !WindowBoundsState.matchesWindowConfiguration(packageName, config)
        ) return false
        return configurationCarriesPublishedResultDimensions(context, config) ||
            alreadyCarriesRelativeResult(context, config)
    }

    @JvmStatic
    fun metricsCarryRelativeResult(
        context: OwnershipContext,
        densityDpi: Int,
        widthPixels: Int,
        heightPixels: Int,
    ): Boolean {
        val record = context.record ?: return false
        return !(densityDpi <= 0 || widthPixels <= 0 || heightPixels <= 0 ||
                record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
                record.resultDensityDpi != densityDpi) && pixelsMatchPublishedResult(
            pixelsFor(record.resultWidthDp, record.resultDensityDpi), widthPixels,
        ) && pixelsMatchPublishedResult(
            pixelsFor(record.resultHeightDp, record.resultDensityDpi), heightPixels,
        )
    }

    @JvmStatic
    fun hasPendingSystemServerDisplayResult(
        context: OwnershipContext,
        config: Configuration?,
    ): Boolean {
        if (config == null || ViewportConfigurationScope.isWindowScoped(config)) return false
        val record = context.record ?: return false
        return record.scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            !matchesPublishedResultDimensions(record, config)
    }

    /** Convenience overload; see [systemServerRouteEnabled]. */
    @JvmStatic
    fun systemServerRouteEnabled(store: DpisConfigStore?, packageName: String?): Boolean =
        systemServerRouteEnabled(store, packageName, store?.isSystemServerHooksEnabled() == true)

    /** Convenience overload; see [systemServerRouteEnabled]. */
    @JvmStatic
    fun systemServerRouteEnabled(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy?,
    ): Boolean = systemServerRouteEnabled(
        store,
        packageName,
        policy?.systemServerHooksEnabled ?: (store?.isSystemServerHooksEnabled() == true),
    )

    /**
     * Whether this configuration already shows the resolved target dimensions.
     *
     * WHAT IT IS FOR. The caller uses the answer to choose between deriving a target
     * and only topping up the metrics. A configuration that already carries the
     * target dp values does not need another derivation: re-deriving would recompute
     * the same numbers from the same baseline and could overwrite a value a later
     * callback depends on. The measured effect on 2026-11-18 was 356 callbacks taking
     * the top-up path instead of the derive path in one QQ capture.
     *
     * WHY IT IS A PREDICATE AND NOT "WHO OWNS THIS". It used to be read as "another
     * writer already did this, so stand down". That framing died when the projection
     * moved to the resource-creation path: a configuration carrying the target is now
     * the expected state, produced by this process, not evidence of a foreign writer.
     * The predicate still earns its cost because the top-up path is cheaper and
     * steadier than re-deriving, not because it protects an owner.
     *
     * WHY PIXELS CANNOT DECIDE. The same physical rectangle fits both the source
     * width and the scaled width, so a pixel comparison cannot tell a projected
     * configuration from an unprojected one. Only the dp values and the recorded
     * result identify it.
     *
     * WHEN TO OVERTURN THIS. Delete the top-up path when a single projection at
     * resource creation is proven sufficient for every callback, which would make a
     * mid-episode configuration that carries the target impossible to observe. That
     * would show up as this predicate never firing while the layout still matches the
     * target across resize, split-screen and drag-resize on device. Until then the two
     * paths have to stay distinct.
     */
    @JvmStatic
    fun configurationAlreadyCarriesTarget(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy?,
        config: Configuration?,
    ): Boolean {
        if (!systemServerRouteEnabled(store, packageName, policy)) return false
        if (belongsToActiveWindow(packageName, config)) return false
        if (displayResultWasCopiedOntoAnotherWindow(store, packageName, config)) return false
        /**
         * Records which branch made this callback stand down.
         *
         * The whole predicate asks "does this configuration already carry somebody
         * else's result", which was the right question while the app process was
         * correcting an input it did not own. The projection now arrives when the
         * resources are created, so a configuration that carries the target is the
         * expected state rather than evidence of another writer. Measuring which branch
         * fires, and how often, decides whether the predicate still earns its cost.
         */
        val deferredBy = when {
            configurationCarriesPublishedResultDimensions(store, packageName, config) ->
                "published_dimensions"
            alreadyCarriesRelativeResult(store, packageName, config) -> "carries_relative_result"
            else -> null
        }
        if (deferredBy != null) {
            RuntimeHotPathEvents.countRoute("viewport.defer", deferredBy)
            return true
        }
        return false
    }

    /**
     * The published width can arrive while density is still physical.
     * Write that published density and keep the display result for later
     * metrics reads. Do not derive another scale from this configuration.
     */
    fun retainPublishedDisplay(
        store: DpisConfigStore?,
        packageName: String?,
        config: Configuration?,
    ): Boolean {
        val resolvedStore = store ?: return false
        val resolvedPackageName = packageName ?: return false
        val resolvedConfig = config ?: return false
        val record = relativeResult(resolvedStore, resolvedPackageName) ?: return false
        if (!matchesPublishedResultDimensions(record, resolvedConfig)) return false

        var changed = false
        if (resolvedConfig.densityDpi != record.resultDensityDpi) {
            resolvedConfig.densityDpi = record.resultDensityDpi
            changed = true
        }
        val snapshot =
            ProcessRuntimeSnapshotRegistry.forPackage(resolvedPackageName) ?: return changed
        val spec = snapshot.viewport.targetSpec
        val generation = snapshot.generation
        if (VirtualDisplayState.findDisplayRecordForTarget(
                resolvedPackageName, spec, true, generation,
            ) != null
        ) return changed
        val display = publishedDisplay(record) ?: return changed
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            record.resultWidthDp,
            record.resultHeightDp,
            record.resultSmallestWidthDp,
            record.resultDensityDpi,
            display.widthPx,
            display.heightPx,
        )
        val viewport = ViewportOverride.Result(
            record.resultWidthDp,
            record.resultHeightDp,
            record.resultSmallestWidthDp,
            record.resultDensityDpi,
        )
        return VirtualDisplayState.publish(
            resolvedPackageName,
            spec,
            source,
            viewport,
            display,
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            generation,
        ) != null || changed
    }

    /**
     * A configuration can already show the published width while its density
     * is still the physical value. Metrics must use the published density
     * then, so a local derivation does not write the physical density back.
     */
    fun publishedMetricsDensityDpi(
        store: DpisConfigStore?,
        packageName: String?,
        config: Configuration?,
        localDensityDpi: Int,
    ): Int {
        val record = relativeResult(store, packageName) ?: return localDensityDpi
        if (record.resultDensityDpi <= 0 || localDensityDpi == record.resultDensityDpi) {
            return localDensityDpi
        }
        val followsPublishedWidth = config != null &&
                (config.screenWidthDp == record.resultWidthDp ||
                        config.smallestScreenWidthDp == record.resultSmallestWidthDp)
        return if (followsPublishedWidth) record.resultDensityDpi else localDensityDpi
    }

    fun publishedMetricsDensityDpi(
        context: OwnershipContext,
        config: Configuration?,
        localDensityDpi: Int,
    ): Int {
        val record = context.record ?: return localDensityDpi
        if (record.resultDensityDpi <= 0 || localDensityDpi == record.resultDensityDpi) {
            return localDensityDpi
        }
        val followsPublishedWidth = config != null &&
            (config.screenWidthDp == record.resultWidthDp ||
                config.smallestScreenWidthDp == record.resultSmallestWidthDp)
        return if (followsPublishedWidth) record.resultDensityDpi else localDensityDpi
    }

    /**
     * Display metrics stay untouched only when their density is already the
     * relative result. Physical metrics are still rewritten once.
     */
    fun systemServerWindowMetricsTargetDpi(
        store: DpisConfigStore?,
        packageName: String?,
        densityDpi: Int,
        widthPixels: Int,
        heightPixels: Int,
        policy: HookRuntimePolicy? = null,
    ): Int? {
        if (densityDpi <= 0 || widthPixels <= 0 || heightPixels <= 0) return null
        val record = relativeResult(store, packageName, policy) ?: return null
        if (record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
            record.resultDensityDpi <= 0
        ) {
            return null
        }
        val windowBounds = WindowBoundsState.currentWindowBounds(packageName) ?: return null
        if (windowBounds.width != widthPixels || windowBounds.height != heightPixels) {
            return null
        }
        if (metricsCarryRelativeResult(
                store,
                packageName,
                densityDpi,
                widthPixels,
                heightPixels,
                policy,
            )
        ) {
            return null
        }
        return record.resultDensityDpi
    }

    fun hasPendingSystemServerDisplayResult(
        store: DpisConfigStore?,
        packageName: String?,
        config: Configuration?,
    ): Boolean {
        if (config == null || ViewportConfigurationScope.isWindowScoped(config)) return false
        val record = relativeResult(store, packageName) ?: return false
        return record.scope == ViewportSourceSnapshot.SCOPE_DISPLAY && !matchesPublishedResultDimensions(record, config)
    }

    fun metricsCarryRelativeResult(
        store: DpisConfigStore?,
        packageName: String?,
        densityDpi: Int,
        widthPixels: Int,
        heightPixels: Int,
        policy: HookRuntimePolicy? = null,
    ): Boolean {
        if (densityDpi <= 0 || widthPixels <= 0 || heightPixels <= 0) return false
        val record = relativeResult(store, packageName, policy) ?: return false
        return !(record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
                record.resultDensityDpi != densityDpi) && pixelsMatchPublishedResult(
            pixelsFor(record.resultWidthDp, record.resultDensityDpi),
            widthPixels,
        ) && pixelsMatchPublishedResult(
            pixelsFor(record.resultHeightDp, record.resultDensityDpi),
            heightPixels,
        )
    }

    private fun pixelsMatchPublishedResult(expected: Int, actual: Int): Boolean =
        expected > 0 && actual > 0 && kotlin.math.abs(expected - actual) <= 2

    /**
     * Whether the system-server route is the owner for this package right now.
     *
     * WHAT IT IS FOR. Every predicate in this file starts here: if the system route is
     * not the owner, there is no published result to compare a configuration against,
     * and the callers must derive their own target.
     *
     * WHY IT IS SEPARATE FROM THE COMPARISON. Ownership changes once per process
     * generation; whether a particular configuration already shows the result changes
     * per callback. Keeping them apart is what lets the second question stay cheap.
     *
     * WHEN TO OVERTURN. When ownership stops varying per package and generation, this
     * lookup collapses into the caller's own state and the function disappears.
     */
    @JvmStatic
    fun systemServerRouteEnabled(
        store: DpisConfigStore?,
        packageName: String?,
        systemServerHooksEnabled: Boolean,
    ): Boolean {
        if (store == null || packageName.isNullOrEmpty()) return false
        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.let { snapshot ->
            val viewport = snapshot.viewport
            if (viewport.owner != RuntimeOwner.SYSTEM_SERVER &&
                viewport.owner != RuntimeOwner.UNRESOLVED
            ) return false
            if (!viewport.targetSpec.isRelativeScale ||
                !systemServerHooksEnabled ||
                WebApkCarrierResolver.isWebApkOwnerPackage(packageName)
            ) return false
            return relativeResult(store, packageName)?.provenance ==
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER
        }
        if (!store.getTargetViewportSpec(packageName).isRelativeScale ||
            !systemServerHooksEnabled ||
            WebApkCarrierResolver.isWebApkOwnerPackage(packageName)
        ) {
            return false
        }
        if (ViewportApplyMode.SYSTEM != EffectiveModeResolver.resolveViewportMode(
            store.getTargetViewportApplyMode(packageName),
            true,
            )
        ) {
            return false
        }
        return relativeResult(store, packageName)?.provenance ==
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER
    }

    /**
     * system_server copies the full display result onto a smaller window.
     * The dp then reconstructs the display pixels, so the copy has to be
     * recognized from the remembered window's different shape.
     */
    private fun displayResultWasCopiedOntoAnotherWindow(
        store: DpisConfigStore?,
        packageName: String?,
        config: Configuration?,
    ): Boolean {
        if (!alreadyCarriesRelativeResult(store, packageName, config)) return false
        if (!WindowBoundsState.isWindowScopedForConfiguration(packageName, config)) return false
        return !WindowBoundsState.matchesWindowConfiguration(packageName, config)
    }

    /**
     * Resources may expose a configuration after its viewport dimensions change
     * but before its density changes. Keep that transaction with system_server
     * instead of converting the published result back to the source viewport.
     */
    private fun configurationCarriesPublishedResultDimensions(
        store: DpisConfigStore?,
        packageName: String?,
        config: Configuration?,
    ): Boolean {
        if (config == null) return false
        val record = relativeResult(store, packageName) ?: return false
        return matchesPublishedResultDimensions(record, config)
    }

    private fun configurationCarriesPublishedResultDimensions(
        context: OwnershipContext,
        config: Configuration?,
    ): Boolean = context.record?.let { matchesPublishedResultDimensions(it, config) } == true

    private fun matchesPublishedResultDimensions(
        record: ViewportRuntimeMarkerBridge.MarkerRecord,
        config: Configuration?,
    ): Boolean {
        return !(config == null || record.resultWidthDp <= 0 || record.resultHeightDp <= 0 ||
                record.resultDensityDpi <= 0) && config.screenWidthDp == record.resultWidthDp &&
                config.screenHeightDp == record.resultHeightDp &&
                (config.smallestScreenWidthDp <= 0 ||
                        config.smallestScreenWidthDp == record.resultSmallestWidthDp)
        /**
         * Whether this configuration already carries the published dp geometry.
         *
         * WHAT IT IS FOR. Callers use this to tell "the published result has arrived" from
         * "this configuration still needs a target". Density is deliberately excluded: a
         * configuration can arrive with the published width and height while its density is
         * still the physical value, which is a transition state rather than a different
         * result. `retainPublishedDisplay` writes the published density in that state
         * instead of deriving a new scale.
         *
         * WHY EXCLUDING DENSITY IS LOAD-BEARING. Three contracts depend on it
         * (`publishedDimensionsKeepThePublishedDensityWithoutAnotherScale`,
         * `publishedResultDimensionsStaySystemOwnedDuringDensityTransition`,
         * `publishedDimensionsReceiveThePublishedDensity`). Adding a density comparison
         * made the transition state fall through to re-derivation and failed all three.
         *
         * WHEN TO OVERTURN. When no caller can deliver published geometry with a
         * non-published density, the transition state disappears and the density may join
         * the comparison.
         */
    }

    private fun publishedDisplay(
        record: ViewportRuntimeMarkerBridge.MarkerRecord,
    ): VirtualDisplayOverride.Result? {
        val widthPx = pixelsFor(record.resultWidthDp, record.resultDensityDpi)
        val heightPx = pixelsFor(record.resultHeightDp, record.resultDensityDpi)
        if (widthPx <= 0 || heightPx <= 0) return null
        return VirtualDisplayOverride.Result(
            record.resultWidthDp,
            record.resultHeightDp,
            record.resultSmallestWidthDp,
            record.resultDensityDpi,
            widthPx,
            heightPx,
        )
    }

    private fun pixelsFor(sizeDp: Int, densityDpi: Int): Int =
        if (sizeDp <= 0 || densityDpi <= 0) 0 else round(sizeDp * (densityDpi / 160f)).toInt()

    private fun belongsToActiveWindow(packageName: String?, config: Configuration?): Boolean {
        if (config == null) return false
        if (ViewportConfigurationScope.isWindowScoped(config)) return true
        if (WindowBoundsState.matchesWindowConfiguration(packageName, config)) return true
        if (!WindowBoundsState.hasActiveWindow(packageName) &&
            WindowBoundsState.isWindowScopedForConfiguration(packageName, config)
        ) return true
        if (!WindowBoundsState.hasActiveWindow(packageName)) return false
        if (config.densityDpi <= 0 || config.screenWidthDp <= 0 || config.screenHeightDp <= 0) {
            return false
        }
        val width = round(config.screenWidthDp * (config.densityDpi / 160f)).toInt()
        val height = round(config.screenHeightDp * (config.densityDpi / 160f)).toInt()
        return width > 0 && height > 0 &&
            !WindowBoundsState.matchesDisplayPixels(packageName, width, height)
    }

    private fun alreadyCarriesRelativeResult(
        store: DpisConfigStore?,
        packageName: String?,
        config: Configuration?,
    ): Boolean {
        if (config == null) return false
        val record = relativeResult(store, packageName) ?: return false
        val scope = if (ViewportConfigurationScope.isWindowScoped(config)) {
            ViewportSourceSnapshot.SCOPE_WINDOW
        } else {
            ViewportSourceSnapshot.SCOPE_DISPLAY
        }
        return ViewportRuntimeMarkerBridge.configurationSignature(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            config.densityDpi,
            scope,
        ) == record.resultSignature
    }

    private fun alreadyCarriesRelativeResult(
        context: OwnershipContext,
        config: Configuration?,
    ): Boolean {
        if (config == null) return false
        val record = context.record ?: return false
        val scope = if (ViewportConfigurationScope.isWindowScoped(config)) {
            ViewportSourceSnapshot.SCOPE_WINDOW
        } else {
            ViewportSourceSnapshot.SCOPE_DISPLAY
        }
        return ViewportRuntimeMarkerBridge.configurationSignature(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            config.densityDpi,
            scope,
        ) == record.resultSignature
    }

    private fun relativeResult(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): ViewportRuntimeMarkerBridge.MarkerRecord? {
        if (store == null || packageName.isNullOrEmpty()) return null
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName)
        val spec: ViewportTargetSpec
        val mode: String
        if (snapshot != null) {
            val viewport = snapshot.viewport
            if (viewport.owner != RuntimeOwner.SYSTEM_SERVER &&
                viewport.owner != RuntimeOwner.UNRESOLVED
            ) return null
            spec = viewport.targetSpec
            mode = viewport.mode
        } else {
            spec = store.getTargetViewportSpec(packageName)
            mode = EffectiveModeResolver.resolveViewportMode(
                store.getTargetViewportApplyMode(packageName),
                policy?.systemServerHooksEnabled ?: store.isSystemServerHooksEnabled(),
            )
        }
        if (!spec.isRelativeScale() || mode != ViewportApplyMode.SYSTEM) return null
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            spec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        val record = marker.record
        if (!marker.hit || record == null ||
            record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
            record.resultDensityDpi <= 0
        ) return null
        return record
    }
}
