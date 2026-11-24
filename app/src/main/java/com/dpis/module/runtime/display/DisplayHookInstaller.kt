package com.dpis.module.runtime.display


import android.graphics.Point
import android.os.Trace
import android.util.DisplayMetrics
import android.view.Display
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DensityWriteTrace
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.runtime.ProcessScopedInstallGate
import com.dpis.module.runtime.hookapi.ModernApiCapabilitiesResolver
import com.dpis.module.runtime.probe.DebugPackageOverride
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.probe.RuntimeDiagnosticLogFingerprint
import com.dpis.module.runtime.probe.RuntimeHotPathEvidenceSampler
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.AppProcessDensityProjection
import com.dpis.module.viewport.DensityOverride
import com.dpis.module.viewport.DisplayCallbackGeometry
import com.dpis.module.viewport.EffectiveModeResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportPropertyBridge
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.RelativeViewportOwnership
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.Hooker
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.Volatile
import kotlin.math.max
import kotlin.math.min

object DisplayHookInstaller {
    private const val DEFAULT_DISPLAY_ID = 0
    private const val PROP_DISABLE_COMPAT_DISPLAY_DENSITY_PACKAGE =
        "debug.dpis.compat_display_density_off_package"

    @Volatile
    private var installedPid = -1

    @Volatile
    private var compatDisplayRoute: AppProcessDensityProjection.ViewportRouteContext? = null

    @Volatile
    private var compatDisplayDensityWriteDisabled = false

    private val perfettoRouteSamples = AtomicInteger()
    private const val PERFETTO_ROUTE_SAMPLE_STRIDE = 512
    private const val PERFETTO_ROUTE_WARMUP_SAMPLES = 8

    @Volatile
    private var targetPackageName: String? = null

    @Volatile
    private var targetStore: DpisConfigStore? = null

    @Volatile
    private var effectiveSystemServerHooksEnabled: Boolean? = null

    @Volatile
    private var currentPackageNameMethod: Method? = null

    @Volatile
    private var currentPackageNameUnavailable = false
    private val RUNTIME_FALLBACK_OVERRIDES = ConcurrentHashMap<String, RuntimeFallbackOverride>()
    private val LAST_MESSAGES = ConcurrentHashMap<String, String>()
    private val HOTPATH_SAMPLER = RuntimeHotPathEvidenceSampler()
    private const val HOOK_ID_DISPLAY_GET_METRICS = "display_get_metrics"
    private const val HOOK_ID_DISPLAY_GET_REAL_METRICS = "display_get_real_metrics"
    private const val HOOK_ID_DISPLAY_GET_DISPLAY_INFO = "display_get_display_info"
    private const val HOOK_ID_DISPLAY_GET_SIZE = "display_get_size"
    private const val HOOK_ID_DISPLAY_GET_REAL_SIZE = "display_get_real_size"

    @JvmStatic
    fun resetForHotReload() {
        installedPid = -1
        compatDisplayRoute = null
        compatDisplayDensityWriteDisabled = false
        targetPackageName = null
        targetStore = null
        effectiveSystemServerHooksEnabled = null
        currentPackageNameMethod = null
        currentPackageNameUnavailable = false
        RUNTIME_FALLBACK_OVERRIDES.clear()
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    @JvmOverloads
    fun install(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
    ) {
        if (ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)) {
            return
        }
        synchronized(DisplayHookInstaller::class.java) {
            if (ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)) {
                return
            }
            targetPackageName = packageName
            targetStore = store
            effectiveSystemServerHooksEnabled = policy?.systemServerHooksEnabled
            compatDisplayRoute = null
            compatDisplayDensityWriteDisabled = false
            val bootClassLoader = ClassLoader.getSystemClassLoader()
            val displayClass = Class.forName("android.view.Display", false, bootClassLoader)
            hookDisplayMetricsMethod(xposed, displayClass, "getMetrics")
            hookDisplayMetricsMethod(xposed, displayClass, "getRealMetrics")
            hookDisplayInfoMethod(xposed, displayClass, bootClassLoader)
            hookPointMethod(xposed, displayClass, "getSize")
            hookPointMethod(xposed, displayClass, "getRealSize")
            installedPid = ProcessScopedInstallGate.currentPid()
            DpisLog.i("Display hook ready, " + RuntimeDiagnosticLogFingerprint.field())
        }
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun installCompatDensityHooks(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
    ) {
        val route = AppProcessDensityProjection.freezeRoute(store, packageName, policy)
            ?.takeIf { it.owner == RuntimeOwner.APP_PROCESS && it.mode == ViewportApplyMode.COMPAT }
            ?: return
        if (ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)) return
        synchronized(DisplayHookInstaller::class.java) {
            if (ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)) return
            targetPackageName = packageName
            targetStore = store
            effectiveSystemServerHooksEnabled = policy?.systemServerHooksEnabled
            compatDisplayRoute = route
            compatDisplayDensityWriteDisabled = DebugPackageOverride.matches(
                PROP_DISABLE_COMPAT_DISPLAY_DENSITY_PACKAGE,
                packageName,
            )
            val bootClassLoader = ClassLoader.getSystemClassLoader()
            val displayClass = Class.forName("android.view.Display", false, bootClassLoader)
            hookDisplayMetricsMethod(xposed, displayClass, "getMetrics")
            hookDisplayMetricsMethod(xposed, displayClass, "getRealMetrics")
            hookDisplayInfoMethod(xposed, displayClass, bootClassLoader)
            installedPid = ProcessScopedInstallGate.currentPid()
            DpisLog.i(
                "Display compat density hook ready: package=$packageName, " +
                    "densityWriteDisabled=$compatDisplayDensityWriteDisabled",
            )
        }
    }

    @JvmStatic
    fun setTargetPackageNameForLegacy(packageName: String?) {
        targetPackageName = packageName
    }

    @JvmStatic
    fun setTargetStoreForLegacy(store: DpisConfigStore?) {
        targetStore = store
    }

    @Throws(ReflectiveOperationException::class)
    private fun hookDisplayMetricsMethod(
        xposed: XposedInterface, displayClass: Class<*>,
        methodName: String
    ) {
        val method = displayClass.getDeclaredMethod(methodName, DisplayMetrics::class.java)
        var hookBuilder =
            xposed.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        if ("getMetrics" == methodName) {
            hookBuilder = ModernApiCapabilitiesResolver.fromXposed(xposed)
                .applyStableHookId<HookBuilder>(hookBuilder, HOOK_ID_DISPLAY_GET_METRICS)
        } else if ("getRealMetrics" == methodName) {
            hookBuilder = ModernApiCapabilitiesResolver.fromXposed(xposed)
                .applyStableHookId<HookBuilder>(hookBuilder, HOOK_ID_DISPLAY_GET_REAL_METRICS)
        }
        hookBuilder
            .intercept(Hooker { chain: XposedInterface.Chain? ->
                val result = chain!!.proceed()
                val metrics = chain.getArg(0) as DisplayMetrics?
                val cachedSettledDensity = AppProcessDensityProjection.cachedSettledDisplayDensityDpi
                if (metrics != null && cachedSettledDensity > 0 &&
                    metrics.densityDpi == cachedSettledDensity
                ) {
                    return@Hooker result
                }
                val displayId = (chain.thisObject as? Display)?.displayId
                val projectionApplied = handleAppProcessDisplayMetrics(metrics, displayId)
                /**
                 * Keep the generic fallback outside the frozen compat owner route.
                 *
                 * WHAT IT IS FOR. SYSTEM and unresolved routes retain their existing
                 * projection/fallback behavior. COMPAT consumes a generation-bound DISPLAY
                 * result above and must not fall back to deriving from UNKNOWN metrics.
                 *
                 * WHY THE ROUTES STAY SEPARATE. The fallback derives from a callback's
                 * current pixels and density; in compat that input can already be an output
                 * or belong to another surface. Falling back would recreate the repeated
                 * density ladder this fixed-point route avoids.
                 *
                 * WHEN TO OVERTURN. When the generic fallback consumes the same frozen
                 * DISPLAY result without deriving from callback metrics, both branches can
                 * share one path.
                 */
                if (!projectionApplied && compatDisplayRoute == null) {
                    applyDisplayMetrics(metrics, methodName)
                }
                result
            })
    }

    @Throws(ReflectiveOperationException::class)
    private fun hookPointMethod(
        xposed: XposedInterface, displayClass: Class<*>,
        methodName: String
    ) {
        val method = displayClass.getDeclaredMethod(methodName, Point::class.java)
        var hookBuilder =
            xposed.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        if ("getSize" == methodName) {
            hookBuilder = ModernApiCapabilitiesResolver.fromXposed(xposed)
                .applyStableHookId<HookBuilder>(hookBuilder, HOOK_ID_DISPLAY_GET_SIZE)
        } else if ("getRealSize" == methodName) {
            hookBuilder = ModernApiCapabilitiesResolver.fromXposed(xposed)
                .applyStableHookId<HookBuilder>(hookBuilder, HOOK_ID_DISPLAY_GET_REAL_SIZE)
        }
        hookBuilder
            .intercept(Hooker { chain: XposedInterface.Chain? ->
                val result = chain!!.proceed()
                val point = chain.getArg(0) as Point?
                applyPoint(point, methodName)
                result
            })
    }

    private fun hookDisplayInfoMethod(
        xposed: XposedInterface,
        displayClass: Class<*>,
        bootClassLoader: ClassLoader?
    ) {
        try {
            val displayInfoClass = Class.forName("android.view.DisplayInfo", false, bootClassLoader)
            val method = displayClass.getDeclaredMethod("getDisplayInfo", displayInfoClass)
            // Stable id lets API 102 replace the same display info hook during hot reload.
            ModernApiCapabilitiesResolver.fromXposed(xposed).applyStableHookId<HookBuilder>(
                xposed.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE),
                HOOK_ID_DISPLAY_GET_DISPLAY_INFO
            )
                .intercept(Hooker { chain: XposedInterface.Chain? ->
                    val result = chain!!.proceed()
                    val displayInfo = chain.getArg(0)
                    val displayId = (chain.thisObject as? Display)?.displayId
                    applyDisplayInfo(displayInfo, "getDisplayInfo", displayId)
                    result
                })
        } catch (ignored: ReflectiveOperationException) {
            DpisLog.i("Display getDisplayInfo hook skipped")
        }
    }

    private fun handleAppProcessDisplayMetrics(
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
    @JvmStatic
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
        compatDisplayRoute?.takeIf { it.packageName == packageName }?.let { return it }
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName) ?: return null
        val decision = snapshot.viewport
        if (decision.owner != RuntimeOwner.APP_PROCESS ||
            decision.mode != ViewportApplyMode.COMPAT || !decision.targetSpec.isEnabled
        ) return null
        return AppProcessDensityProjection.ViewportRouteContext(
            packageName,
            snapshot.generation,
            decision.owner,
            decision.mode,
            decision.targetSpec,
        )
    }

    private fun settledDisplayDensity(
        route: AppProcessDensityProjection.ViewportRouteContext,
    ): Int? = AppProcessDensityProjection.settledDisplayDensityFor(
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

    @JvmStatic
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

    @JvmStatic
    fun applyCompatDisplayInfoDensityForTest(
        displayInfo: Any?,
        target: VirtualDisplayOverride.Result?,
        displayId: Int?,
    ): Boolean = displayInfo != null && target != null &&
        applyCompatDisplayInfoDensity(displayInfo, target.densityDpi, displayId)

    @JvmStatic
    fun applyDisplayMetrics(metrics: DisplayMetrics?, sourceTag: String) {
        if (metrics == null) {
            return
        }
        val perfettoSection = beginPerfettoRouteSection()
        try {
        val routeName = "display_metrics_override"
        val currentPackageName = resolveCurrentPackageName()
        recordViewportProbeAtMostEvery(
            routeName,
            ("source=" + sourceTag
                    + ", " + RuntimeDiagnosticLogFingerprint.field()
                    + ", callback=Display." + sourceTag)
        )
        if (!shouldApplyOverrideForPackage(targetPackageName, currentPackageName)) {
            recordViewportSkipAtMostEvery(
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
                routeName,
                "source=$sourceTag, reason=system_server_owns_relative_viewport",
            )
            return
        }
        var override = resolvePackageScopedOverride(
            effectivePackageName, effectiveStore
        )
        if (override == null) {
            override = derivePackageScopedOverride(effectivePackageName, effectiveStore, metrics)
        }
        if (override == null) {
            recordViewportSkipAtMostEvery(
                routeName,
                "source=" + sourceTag + ", reason=no_package_scoped_override"
            )
            return
        }
        val originalDensityDpi = metrics.densityDpi
        val originalDensity = metrics.density
        val originalScaledDensity = metrics.scaledDensity
        val originalWidthPixels = metrics.widthPixels
        val originalHeightPixels = metrics.heightPixels
        if (override.densityDpi > 0 && override.widthPx > 0 && override.heightPx > 0) {
            val targetSpec = effectiveStore!!.getTargetViewportSpec(effectivePackageName!!)
            if (targetSpec.isEnabled) {
                RUNTIME_FALLBACK_OVERRIDES.put(
                    effectivePackageName,
                    RuntimeFallbackOverride(targetSpec, override)
                )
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

    private fun beginPerfettoRouteSection(): Boolean {
        if (!RuntimeTransport.isCaptureAdvertised()) {
            return false
        }
        val sample = perfettoRouteSamples.incrementAndGet()
        if (sample > PERFETTO_ROUTE_WARMUP_SAMPLES &&
            sample % PERFETTO_ROUTE_SAMPLE_STRIDE != 0
        ) {
            return false
        }
        Trace.beginSection("DPIS.DisplayMetrics.slow")
        return true
    }

    @JvmStatic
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
            routeName,
            ("source=" + sourceTag
                    + ", " + RuntimeDiagnosticLogFingerprint.field()
                    + ", callback=Display." + sourceTag)
        )
        if (!shouldApplyOverrideForPackage(targetPackageName, currentPackageName)) {
            recordViewportSkipAtMostEvery(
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

    @JvmStatic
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
            routeName,
            ("source=" + sourceTag
                    + ", " + RuntimeDiagnosticLogFingerprint.field()
                    + ", callback=Display." + sourceTag)
        )
        if (!shouldApplyOverrideForPackage(targetPackageName, currentPackageName)) {
            recordViewportSkipAtMostEvery(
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

    @JvmStatic
    @JvmOverloads
    fun shouldApplyOverrideForPackage(
        packageName: String?,
        currentPackageName: String? = resolveCurrentPackageName()
    ): Boolean {
        if (packageName == null || packageName.isBlank()) {
            return false
        }
        if (currentPackageName == null || currentPackageName.isBlank()) {
            return false
        }
        return packageName == currentPackageName
    }

    @JvmStatic
    fun resolvePackageScopedOverrideForTest(
        packageName: String?,
        store: DpisConfigStore?
    ): VirtualDisplayOverride.Result? {
        return resolvePackageScopedOverride(packageName, store)
    }

    private fun derivePackageScopedOverride(
        packageName: String?, store: DpisConfigStore?, metrics: DisplayMetrics?
    ): VirtualDisplayOverride.Result? {
        if (packageName == null || store == null || metrics == null || metrics.widthPixels <= 0 || metrics.heightPixels <= 0 || metrics.densityDpi <= 0) {
            return null
        }
        var targetSpec = ViewportPropertyBridge.readTargetSpec(packageName)
        if (!targetSpec.isEnabled) {
            targetSpec = store.getTargetViewportSpec(packageName)
        }
        if (!targetSpec.isEnabled) {
            return null
        }
        if (targetSpec.isRelativeScale) {
            val current = VirtualDisplayState.get()
            if (current != null &&
                ((current.widthPx == metrics.widthPixels && current.heightPx == metrics.heightPixels) ||
                        (current.densityDpi > 0 && current.densityDpi == metrics.densityDpi))
            ) {
                // Display callbacks can arrive after Resources has already
                // published the target. Re-deriving from the target density
                // compounds the ratio and shrinks the apparent viewport.
                return current
            }
        }
        val sourceSmallestDp = max(
            1, Math.round(
                min(
                    metrics.widthPixels, metrics.heightPixels
                ) * 160f / metrics.densityDpi
            )
        )
        val targetSmallestDp = if (targetSpec.isAbsoluteDp)
            targetSpec.absoluteWidthDp()
        else max(
            1, Math.round(
                sourceSmallestDp
                        * targetSpec.scaleMilliPercent() / 100000f
            )
        )
        val targetDensityDpi = max(
            1, Math.round(
                min(metrics.widthPixels, metrics.heightPixels) * 160f / targetSmallestDp
            )
        )
        return VirtualDisplayOverride.Result(
            max(1, Math.round(metrics.widthPixels * 160f / targetDensityDpi)),
            max(1, Math.round(metrics.heightPixels * 160f / targetDensityDpi)),
            targetSmallestDp, targetDensityDpi,
            metrics.widthPixels, metrics.heightPixels
        )
    }

    private fun resolvePackageScopedOverride(
        packageName: String?,
        store: DpisConfigStore?
    ): VirtualDisplayOverride.Result? {
        if (packageName == null || packageName.isBlank() || store == null) {
            return null
        }
        val targetSpec = store.getTargetViewportSpec(packageName)
        if (!targetSpec.isEnabled) {
            return null
        }
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            targetSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        val markerRecord = marker.record
        val currentResult = VirtualDisplayState.get()
        if (marker.hit
            && markerRecord != null
            && markerRecord.resultWidthDp > 0
            && markerRecord.resultHeightDp > 0
            && markerRecord.resultSmallestWidthDp > 0
            && markerRecord.resultDensityDpi > 0
            && currentResult != null
            && currentResult.widthPx > 0
            && currentResult.heightPx > 0
        ) {
            return VirtualDisplayOverride.Result(
                markerRecord.resultWidthDp,
                markerRecord.resultHeightDp,
                markerRecord.resultSmallestWidthDp,
                markerRecord.resultDensityDpi,
                currentResult.widthPx,
                currentResult.heightPx,
            )
        }
        val record =
            VirtualDisplayState.findDisplayRecordForTarget(packageName, targetSpec)
        return if (record != null) record.virtualDisplayResult else null
    }

    private fun resolveCachedFallback(
        packageName: String?,
        store: DpisConfigStore?
    ): VirtualDisplayOverride.Result? {
        if (packageName == null || store == null) {
            if (packageName != null) {
                RUNTIME_FALLBACK_OVERRIDES.remove(packageName)
            }
            return null
        }
        val targetSpec = store.getTargetViewportSpec(packageName)
        val cached = RUNTIME_FALLBACK_OVERRIDES.get(packageName)
        if (!targetSpec.isEnabled || cached == null || targetSpec != cached.targetSpec) {
            RUNTIME_FALLBACK_OVERRIDES.remove(packageName)
            return null
        }
        return cached.result
    }

    /** Explicit compat, and auto with the system hook off, leave Display unchanged. */
    private fun currentPackageUsesCompatViewport(): Boolean {
        val store = targetStore ?: return false
        val packageName = targetPackageName ?: return false
        val effectivePackageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(
            store, packageName,
        )
        val effectiveStore = WebApkRuntimeOwnerBridge.resolveEffectiveStore(
            store, effectivePackageName,
        ) ?: return false
        if (effectivePackageName.isNullOrBlank()) {
            return false
        }
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(effectivePackageName)
        snapshot?.viewport?.let { decision ->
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

    private fun logIfChanged(key: String, message: String): Boolean {
        val previous = LAST_MESSAGES.put(key, message)
        if (message != previous) {
            DpisLog.i(message)
            return true
        }
        return false
    }

    @JvmStatic
    fun resetHotPathSamplerForTest() {
        HOTPATH_SAMPLER.resetForTest()
    }

    private fun recordViewportProbeAtMostEvery(routeName: String?, detail: String?) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("probe", routeName ?: "", detail ?: ""),
        ) { detail ?: "" }
        if (sample.emit) {
            val sampledDetail = sample.detail
            DpisLog.i(
                ("DPIS_VIEWPORT Display callback: package=" + safeValue(targetPackageName)
                        + ", route=" + routeName
                        + ", " + sampledDetail)
            )
            RuntimeHotPathEvents.probe(
                targetPackageName,
                "viewport",
                routeName,
                sampledDetail
            )
        }
    }

    private fun recordViewportSkipAtMostEvery(routeName: String?, detail: String?) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", routeName ?: "", detail ?: ""),
        ) { detail ?: "" }
        if (sample.emit) {
            val sampledDetail = sample.detail
            DpisLog.i(
                ("DPIS_VIEWPORT Display skip: package=" + safeValue(targetPackageName)
                        + ", route=" + routeName
                        + ", " + sampledDetail)
            )
            RuntimeHotPathEvents.skipped(
                targetPackageName,
                "viewport",
                routeName,
                sampledDetail
            )
        }
    }

    private fun safeValue(value: String?): String {
        return if (value == null || value.isBlank()) "unknown" else value
    }

    private fun resolveCurrentPackageName(): String? {
        try {
            var method = currentPackageNameMethod
            if (method == null) {
                if (currentPackageNameUnavailable) {
                    return null
                }
                synchronized(DisplayHookInstaller::class.java) {
                    method = currentPackageNameMethod
                    if (method == null && !currentPackageNameUnavailable) {
                        method = Class.forName("android.app.ActivityThread")
                            .getDeclaredMethod("currentPackageName")
                        currentPackageNameMethod = method
                    }
                }
            }
            if (method == null) {
                return null
            }
            val value = method.invoke(null)
            return if (value is String) value else null
        } catch (ignored: Throwable) {
            currentPackageNameUnavailable = true
            return null
        }
    }

    private class RuntimeFallbackOverride(
        val targetSpec: ViewportTargetSpec?,
        val result: VirtualDisplayOverride.Result?
    )
}
