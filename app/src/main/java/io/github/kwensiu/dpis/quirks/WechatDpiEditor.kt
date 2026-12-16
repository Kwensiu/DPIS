package io.github.kwensiu.dpis.quirks

import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.config.DpisConfigStore

/** Persists WeChat DPI as part of an editor save. */
object WechatDpiEditor {
    @JvmStatic
    fun isInputValid(rawValue: String?): Boolean = WechatDpiConfig.isInputValid(rawValue)

    @JvmStatic
    fun save(
        rawValue: String?,
        packageName: String?,
        store: DpisConfigStore?,
    ): Boolean {
        if (!WechatDpiConfig.appliesTo(packageName)) return true
        if (store == null || !isInputValid(rawValue)) return false
        return store.setWechatDpi(packageName, WechatDpiConfig.parseOrNull(rawValue))
    }

    @JvmStatic
    fun applyAfterPersist(
        result: AppConfigSaveHandler.Result,
        rawValue: String?,
        packageName: String?,
        store: DpisConfigStore?,
    ): AppConfigSaveHandler.Result {
        if (!result.success) return result
        if (save(rawValue, packageName, store)) return result
        return AppConfigSaveHandler.Result.failure(
            if (isInputValid(rawValue)) {
                R.string.system_settings_save_failed
            } else {
                R.string.status_save_invalid
            },
        )
    }
}
