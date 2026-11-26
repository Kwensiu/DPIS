package com.dpis.module.runtime.legacy

import com.dpis.module.appconfig.WechatDpiConfig
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.wechat.LegacyWechatDpiHooks
import com.highcapable.yukihookapi.hook.param.PackageParam

internal object LegacyAppRoutes {
    fun handleLoadPackage(registration: LegacyHookRegistration, param: PackageParam?): Boolean {
        if (param == null || !WechatDpiConfig.appliesTo(param.packageName)) {
            return false
        }
        if (WechatDpiConfig.appliesTo(param.processName)) {
            DpisLog.i(
                "legacy WeChat DPI route enter: package=${param.packageName}, " +
                        "process=${param.processName}",
            )
            RuntimeHotPathEvents.event(
                param.packageName,
                "wechat_dpi",
                "legacy_load_package",
                "route_callback_entered",
                "process=${param.processName}",
            )
            try {
                val hookInstalled = LegacyWechatDpiHooks.install(registration, param)
                DpisLog.i(
                    "legacy WeChat DPI route registration requested: package=${param.packageName}, " +
                            "process=${param.processName}, hookInstalled=$hookInstalled",
                )
                if (hookInstalled) {
                    RuntimeHotPathEvents.event(
                        param.packageName,
                        "wechat_dpi",
                        "legacy_load_package",
                        "mutation_candidate",
                        "installAttempted=true, process=${param.processName}",
                    )
                }
            } catch (throwable: Throwable) {
                DpisLog.e(
                    "legacy WeChat DPI route install failed: package=${param.packageName}, " +
                            "process=${param.processName}, ${throwable.javaClass.name}: " +
                            throwable.message,
                    throwable,
                )
                RuntimeHotPathEvents.event(
                    param.packageName,
                    "wechat_dpi",
                    "legacy_load_package",
                    "skipped",
                    "installFailed=true, process=${param.processName}, " +
                            "error=${throwable.javaClass.simpleName}",
                )
            }
        }
        DpisLog.i(
            "legacy app-specific route evaluated with generic hooks: " +
                    "package=${WechatDpiConfig.PACKAGE_NAME}, process=${param.processName}",
        )
        return false
    }
}
