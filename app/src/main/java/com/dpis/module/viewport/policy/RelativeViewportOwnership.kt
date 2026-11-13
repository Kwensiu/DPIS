package com.dpis.module.viewport

import android.content.res.Configuration
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.webapk.WebApkCarrierResolver
import com.dpis.module.viewport.window.WindowBoundsState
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

    @JvmStatic
    fun shouldDefer(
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
        if (densityDpi <= 0 || widthPixels <= 0 || heightPixels <= 0 ||
            record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
            record.resultDensityDpi != densityDpi
        ) return false
        return pixelsMatchPublishedResult(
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

    @JvmStatic
    fun shouldDefer(store: DpisConfigStore?, packageName: String?): Boolean =
        shouldDefer(store, packageName, store?.isSystemServerHooksEnabled() == true)

    @JvmStatic
    fun shouldDefer(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy?,
    ): Boolean = shouldDefer(
        store,
        packageName,
        policy?.systemServerHooksEnabled ?: (store?.isSystemServerHooksEnabled() == true),
    )

    /**
     * system_server owns a configuration only after that object already shows
     * the published width and height. The same physical pixels fit both the
     * source width and the scaled width, so pixel equality cannot decide.
     * A configuration still at the source width is scaled here. A smaller
     * window is also scaled here, because system_server copies the full
     * display result onto it.
     */
    @JvmStatic
    fun shouldDefer(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy?,
        config: Configuration?,
    ): Boolean {
        if (!shouldDefer(store, packageName, policy)) return false
        if (belongsToActiveWindow(packageName, config)) return false
        if (displayResultWasCopiedOntoAnotherWindow(store, packageName, config)) return false
        if (configurationCarriesPublishedResultDimensions(store, packageName, config)) return true
        return alreadyCarriesRelativeResult(store, packageName, config)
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
        if (VirtualDisplayState.get() != null) return changed

        val display = publishedDisplay(record) ?: return changed
        val spec = ProcessRuntimeSnapshotRegistry.forPackage(resolvedPackageName)
            ?.viewport?.targetSpec
            ?: resolvedStore.getTargetViewportSpec(resolvedPackageName)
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
        if (record.scope != ViewportSourceSnapshot.SCOPE_DISPLAY) return false
        return !matchesPublishedResultDimensions(record, config)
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
        if (record.provenance != ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER ||
            record.resultDensityDpi != densityDpi
        ) {
            return false
        }
        return pixelsMatchPublishedResult(
            pixelsFor(record.resultWidthDp, record.resultDensityDpi),
            widthPixels,
        ) && pixelsMatchPublishedResult(
            pixelsFor(record.resultHeightDp, record.resultDensityDpi),
            heightPixels,
        )
    }

    private fun pixelsMatchPublishedResult(expected: Int, actual: Int): Boolean =
        expected > 0 && actual > 0 && kotlin.math.abs(expected - actual) <= 2

    @JvmStatic
    fun shouldDefer(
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
        if (config == null || record.resultWidthDp <= 0 || record.resultHeightDp <= 0 ||
            record.resultDensityDpi <= 0
        ) {
            return false
        }
        return config.screenWidthDp == record.resultWidthDp &&
            config.screenHeightDp == record.resultHeightDp &&
            (config.smallestScreenWidthDp <= 0 ||
                config.smallestScreenWidthDp == record.resultSmallestWidthDp)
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
