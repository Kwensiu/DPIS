package com.dpis.module

import com.dpis.module.runtime.hooks.HookBackend
import android.content.pm.ApplicationInfo
import com.dpis.module.wechat.WechatDpiRouteCoordinator
import io.github.libxposed.api.XposedModuleInterface

/**
 * Dispatches modern lifecycle callbacks to package-specific route owners.
 * Package-specific hooks belong to their own package so this class stays a
 * stable extension point instead of accumulating application implementations.
 */
object ModernAppSpecificRouteInstaller {
    @JvmStatic
    fun handleModuleLoaded(xposed: HookBackend?, processName: String?) {
        WechatDpiRouteCoordinator.handleModuleLoaded(xposed, processName)
    }

    @JvmStatic
    fun handlePackageReady(
        xposed: HookBackend?,
        param: XposedModuleInterface.PackageReadyParam?,
        processName: String?,
    ) = WechatDpiRouteCoordinator.handlePackageReady(xposed, param, processName)

    @JvmStatic
    fun handlePackageReadyReplay(
        xposed: HookBackend?,
        packageName: String?,
        classLoader: ClassLoader?,
        applicationInfo: ApplicationInfo?,
        processName: String?,
    ) {
        WechatDpiRouteCoordinator.handlePackageReadyReplay(
            xposed,
            packageName,
            classLoader,
            applicationInfo,
            processName,
        )
    }

}
