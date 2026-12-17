package io.github.kwensiu.dpis.viewport.platform.display

import android.graphics.Point
import android.os.Trace
import android.util.DisplayMetrics
import android.view.Display
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.probe.RuntimeDiagnosticLogFingerprint
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.DisplayCallbackGeometry
import io.github.kwensiu.dpis.viewport.EffectiveModeResolver
import io.github.kwensiu.dpis.viewport.RelativeViewportOwnership
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHookDiagnostics.beginPerfettoRouteSection
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHookDiagnostics.logIfChanged
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHookDiagnostics.recordViewportProbeAtMostEvery
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHookDiagnostics.recordViewportSkipAtMostEvery
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHookDiagnostics.safeValue
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportFallback.derivePackageScopedOverride
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportFallback.rememberFallback
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportFallback.resolveCachedFallback
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportFallback.resolveCurrentPackageName
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportFallback.resolvePackageScopedOverride
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportFallback.shouldApplyOverrideForPackage
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportProjection.applyDisplayInfo
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportProjection.applyDisplayMetrics
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportProjection.applyPoint
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportProjection.consumeCompatDisplayMetrics
import kotlin.concurrent.Volatile

internal object DisplayViewportProjection {
    private const val DEFAULT_DISPLAY_ID = 0

    @Volatile
    private var compatDisplayRoute: AppProcessDensityProjection.ViewportRouteContext? = null

    @Volatile
    private var compatDisplayDensityWriteDisabled = false

    @Volatile
    private var targetPackageName: String? = null

    @Volatile
    private var targetStore: DpisConfigStore? = null

    fun configure(
        packageName: String?,
        store: DpisConfigStore?,
        route: AppProcessDensityProjection.ViewportRouteContext?,
        densityWriteDisabled: Boolean,
    ) {
        targetPackageName = packageName
        targetStore = store
        compatDisplayRoute = route
        compatDisplayDensityWriteDisabled = densityWriteDisabled
    }

    /**
     * Whether a frozen route may consume display-scoped callbacks.
     *
     * WHAT IT IS FOR. [install] freezes the app-process route for every SYSTEM-resolved
     * plan, which includes AUTO requests. Only a COMPAT app-process owner has a
     * display-scoped density to hand these callbacks; an unresolved AUTO route owns
     * just the window-scoped ResourcesManager fallback.
     *
     * WHY THE PACKAGE CHECK ALONE IS NOT ENOUGH. A frozen route also decides
     * `hasFrozenCompatRoute`, which suppresses the generic fallback in
     * [DisplayHookInstaller]. Freezing an AUTO route under that name would both claim
     * the callback and remove the only writer.
     */
    private fun isDisplayConsumerRoute(
        route: AppProcessDensityProjection.ViewportRouteContext?,
    ): Boolean = route != null &&
            route.owner == RuntimeOwner.APP_PROCESS &&
            route.mode == ViewportApplyMode.COMPAT

    fun hasFrozenCompatRoute(): Boolean = isDisplayConsumerRoute(compatDisplayRoute)

    fun setTargetPackageName(packageName: String?) {
        targetPackageName = packageName
    }

    fun setTargetStore(store: DpisConfigStore?) {
        targetStore = store
    }

    fun handleAppProcessDisplayMetrics(
        metrics: DisplayMetrics?,
        displayId: Int?,
    ): Boolean {
        if (metrics == null) return false
        val packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(
            targetStore, targetPackageName,
        )
        if (consumeCompatDisplayMetrics(metrics, displayId, packageName)) return true
        val store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(targetStore, packageName)
        return AppProcessDensityProjection.applyMetrics(metrics, packageName, store)
    }

    /** Returns true when the frozen compat route owns this callback, even if no DISPLAY result has settled yet. */
    fun applyCompatDisplayMetricsForLegacy(metrics: DisplayMetrics?, display: Any?): Boolean {
        val packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(
            targetStore, targetPackageName,
        )
        return consumeCompatDisplayMetrics(metrics, (display as? Display)?.displayId, packageName)
    }

    private fun consumeCompatDisplayMetrics(
        metrics: DisplayMetrics?,
        displayId: Int?,
        packageName: String?,
    ): Boolean {
        val route = compatDisplayRouteFor(packageName) ?: return false
        val targetDensityDpi = settledDisplayDensity(route)
        if (metrics != null && targetDensityDpi != null && !compatDisplayDensityWriteDisabled) {
            applyCompatDisplayDensity(metrics, targetDensityDpi, displayId)
        }
        return true
    }

    private fun compatDisplayRouteFor(
        packageName: String?,
    ): AppProcessDensityProjection.ViewportRouteContext? {
        if (packageName.isNullOrBlank()) return null
        compatDisplayRoute
            ?.takeIf { it.packageName == packageName && isDisplayConsumerRoute(it) }
            ?.let { return it }
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName) ?: return null
        val decision = snapshot.viewport
        /**
         * Only the frozen COMPAT owner consumes a settled DISPLAY density here.
         *
         * WHAT IT IS FOR. It feeds [consumeCompatDisplayMetrics] and the DisplayInfo
         * branch with the generation-bound display density that COMPAT settled through
         * its Resources projection.
         *
         * WHY NOT EVERY APP-PROCESS CANDIDATE. `appProcessProjectionCandidate` also
         * covers an unresolved AUTO route, whose grant is the window-scoped
         * ResourcesManager fallback. Treating that route as a display owner made this
         * consumer claim every Display callback while no DISPLAY density had settled,
         * so the callback stood down with its physical density and its own pixels.
         *
         * WHEN TO OVERTURN. When the AUTO app-process fallback also settles a
         * display-scoped density, both routes consume it and this check can widen back
         * to the candidate predicate.
         */
        if (decision.owner != RuntimeOwner.APP_PROCESS ||
            decision.mode != ViewportApplyMode.COMPAT || !decision.targetSpec.isEnabled
        ) return null
        return AppProcessDensityProjection.ViewportRouteContext(
            packageName,
            snapshot.generation,
            decision.owner,
            decision.mode,
            decision.targetSpec,
            decision.requestedMode,
            decision.autoFallbackAllowed,
        )
    }

    private fun settledDisplayDensity(
        route: AppProcessDensityProjection.ViewportRouteContext,
    ): Int? = io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledDisplayDensityFor(
        route.packageName,
        route.generation,
    )

    /**
     * Makes default Display metrics consume the already resolved display target.
     *
     * WHAT IT IS FOR. COMPAT rewrites Resources through its app-process owner, while the
     * corresponding Display callbacks used to remain physical. Reading a generation-bound
     * DISPLAY record makes these APIs report the same density without deriving from the
     * callback's UNKNOWN scope or changing its physical pixel dimensions.
     *
     * WHY THE DEFAULT DISPLAY AND SETTLED RECORD ARE REQUIRED. A secondary display or an
     * unclassified scratch metrics object has no ownership proof for this app target; using
     * it would cross-write an unrelated surface or compound from an earlier output.
     *
     * WHEN TO OVERTURN. When compat no longer owns the app-process viewport, or when the
     * platform routes Display density through the same projected Resources instance, this
     * consumer becomes redundant and can be removed.
     */
    @Suppress("DEPRECATION") // Read and write scaledDensity to retain the existing display font-scale projection.
    private fun applyCompatDisplayDensity(
        metrics: DisplayMetrics,
        targetDensityDpi: Int,
        displayId: Int?,
    ): Boolean {
        if (displayId != DEFAULT_DISPLAY_ID || targetDensityDpi <= 0) return false
        val density = DensityOverride.densityFromDpi(targetDensityDpi)
        val fontScale = if (metrics.density > 0f && metrics.scaledDensity > 0f) {
            metrics.scaledDensity / metrics.density
        } else {
            1f
        }
        val scaledDensity = density * fontScale
        val changed = metrics.densityDpi != targetDensityDpi ||
                metrics.density != density || metrics.scaledDensity != scaledDensity
        if (!changed) return true
        val fromDensityDpi = metrics.densityDpi
        metrics.densityDpi = targetDensityDpi
        metrics.density = density
        metrics.scaledDensity = scaledDensity
        DensityOverride.alignProcessBitmapDensity(targetDensityDpi)
        RuntimeHotPathEvents.countRoute(
            "viewport.display_density",
            "from=" + fromDensityDpi + "_to=" + targetDensityDpi,
        )
        return true
    }

    fun applyCompatDisplayDensityForTest(
        metrics: DisplayMetrics?,
        target: VirtualDisplayOverride.Result?,
        displayId: Int?,
    ): Boolean = metrics != null && target != null &&
            applyCompatDisplayDensity(metrics, target.densityDpi, displayId)

    private fun applyCompatDisplayInfoDensity(
        displayInfo: Any,
        targetDensityDpi: Int,
        displayId: Int?,
    ): Boolean = displayId == DEFAULT_DISPLAY_ID && targetDensityDpi > 0 &&
            writeIntField(displayInfo, "logicalDensityDpi", targetDensityDpi)

    fun applyCompatDisplayInfoDensityForTest(
        displayInfo: Any?,
        target: VirtualDisplayOverride.Result?,
        displayId: Int?,
    ): Boolean = displayInfo != null && target != null &&
            applyCompatDisplayInfoDensity(displayInfo, target.densityDpi, displayId)

    @Suppress("DEPRECATION") // Preserve the existing callback font-scale projection and scaledDensity diagnostics.
    fun applyDisplayMetrics(metrics: DisplayMetrics?, sourceTag: String) {
        if (metrics == null) {
            return
        }
        val perfettoSection = beginPerfettoRouteSection()
        try {
            val routeName = "display_metrics_override"
            val currentPackageName = resolveCurrentPackageName()
            recordViewportProbeAtMostEvery(
                targetPackageName,
                routeName,
                ("source=" + sourceTag
                        + ", " + RuntimeDiagnosticLogFingerprint.field()
                        + ", callback=Display." + sourceTag)
            )
            if (!shouldApplyOverrideForPackage(targetPackageName, currentPackageName)) {
                recordViewportSkipAtMostEvery(
                    targetPackageName,
                    routeName,
                    ("source=" + sourceTag
                            + ", reason=package_mismatch_or_unresolved"
                            + ", targetPackage=" + safeValue(targetPackageName)
                            + ", currentPackage=" + safeValue(currentPackageName))
                )
                return
            }
            val effectivePackageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(
                targetStore, targetPackageName
            )
            val effectiveStore = WebApkRuntimeOwnerBridge.resolveEffectiveStore(
                targetStore, effectivePackageName
            )
            if (currentPackageUsesCompatViewport()) {
                return
            }
            if (RelativeViewportOwnership.metricsCarryRelativeResult(
                    effectiveStore,
                    effectivePackageName,
                    metrics.densityDpi,
                    metrics.widthPixels,
                    metrics.heightPixels,
                )
            ) {
                recordViewportSkipAtMostEvery(
                    targetPackageName,
                    routeName,
                    "source=$sourceTag, reason=system_server_owns_relative_viewport",
                )
                return
            }
            var override = resolvePackageScopedOverride(
                effectivePackageName, effectiveStore
            )
            if (override == null) {
                override =
                    derivePackageScopedOverride(effectivePackageName, effectiveStore, metrics)
            }
            if (override == null) {
                recordViewportSkipAtMostEvery(
                    targetPackageName,
                    routeName,
                    "source=" + sourceTag + ", reason=no_package_scoped_override"
                )
                return
            }
            val originalDensityDpi = metrics.densityDpi
            val originalDensity = metrics.density
            @Suppress("DEPRECATION") // Preserve original and projected scaledDensity during callback projection and restoration.
            val originalScaledDensity = metrics.scaledDensity
            val originalWidthPixels = metrics.widthPixels
            val originalHeightPixels = metrics.heightPixels
            if (override.densityDpi > 0 && override.widthPx > 0 && override.heightPx > 0) {
                val targetSpec = effectiveStore!!.getTargetViewportSpec(effectivePackageName)
                if (targetSpec.isEnabled) {
                    rememberFallback(effectivePackageName, targetSpec, override)
                }
            }
            var fontScale =
                if (metrics.density > 0f) (metrics.scaledDensity / metrics.density) else 1.0f
            if (fontScale <= 0f) {
                fontScale = 1.0f
            }
            DensityWriteTrace.instant("display", override.densityDpi, "from=${metrics.densityDpi}")
            metrics.densityDpi = override.densityDpi
            metrics.density = DensityOverride.densityFromDpi(override.densityDpi)
            metrics.scaledDensity = metrics.density * fontScale
            // Real metrics already carry the physical display surface. Replacing it
            // with the last app-window result (for example 1080x2208 instead of
            // 1080x2376) makes the renderer see inconsistent physical bounds.
            val surface = if (DisplayCallbackGeometry.keepsPhysicalCallbackPixels(sourceTag)) {
                intArrayOf(originalWidthPixels, originalHeightPixels)
            } else {
                DisplayCallbackGeometry.surfacePixels(
                    originalWidthPixels,
                    originalHeightPixels,
                    override.widthPx,
                    override.heightPx,
                )
            }
            metrics.widthPixels = surface[0]
            metrics.heightPixels = surface[1]
            val changed = originalDensityDpi != metrics.densityDpi ||
                    originalDensity != metrics.density ||
                    originalScaledDensity != metrics.scaledDensity ||
                    originalWidthPixels != metrics.widthPixels || originalHeightPixels != metrics.heightPixels
            if (!changed) {
                recordViewportSkipAtMostEvery(
                    targetPackageName,
                    routeName,
                    ("source=" + sourceTag + ", reason=stable_target"
                            + ", widthPx=" + metrics.widthPixels
                            + ", heightPx=" + metrics.heightPixels
                            + ", densityDpi=" + metrics.densityDpi)
                )
                return
            }
            val message = ("Display override(" + sourceTag + "): package="
                    + safeValue(effectivePackageName)
                    + ", widthPx=" + metrics.widthPixels
                    + ", heightPx=" + metrics.heightPixels
                    + ", densityDpi=" + metrics.densityDpi)
            if (logIfChanged(effectivePackageName + ":metrics:" + sourceTag, message)) {
                RuntimeHotPathEvents.applied(
                    effectivePackageName,
                    "viewport",
                    routeName,
                    ("source=" + sourceTag
                            + ", widthPx=" + originalWidthPixels + "->" + metrics.widthPixels
                            + ", heightPx=" + originalHeightPixels + "->" + metrics.heightPixels
                            + ", densityDpi=" + originalDensityDpi + "->" + metrics.densityDpi
                            + ", density=" + originalDensity + "->" + metrics.density
                            + ", scaledDensity=" + originalScaledDensity + "->"
                            + metrics.scaledDensity)
                )
            }
        } finally {
            if (perfettoSection) {
                Trace.endSection()
            }
        }
    }

    fun applyPoint(point: Point?, sourceTag: String) {
        if (point == null) {
            return
        }
        if (currentPackageUsesCompatViewport()) {
            return
        }
        val routeName = "display_size_override"
        val currentPackageName = resolveCurrentPackageName()
        recordViewportProbeAtMostEvery(
            targetPackageName,
            routeName,
            ("source=" + sourceTag
                    + ", " + RuntimeDiagnosticLogFingerprint.field()
                    + ", callback=Display." + sourceTag)
        )
        if (!shouldApplyOverrideForPackage(targetPackageName, currentPackageName)) {
            recordViewportSkipAtMostEvery(
                targetPackageName,
                routeName,
                ("source=" + sourceTag
                        + ", reason=package_mismatch_or_unresolved"
                        + ", targetPackage=" + safeValue(targetPackageName)
                        + ", currentPackage=" + safeValue(currentPackageName))
            )
            return
        }
        val effectivePackageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(
            targetStore, targetPackageName
        )
        val effectiveStore = WebApkRuntimeOwnerBridge.resolveEffectiveStore(
            targetStore, effectivePackageName
        )
        var override = resolvePackageScopedOverride(
            effectivePackageName, effectiveStore
        )
        if (override == null) {
            override = resolveCachedFallback(effectivePackageName, effectiveStore)
        }
        if (override == null) {
            recordViewportSkipAtMostEvery(
                targetPackageName,
                routeName,
                "source=" + sourceTag + ", reason=no_package_scoped_override"
            )
            return
        }
        val originalX = point.x
        val originalY = point.y
        // getRealSize is a physical display query; keep the callback's own
        // pixels even when a window-scoped viewport record is cached.
        val surface = if (DisplayCallbackGeometry.keepsPhysicalCallbackPixels(sourceTag)) {
            intArrayOf(originalX, originalY)
        } else {
            DisplayCallbackGeometry.surfacePixels(
                originalX, originalY, override.widthPx, override.heightPx,
            )
        }
        point.x = surface[0]
        point.y = surface[1]
        if (originalX == point.x && originalY == point.y) {
            recordViewportSkipAtMostEvery(
                targetPackageName,
                routeName,
                ("source=" + sourceTag + ", reason=stable_target"
                        + ", size=" + point.x + "x" + point.y)
            )
            return
        }
        val message = ("Display override(" + sourceTag + "): package="
                + safeValue(effectivePackageName) + ", size=" + point.x + "x" + point.y)
        if (logIfChanged(effectivePackageName + ":point:" + sourceTag, message)) {
            RuntimeHotPathEvents.applied(
                effectivePackageName,
                "viewport",
                routeName,
                ("source=" + sourceTag
                        + ", widthPx=" + originalX + "->" + point.x
                        + ", heightPx=" + originalY + "->" + point.y)
            )
        }
    }

    fun applyDisplayInfo(
        displayInfo: Any?,
        sourceTag: String,
        displayId: Int? = null,
    ) {
        if (displayInfo == null) {
            return
        }
        compatDisplayRouteFor(
            WebApkRuntimeOwnerBridge.resolveEffectivePackage(targetStore, targetPackageName),
        )?.let { route ->
            val targetDensityDpi = settledDisplayDensity(route)
            if (targetDensityDpi != null) {
                applyCompatDisplayInfoDensity(displayInfo, targetDensityDpi, displayId)
            }
            return
        }
        if (currentPackageUsesCompatViewport()) {
            return
        }
        val routeName = "display_info_override"
        val currentPackageName = resolveCurrentPackageName()
        recordViewportProbeAtMostEvery(
            targetPackageName,
            routeName,
            ("source=" + sourceTag
                    + ", " + RuntimeDiagnosticLogFingerprint.field()
                    + ", callback=Display." + sourceTag)
        )
        if (!shouldApplyOverrideForPackage(targetPackageName, currentPackageName)) {
            recordViewportSkipAtMostEvery(
                targetPackageName,
                routeName,
                ("source=" + sourceTag
                        + ", reason=package_mismatch_or_unresolved"
                        + ", targetPackage=" + safeValue(targetPackageName)
                        + ", currentPackage=" + safeValue(currentPackageName))
            )
            return
        }
        val effectivePackageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(
            targetStore, targetPackageName
        )
        val effectiveStore = WebApkRuntimeOwnerBridge.resolveEffectiveStore(
            targetStore, effectivePackageName
        )
        var override = resolvePackageScopedOverride(
            effectivePackageName, effectiveStore
        )
        if (override == null) {
            override = resolveCachedFallback(effectivePackageName, effectiveStore)
        }
        if (override == null) {
            recordViewportSkipAtMostEvery(
                targetPackageName,
                routeName,
                "source=" + sourceTag + ", reason=no_package_scoped_override"
            )
            return
        }
        // DisplayInfo is the physical display. Keep this callback's geometry.
        // A cached window such as 1080x2208 must not replace 1080x2376.
        val originalLogicalWidth = readIntField(displayInfo, "logicalWidth") ?: 0
        val originalLogicalHeight = readIntField(displayInfo, "logicalHeight") ?: 0
        val originalAppWidth = readIntField(displayInfo, "appWidth") ?: 0
        val originalAppHeight = readIntField(displayInfo, "appHeight") ?: 0
        var changed = false
        changed = changed or writeIntField(displayInfo, "logicalDensityDpi", override.densityDpi)
        if (!changed) {
            recordViewportSkipAtMostEvery(
                targetPackageName,
                routeName,
                ("source=" + sourceTag + ", reason=stable_target"
                        + ", logical=" + originalLogicalWidth + "x" + originalLogicalHeight
                        + ", densityDpi=" + override.densityDpi)
            )
            return
        }
        val message = ("Display override(" + sourceTag + "): package="
                + safeValue(effectivePackageName) + ", logical=" + originalLogicalWidth + "x"
                + originalLogicalHeight + ", app=" + originalAppWidth + "x" + originalAppHeight
                + ", densityDpi=" + override.densityDpi)
        if (logIfChanged(effectivePackageName + ":displayInfo:" + sourceTag, message)) {
            RuntimeHotPathEvents.applied(
                effectivePackageName,
                "viewport",
                routeName,
                ("source=" + sourceTag
                        + ", logicalWidth=" + originalLogicalWidth
                        + ", logicalHeight=" + originalLogicalHeight
                        + ", appWidth=" + originalAppWidth
                        + ", appHeight=" + originalAppHeight
                        + ", densityDpi=" + override.densityDpi)
            )
        }
    }

    private fun currentPackageUsesCompatViewport(): Boolean {
        val store = targetStore ?: return false
        val packageName = targetPackageName ?: return false
        val effectivePackageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(
            store, packageName,
        )
        val effectiveStore = WebApkRuntimeOwnerBridge.resolveEffectiveStore(
            store, effectivePackageName,
        ) ?: return false
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(effectivePackageName)
        snapshot?.viewport?.let { decision ->
            /**
             * Display callbacks are display-scoped, so only a proven display owner may
             * suppress them.
             *
             * WHAT IT IS FOR. It tells [applyDisplayMetrics], [applyPoint] and
             * [applyDisplayInfo] to stand down when the app-process COMPAT route already
             * projects the display result, or when system_server owns it.
             *
             * WHY `appProcessProjectionCandidate` IS NOT ENOUGH. That predicate also
             * matches an unresolved AUTO route, whose only grant is the window-scoped
             * ResourcesManager fallback. Treating it as a display owner suppressed every
             * Display callback while nothing display-level had been published, which
             * left the physical density and the callback's own pixels in place.
             *
             * WHEN TO OVERTURN. When AUTO's app-process fallback also publishes a
             * display-scoped result, both routes own the callback and this check can
             * use the candidate predicate again.
             */
            return decision.owner == RuntimeOwner.SYSTEM_SERVER ||
                    (decision.owner == RuntimeOwner.APP_PROCESS &&
                            decision.mode == ViewportApplyMode.COMPAT)
        }
        return EffectiveModeResolver.resolveViewportMode(
            effectiveStore.getTargetViewportApplyMode(effectivePackageName),
            effectiveStore.isSystemServerHooksEnabled(),
        ) == ViewportApplyMode.COMPAT
    }

    private fun readIntField(target: Any, fieldName: String): Int? {
        try {
            val field = target.javaClass.getDeclaredField(fieldName)
            field.isAccessible = true
            return field.getInt(target)
        } catch (ignored: Throwable) {
            return null
        }
    }

    private fun writeIntField(target: Any, fieldName: String, value: Int): Boolean {
        try {
            val field = target.javaClass.getDeclaredField(fieldName)
            field.isAccessible = true
            val current = field.getInt(target)
            if (current == value) {
                return false
            }
            field.setInt(target, value)
            return true
        } catch (ignored: Throwable) {
            return false
        }
    }

}
