package io.github.kwensiu.dpis.viewport.platform.display

import android.annotation.SuppressLint
import android.graphics.Point
import android.util.DisplayMetrics
import android.view.Display
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.ProcessScopedInstallGate
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilitiesResolver
import io.github.kwensiu.dpis.runtime.probe.DebugPackageOverride
import io.github.kwensiu.dpis.runtime.probe.RuntimeDiagnosticLogFingerprint
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportProjection.handleAppProcessDisplayMetrics
import kotlin.concurrent.Volatile

object DisplayHookInstaller {
    private const val PROP_DISABLE_COMPAT_DISPLAY_DENSITY_PACKAGE =
        "debug.dpis.compat_display_density_off_package"

    @Volatile
    private var installedPid = -1
    private const val HOOK_ID_DISPLAY_GET_METRICS = "display_get_metrics"
    private const val HOOK_ID_DISPLAY_GET_REAL_METRICS = "display_get_real_metrics"
    private const val HOOK_ID_DISPLAY_GET_DISPLAY_INFO = "display_get_display_info"
    private const val HOOK_ID_DISPLAY_GET_SIZE = "display_get_size"
    private const val HOOK_ID_DISPLAY_GET_REAL_SIZE = "display_get_real_size"

    @JvmStatic
    fun resetForHotReload() {
        installedPid = -1
        DisplayViewportProjection.configure(null, null, null, false)
        DisplayViewportFallback.resetForHotReload()
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    @JvmOverloads
    fun install(
        xposed: HookBackend,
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
            DisplayViewportProjection.configure(
                packageName,
                store,
                AppProcessDensityProjection.freezeRoute(store, packageName, policy),
                false,
            )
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
        xposed: HookBackend,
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
            val densityWriteDisabled = DebugPackageOverride.matches(
                PROP_DISABLE_COMPAT_DISPLAY_DENSITY_PACKAGE, packageName,
            )
            DisplayViewportProjection.configure(packageName, store, route, densityWriteDisabled)
            val bootClassLoader = ClassLoader.getSystemClassLoader()
            val displayClass = Class.forName("android.view.Display", false, bootClassLoader)
            hookDisplayMetricsMethod(xposed, displayClass, "getMetrics")
            hookDisplayMetricsMethod(xposed, displayClass, "getRealMetrics")
            hookDisplayInfoMethod(xposed, displayClass, bootClassLoader)
            installedPid = ProcessScopedInstallGate.currentPid()
            DpisLog.i(
                "Display compat density hook ready: package=$packageName, " +
                        "densityWriteDisabled=$densityWriteDisabled",
            )
        }
    }

    @JvmStatic
    fun setTargetPackageNameForLegacy(packageName: String?) {
        DisplayViewportProjection.setTargetPackageName(packageName)
    }

    @JvmStatic
    fun setTargetStoreForLegacy(store: DpisConfigStore?) {
        DisplayViewportProjection.setTargetStore(store)
    }

    @Throws(ReflectiveOperationException::class)
    private fun hookDisplayMetricsMethod(
        xposed: HookBackend, displayClass: Class<*>,
        methodName: String
    ) {
        val method = displayClass.getDeclaredMethod(methodName, DisplayMetrics::class.java)
        var hookBuilder =
            xposed.hook(method).setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
        if ("getMetrics" == methodName) {
            hookBuilder = HookCapabilitiesResolver.fromBackend(xposed)
                .applyStableHookId<HookBuilder>(hookBuilder, HOOK_ID_DISPLAY_GET_METRICS)
        } else if ("getRealMetrics" == methodName) {
            hookBuilder = HookCapabilitiesResolver.fromBackend(xposed)
                .applyStableHookId<HookBuilder>(hookBuilder, HOOK_ID_DISPLAY_GET_REAL_METRICS)
        }
        hookBuilder
            .intercept(Hooker { chain: HookBackend.Chain ->
                val result = chain.proceed()
                val metrics = chain.getArg(0) as DisplayMetrics?
                val cachedSettledDensity =
                    io.github.kwensiu.dpis.viewport.state.SettledResourceState.cachedDisplayDensityDpi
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
                if (!projectionApplied && !DisplayViewportProjection.hasFrozenCompatRoute()) {
                    applyDisplayMetrics(metrics, methodName)
                }
                result
            })
    }

    @Throws(ReflectiveOperationException::class)
    private fun hookPointMethod(
        xposed: HookBackend, displayClass: Class<*>,
        methodName: String
    ) {
        val method = displayClass.getDeclaredMethod(methodName, Point::class.java)
        var hookBuilder =
            xposed.hook(method).setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
        if ("getSize" == methodName) {
            hookBuilder = HookCapabilitiesResolver.fromBackend(xposed)
                .applyStableHookId<HookBuilder>(hookBuilder, HOOK_ID_DISPLAY_GET_SIZE)
        } else if ("getRealSize" == methodName) {
            hookBuilder = HookCapabilitiesResolver.fromBackend(xposed)
                .applyStableHookId<HookBuilder>(hookBuilder, HOOK_ID_DISPLAY_GET_REAL_SIZE)
        }
        hookBuilder
            .intercept(Hooker { chain: HookBackend.Chain ->
                val result = chain.proceed()
                val point = chain.getArg(0) as Point?
                applyPoint(point, methodName)
                result
            })
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun hookDisplayInfoMethod(
        xposed: HookBackend,
        displayClass: Class<*>,
        bootClassLoader: ClassLoader?
    ) {
        try {
            val displayInfoClass = Class.forName("android.view.DisplayInfo", false, bootClassLoader)
            val method = displayClass.getDeclaredMethod("getDisplayInfo", displayInfoClass)
            // Stable id lets API 102 replace the same display info hook during hot reload.
            HookCapabilitiesResolver.fromBackend(xposed).applyStableHookId<HookBuilder>(
                xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_DISPLAY_GET_DISPLAY_INFO
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    val result = chain.proceed()
                    val displayInfo = chain.getArg(0)
                    val displayId = (chain.thisObject as? Display)?.displayId
                    applyDisplayInfo(displayInfo, "getDisplayInfo", displayId)
                    result
                })
        } catch (ignored: ReflectiveOperationException) {
            DpisLog.i("Display getDisplayInfo hook skipped")
        }
    }

    @JvmStatic
    fun applyCompatDisplayMetricsForLegacy(metrics: DisplayMetrics?, display: Any?): Boolean =
        DisplayViewportProjection.applyCompatDisplayMetricsForLegacy(metrics, display)

    @JvmStatic
    fun applyCompatDisplayDensityForTest(
        metrics: DisplayMetrics?,
        target: VirtualDisplayOverride.Result?,
        displayId: Int?,
    ): Boolean =
        DisplayViewportProjection.applyCompatDisplayDensityForTest(metrics, target, displayId)

    @JvmStatic
    fun applyCompatDisplayInfoDensityForTest(
        displayInfo: Any?,
        target: VirtualDisplayOverride.Result?,
        displayId: Int?,
    ): Boolean = DisplayViewportProjection.applyCompatDisplayInfoDensityForTest(
        displayInfo,
        target,
        displayId
    )

    @JvmStatic
    fun applyDisplayMetrics(metrics: DisplayMetrics?, sourceTag: String) =
        DisplayViewportProjection.applyDisplayMetrics(metrics, sourceTag)

    @JvmStatic
    fun applyPoint(point: Point?, sourceTag: String) =
        DisplayViewportProjection.applyPoint(point, sourceTag)

    @JvmStatic
    fun applyDisplayInfo(displayInfo: Any?, sourceTag: String, displayId: Int? = null) =
        DisplayViewportProjection.applyDisplayInfo(displayInfo, sourceTag, displayId)

    @JvmStatic
    fun shouldApplyOverrideForPackage(
        packageName: String?,
        currentPackageName: String? = DisplayViewportFallback.resolveCurrentPackageName(),
    ): Boolean =
        DisplayViewportFallback.shouldApplyOverrideForPackage(packageName, currentPackageName)

    @JvmStatic
    fun resolvePackageScopedOverrideForTest(
        packageName: String?,
        store: DpisConfigStore?,
    ): VirtualDisplayOverride.Result? =
        DisplayViewportFallback.resolvePackageScopedOverrideForTest(packageName, store)

    @JvmStatic
    fun resetHotPathSamplerForTest() = DisplayHookDiagnostics.resetHotPathSamplerForTest()

}
