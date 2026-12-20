package io.github.kwensiu.dpis.runtime.legacy

import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.wechat.WechatDpiHooks
import com.highcapable.yukihookapi.hook.param.PackageParam

internal object WechatDpiRoute {
    fun handleLoadPackage(registration: Xposed82HookRegistration, param: PackageParam?): Boolean {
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
                val hookInstalled = WechatDpiHooks.install(registration, param)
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
