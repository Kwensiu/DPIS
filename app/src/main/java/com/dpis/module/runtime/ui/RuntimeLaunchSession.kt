package com.dpis.module.runtime.ui

import com.dpis.module.DpisApplication
import com.dpis.module.MainActivity
import com.dpis.module.R
import com.dpis.module.appconfig.AppConfigProcessAction
import com.dpis.module.appconfig.AppConfigSaveHandler
import com.dpis.module.applist.AppListItem
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.process.ui.ProcessActionConfirm
import com.dpis.module.process.ui.ProcessActionHandler
import com.dpis.module.quirks.WechatDpiEditor
import com.dpis.module.runtime.delivery.PackageRuntimeProperties
import com.dpis.module.runtime.delivery.RuntimeConfigDelivery
import com.dpis.module.runtime.hyperos.HyperOsNativeProxyFacade
import com.dpis.module.ui.MainComposeShellHost

/**
 * Owns post-save runtime property sync, HyperOS native-proxy mount, and
 * editor process actions.
 */
class RuntimeLaunchSession(
    private val activity: MainActivity,
    private val requestAppsLoad: () -> Unit,
    private val composeShell: () -> MainComposeShellHost?,
) {
    private val hyperOsNativeProxy = HyperOsNativeProxyFacade(
        activity,
        { activity.showToast(it) },
        { activity.runOnUiThread(it) },
    )

    fun setDpisEnabled(packageName: String?, enabled: Boolean): Boolean {
        if (!DpisApplication.isXposedConfigReady()) {
            activity.showToast(R.string.system_settings_save_failed)
            return false
        }
        val store = activity.hookConfigStore
        if (store == null || packageName == null) {
            activity.showToast(R.string.status_save_requires_init)
            return false
        }
        if (!store.setTargetDpisEnabled(packageName, enabled)) {
            activity.showToast(R.string.system_settings_save_failed)
            return false
        }
        if (enabled) {
            PackageRuntimeProperties.shared.syncWechatAsync(packageName, store)
        } else {
            PackageRuntimeProperties.shared.syncAfterPackageClearAsync(packageName, store)
        }
        activity.showToast(
            if (enabled) {
                R.string.dialog_dpis_enabled_status
            } else {
                R.string.dialog_dpis_disabled_status
            },
        )
        onRuntimeConfigSaved()
        return true
    }

    private val processActionHandler = ProcessActionHandler(
        activity,
        { packageName ->
            syncRuntimePropertiesForTargetLaunch(packageName)
        },
        ProcessActionConfirm(activity) { composeShell() },
    )

    fun finalizeAppConfigSaveWithRuntimeSync(
        saveResult: AppConfigSaveHandler.Result?,
        wechatDpiInput: String?,
        packageName: String?,
        store: DpisConfigStore?,
    ): AppConfigSaveHandler.Result {
        if (saveResult == null) {
            return AppConfigSaveHandler.Result.failure(R.string.system_settings_save_failed)
        }
        val result = WechatDpiEditor.applyAfterPersist(
            saveResult,
            wechatDpiInput,
            packageName,
            store,
        )
        if (!result.success) {
            return result
        }
        onRuntimeConfigSaved()
        PackageRuntimeProperties.shared.syncAsync(packageName, store)
        return result
    }

    fun onRuntimeConfigSaved() {
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        requestAppsLoad()
    }

    fun syncRuntimePropertiesForTargetLaunch(packageName: String?) {
        PackageRuntimeProperties.shared.sync(packageName, activity.hookConfigStore)
    }

    fun syncHyperOsNativeProxyAfterSave(item: AppListItem) {
        hyperOsNativeProxy.syncAfterSave(item, activity.hookConfigStore)
    }

    fun executeDialogProcessAction(
        item: AppListItem?,
        action: AppConfigProcessAction?,
    ) {
        if (action == null) {
            return
        }
        // Re-prepare before restart because APK updates can leave an old bind mount
        // pointing at a deleted module native library.
        hyperOsNativeProxy.runAfterOptionalRestartPrepare(
            item,
            activity.hookConfigStore,
            action == AppConfigProcessAction.RESTART,
        ) {
            executeDialogProcessActionAfterHyperOsProxyReady(item, action)
        }
    }

    private fun executeDialogProcessActionAfterHyperOsProxyReady(
        item: AppListItem?,
        action: AppConfigProcessAction,
    ) {
        val mappedAction = when (action) {
            AppConfigProcessAction.START -> ProcessActionHandler.Action.START
            AppConfigProcessAction.RESTART -> ProcessActionHandler.Action.RESTART
            AppConfigProcessAction.STOP -> ProcessActionHandler.Action.STOP
        }
        if (item != null) {
            processActionHandler.execute(item, mappedAction)
        }
    }
}
