package io.github.kwensiu.dpis.viewport.platform.display

import android.graphics.Point
import android.graphics.Rect
import android.util.DisplayMetrics
import android.view.Display
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.legacy.Xposed82HookRegistration
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.debug
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.error
import io.github.kwensiu.dpis.runtime.window.WindowFrameOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

internal class DisplayHooks(private val registration: Xposed82HookRegistration) {
    private var targetPackageName: String? = null

    companion object {
        private val DISPLAY_INSTALLED = AtomicBoolean(false)
        private val WINDOW_METRICS_INSTALLED = AtomicBoolean(false)
    }

    fun installDisplayHooks(packageName: String?, store: DpisConfigStore?) {
        targetPackageName = packageName
        DisplayHookInstaller.setTargetPackageNameForLegacy(packageName)
        DisplayHookInstaller.setTargetStoreForLegacy(store)
        if (!DISPLAY_INSTALLED.compareAndSet(
                false,
                true
            )
        ) {
            return
        }
        try {
            val bootClassLoader: ClassLoader? = ClassLoader.getSystemClassLoader()
            val displayClass: Class<*> =
                Class.forName("android.view.Display", false, bootClassLoader)
            hookDisplayMetricsMethod(
                displayClass,
                "getMetrics"
            )
            hookDisplayMetricsMethod(
                displayClass,
                "getRealMetrics"
            )
            hookDisplayPointMethod(
                displayClass,
                "getSize"
            )
            hookDisplayPointMethod(
                displayClass,
                "getRealSize"
            )
            hookDisplayInfoMethod(
                displayClass,
                bootClassLoader
            )
            debug("legacy Display hooks installed for " + packageName)
        } catch (throwable: Throwable) {
            DISPLAY_INSTALLED.set(false)
            error(
                ("legacy Display hooks failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    @Throws(ReflectiveOperationException::class)
    private fun hookDisplayMetricsMethod(displayClass: Class<*>, methodName: String) {
        val method: Method? =
            displayClass.getDeclaredMethod(methodName, DisplayMetrics::class.java)
        registration.hook(
            method,
            after = { param ->
                val metrics = param.args[0] as DisplayMetrics?
                if (!DisplayHookInstaller.applyCompatDisplayMetricsForLegacy(
                        metrics,
                        param.thisObject,
                    )
                ) {
                    DisplayHookInstaller.applyDisplayMetrics(
                        metrics,
                        methodName,
                    )
                }
            },
        )
    }

    @Throws(ReflectiveOperationException::class)
    private fun hookDisplayPointMethod(displayClass: Class<*>, methodName: String) {
        val method: Method? = displayClass.getDeclaredMethod(methodName, Point::class.java)
        registration.hook(
            method,
            after = { param ->
                DisplayHookInstaller.applyPoint(param.args[0] as Point?, methodName)
            },
        )
    }

    // DisplayInfo is an internal parameter type for the exact framework method hooked on legacy releases.
    @Suppress("PrivateApi")
    private fun hookDisplayInfoMethod(displayClass: Class<*>, bootClassLoader: ClassLoader?) {
        try {
            val displayInfoClass: Class<*>? =
                Class.forName("android.view.DisplayInfo", false, bootClassLoader)
            val method: Method? =
                displayClass.getDeclaredMethod("getDisplayInfo", displayInfoClass)
            registration.hook(
                method,
                after = { param ->
                    val displayId = (param.thisObject as? Display)?.displayId
                    DisplayHookInstaller.applyDisplayInfo(
                        param.args[0],
                        "getDisplayInfo",
                        displayId,
                    )
                },
            )
        } catch (ignored: Throwable) {
            debug("legacy Display getDisplayInfo hook skipped")
        }
    }

    fun installWindowMetricsHook() {
        if (!WINDOW_METRICS_INSTALLED.compareAndSet(
                false,
                true
            )
        ) {
            return
        }
        try {
            val bootClassLoader: ClassLoader? = ClassLoader.getSystemClassLoader()
            val windowMetricsClass: Class<*> = Class.forName(
                "android.view.WindowMetrics", false, bootClassLoader
            )
            val method: Method? = windowMetricsClass.getDeclaredMethod("getBounds")
            registration.hook(
                method,
                after = after@{ param ->
                    val result: Any? = param.result
                    if (result !is Rect || !WindowFrameOverride.isEnabled()) {
                        return@after
                    }
                    val packageName = targetPackageName ?: return@after
                    val snapshot =
                        ProcessRuntimeSnapshotRegistry.forPackage(packageName) ?: return@after
                    val override: VirtualDisplayOverride.Result? =
                        VirtualDisplayState.findDisplayRecordForTarget(
                            packageName,
                            snapshot.viewport.targetSpec,
                            true,
                            snapshot.generation,
                        )?.virtualDisplayResult
                    if (override == null) {
                        return@after
                    }
                    val newRect: Rect = Rect(
                        result.left, result.top,
                        result.left + override.widthPx, result.top + override.heightPx
                    )
                    param.result = newRect
                },
            )
            debug("legacy WindowMetrics hook installed")
        } catch (throwable: Throwable) {
            WINDOW_METRICS_INSTALLED.set(false)
            error(
                ("legacy WindowMetrics hook failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }
}
