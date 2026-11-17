package com.dpis.module.runtime.display


import android.graphics.Point
import android.os.Trace
import android.util.DisplayMetrics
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
    @Volatile
    private var installedPid = -1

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
                val projectionApplied = applyAppProcessDensityProjection(metrics)
                /**
                 * The projection runs first; the legacy route fills in whatever it did
                 * not settle.
                 *
                 * `AppProcessDensityProjection` now applies for every owner, so a declined
                 * result means this process has no settled target rather than "another
                 * writer owns it". Leaving the legacy route reachable in that case keeps
                 * `Display.getMetrics` consistent with `Resources.getDisplayMetrics`
                 * instead of returning the physical density to one caller and the
                 * projection to another.
                 */
                if (!projectionApplied) {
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
                    applyDisplayInfo(displayInfo, "getDisplayInfo")
                    result
                })
        } catch (ignored: ReflectiveOperationException) {
            DpisLog.i("Display getDisplayInfo hook skipped")
        }
    }

    private fun applyAppProcessDensityProjection(metrics: DisplayMetrics?): Boolean {
        if (metrics == null) return false
        val packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(
            targetStore, targetPackageName,
        )
        val store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(targetStore, packageName)
        return AppProcessDensityProjection.applyMetrics(metrics, packageName, store)
    }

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
    fun applyDisplayInfo(displayInfo: Any?, sourceTag: String) {
        if (displayInfo == null) {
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
