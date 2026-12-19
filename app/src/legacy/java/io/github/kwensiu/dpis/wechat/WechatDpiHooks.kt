package io.github.kwensiu.dpis.wechat

import android.annotation.SuppressLint
import android.app.AndroidAppHelper
import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.quirks.WechatDpiMethodLocator
import io.github.kwensiu.dpis.quirks.WechatDpiPropertyBridge
import io.github.kwensiu.dpis.quirks.WechatDpiRoutePolicy
import io.github.kwensiu.dpis.quirks.WechatDpiRuntime
import io.github.kwensiu.dpis.runtime.legacy.Xposed82HookRegistration
import com.highcapable.yukihookapi.hook.param.PackageParam
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

internal object WechatDpiHooks {
    private val hookInstalled = AtomicBoolean(false)
    private val callbackLogged = AtomicBoolean(false)
    private val mutationLogged = AtomicBoolean(false)

    fun install(registration: Xposed82HookRegistration, loadPackage: PackageParam): Boolean {
        val classLoader = loadPackage.hostClassLoader
        if (classLoader == null) {
            RuntimeHotPathEvents.event(
                WechatDpiConfig.PACKAGE_NAME,
                "wechat_dpi",
                "displaymetrics",
                "skipped",
                "reason=missing_class_loader",
            )
            return false
        }
        if (!hookInstalled.compareAndSet(false, true)) return true
        if (!installRoute(registration, classLoader, loadPackage)) {
            hookInstalled.set(false)
            return false
        }
        return true
    }

    private fun installRoute(
        registration: Xposed82HookRegistration,
        classLoader: ClassLoader,
        loadPackage: PackageParam
    ): Boolean {
        val dedicatedDpiConfigured =
            WechatDpiRoutePolicy.targetDpi(
                loadPackage.packageName,
                loadPackage.appInfo.uid.div(100000),
            ) != null
        val viewportDensityOwner =
            WechatDpiRoutePolicy.viewportDensityOwner(loadPackage.packageName)
        if (!dedicatedDpiConfigured || viewportDensityOwner) {
            RuntimeHotPathEvents.event(
                WechatDpiConfig.PACKAGE_NAME, "wechat_dpi", "displaymetrics", "skipped",
                "reason=" + if (viewportDensityOwner) {
                    "viewport_density_owner"
                } else {
                    "no_density_target"
                },
            )
            return false
        }
        val versionCode = resolveWechatVersionCode(loadPackage)
        val result = WechatDpiMethodLocator.locate(classLoader, loadPackage.appInfo, versionCode)
        if (result.methods.isEmpty()) {
            DpisLog.i("legacy WeChat DPI hook skipped: locator=${result.source.logName}, versionCode=$versionCode, reason=${result.failure}")
            RuntimeHotPathEvents.event(
                WechatDpiConfig.PACKAGE_NAME, "wechat_dpi", "displaymetrics", "skipped",
                "locator=${result.source.logName}, versionCode=$versionCode, reason=${result.failure}",
            )
            return false
        }
        return installWechatDpiHook(
            registration,
            result,
            versionCode,
            loadPackage.appInfo.uid.div(100000)
        )
    }

    private fun installWechatDpiHook(
        registration: Xposed82HookRegistration,
        locatorResult: WechatDpiMethodLocator.Result,
        versionCode: Long,
        userId: Int,
    ): Boolean {
        val methods = locatorResult.methods
        if (methods.isEmpty()) return false
        var installed = 0
        try {
            methods.forEach { metricsMethod ->
                metricsMethod.isAccessible = true
                registration.hook(
                    metricsMethod,
                    after = after@{ param ->
                        if (callbackLogged.compareAndSet(false, true)) {
                            RuntimeHotPathEvents.event(
                                WechatDpiConfig.PACKAGE_NAME,
                                "wechat_dpi",
                                "displaymetrics",
                                "route_callback_entered",
                                "method=${methodName(metricsMethod)}, configuredDpi=${
                                    WechatDpiPropertyBridge.readDpi(
                                        WechatDpiConfig.PACKAGE_NAME,
                                        userId,
                                    )
                                }",
                            )
                        }
                        val metrics = param.result as? DisplayMetrics ?: return@after
                        applyWechatDpi(
                            metrics,
                            methodName(metricsMethod),
                            userId
                        )?.let { param.result = it }
                    },
                )
                installed++
            }
            DpisLog.i("legacy WeChat DPI hook installed: ${methodNames(methods)}, installed=$installed, locator=${locatorResult.source.logName}, versionCode=$versionCode")
            RuntimeHotPathEvents.event(
                WechatDpiConfig.PACKAGE_NAME, "wechat_dpi", "displaymetrics", "hook_installed",
                "installed=$installed, locator=${locatorResult.source.logName}, versionCode=$versionCode",
            )
            return installed > 0
        } catch (throwable: Throwable) {
            DpisLog.e(
                "legacy WeChat DPI hook failed: ${methodNames(methods)}, versionCode=$versionCode, ${throwable.javaClass.name}: ${throwable.message}",
                throwable
            )
            RuntimeHotPathEvents.event(
                WechatDpiConfig.PACKAGE_NAME, "wechat_dpi", "displaymetrics", "skipped",
                "hookFailed=true, versionCode=$versionCode, error=${throwable.javaClass.simpleName}",
            )
            return false
        }
    }

    private fun methodNames(methods: List<Method>): String =
        methods.joinToString("|") { methodName(it) }

    private fun methodName(method: Method): String = "${method.declaringClass.name}#${method.name}"

    @Suppress("DEPRECATION") // Diagnostics report the legacy scaledDensity field projected for WeChat.
    private fun applyWechatDpi(
        metrics: DisplayMetrics,
        methodName: String,
        userId: Int,
    ): DisplayMetrics? {
        val dpi = WechatDpiRoutePolicy.targetDpi(
            WechatDpiConfig.PACKAGE_NAME,
            userId,
        ) ?: return null
        val detached = WechatDpiRuntime.detached(metrics, dpi) ?: return null
        if (mutationLogged.compareAndSet(false, true)) {
            DpisLog.i("legacy WeChat DPI applied: method=$methodName, targetDpi=$dpi, densityDpi ${metrics.densityDpi} -> ${detached.densityDpi}, density ${metrics.density} -> ${detached.density}, scaledDensity ${metrics.scaledDensity} -> ${detached.scaledDensity}")
            RuntimeHotPathEvents.event(
                WechatDpiConfig.PACKAGE_NAME, "wechat_dpi", "displaymetrics", "mutation_applied",
                "method=$methodName, targetDpi=$dpi, densityDpi=${metrics.densityDpi}->${detached.densityDpi}, density=${metrics.density}->${detached.density}, scaledDensity=${metrics.scaledDensity}->${detached.scaledDensity}",
            )
        }
        return detached
    }

    private fun resolveWechatVersionCode(loadPackage: PackageParam): Long =
        resolveWechatVersionCode(loadPackage.appInfo)
            .takeIf { it > 0L }
            ?: resolveWechatVersionCode(AndroidAppHelper.currentApplication())
                .takeIf { it > 0L }
            ?: resolveWechatVersionCode(resolveSystemContext())

    private fun resolveWechatVersionCode(appInfo: Any?): Long = try {
        (appInfo?.javaClass?.getField("longVersionCode")?.get(appInfo) as? Long) ?: 0L
    } catch (_: Throwable) {
        0L
    }

    private fun resolveWechatVersionCode(context: Context?): Long = try {
        val packageInfo = context?.packageManager?.getPackageInfo(WechatDpiConfig.PACKAGE_NAME, 0)
        resolvePackageVersionCode(packageInfo)
    } catch (_: Throwable) {
        0L
    }

    private fun resolvePackageVersionCode(packageInfo: PackageInfo?): Long {
        packageInfo ?: return 0L
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }
    }

    // ActivityThread system-context accessors are guarded legacy fallbacks with no public system-context lookup.
    // Legacy version fallback when package metadata is unavailable; the reflective lookup is optional.
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun resolveSystemContext(): Context? = try {
        val activityThread = Class.forName("android.app.ActivityThread")
        val current =
            activityThread.getDeclaredMethod("currentActivityThread").invoke(null) ?: return null
        activityThread.getDeclaredMethod("getSystemContext").invoke(current) as? Context
    } catch (_: Throwable) {
        null
    }
}
