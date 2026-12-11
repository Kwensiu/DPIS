package com.dpis.module.runtime.ui

import com.dpis.module.DpisApplication
import com.dpis.module.MainActivity
import com.dpis.module.R
import com.dpis.module.appconfig.AppConfigProcessAction
import com.dpis.module.appconfig.AppConfigSaveHandler
import com.dpis.module.applist.AppListItem
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.hookdomain.PropertySyncer
import com.dpis.module.process.ui.ProcessActionConfirm
import com.dpis.module.process.ui.ProcessActionHandler
import com.dpis.module.quirks.WechatDpiEditor
import com.dpis.module.runtime.delivery.RuntimeConfigDelivery
import com.dpis.module.runtime.font.FontRuntimePropertySyncer
import com.dpis.module.runtime.hyperos.HyperOsNativeProxyFacade
import com.dpis.module.ui.MainComposeShellHost
import com.dpis.module.viewport.ViewportPropertySyncer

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
        if (!enabled) {
            FontRuntimePropertySyncer.clearTargetAsync(
                packageName,
                store.packageConfigOwnerUserId()
            )
            PropertySyncer.clearTargetAsync(
                packageName,
                store.packageConfigOwnerUserId()
            )
            ViewportPropertySyncer.clearTargetAsync(packageName)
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

    private val pendingRuntimePropertyGenerations = HashMap<String, Long>()
    private var nextRuntimePropertyGeneration = 0L
    private val processActionHandler = ProcessActionHandler(
        activity,
        ProcessActionHandler.BeforeTargetLaunch { packageName ->
            syncPendingRuntimePropertiesForTargetLaunch(packageName)
        },
        ProcessActionConfirm(activity) { composeShell() },
        { activity.restartActionState },
    )

    fun finalizeAppConfigSaveWithRuntimeSync(
        saveResult: AppConfigSaveHandler.Result?,
        wechatDpiInput: String?,
        packageName: String?,
        dpisEnabled: Boolean,
        store: DpisConfigStore?,
    ): AppConfigSaveHandler.Result {
        if (saveResult == null) {
            return AppConfigSaveHandler.Result.failure(R.string.system_settings_save_failed)
        }
        val result = WechatDpiEditor.applyAfterPersist(
            saveResult,
            wechatDpiInput,
            packageName,
            dpisEnabled,
            store,
        )
        if (!result.success) {
            return result
        }
        onRuntimeConfigSaved()
        scheduleRuntimePropertiesForTargetLaunch(packageName)
        return result
    }

    fun onRuntimeConfigSaved() {
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        requestAppsLoad()
    }

    internal fun syncPendingRuntimePropertiesForTargetLaunch(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        val generation = synchronized(pendingRuntimePropertyGenerations) {
            pendingRuntimePropertyGenerations[packageName]
        } ?: return null
        return syncRuntimePropertiesForGeneration(packageName, generation)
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

    private fun scheduleRuntimePropertiesForTargetLaunch(packageName: String?) {
        if (packageName.isNullOrBlank()) return
        val generation: Long
        synchronized(pendingRuntimePropertyGenerations) {
            generation = ++nextRuntimePropertyGeneration
            pendingRuntimePropertyGenerations[packageName] = generation
        }
        val syncThread = Thread(
            { syncRuntimePropertiesForGeneration(packageName, generation) },
            "dpis-runtime-property-target-sync",
        )
        syncThread.isDaemon = true
        syncThread.start()
    }

    internal fun syncRuntimePropertiesBeforeScopedRestart(packageName: String): String? {
        val generation = synchronized(pendingRuntimePropertyGenerations) {
            pendingRuntimePropertyGenerations[packageName]
        }
        return syncRuntimePropertiesForGeneration(packageName, generation)
    }

    private fun syncRuntimePropertiesForGeneration(packageName: String, generation: Long?): String? {
        val store = activity.hookConfigStore ?: return null
        val deadline = System.nanoTime() + PRE_LAUNCH_SYNC_TIMEOUT_NANOS
        val viewport = ViewportPropertySyncer.syncTargetForRestart(packageName, store, deadline)
        if (!viewport.success) return activity.getString(
            if (viewport.timedOut) R.string.restart_scope_sync_timeout
            else R.string.restart_scope_sync_failed,
        )
        val font = FontRuntimePropertySyncer.syncTargetForRestart(packageName, store, deadline)
        if (!font.success) return activity.getString(
            if (font.timedOut) R.string.restart_scope_sync_timeout
            else R.string.restart_scope_sync_failed,
        )
        if (generation != null) {
            synchronized(pendingRuntimePropertyGenerations) {
                if (pendingRuntimePropertyGenerations[packageName] == generation) {
                    pendingRuntimePropertyGenerations.remove(packageName)
                }
            }
        }
        return null
    }

    internal fun prepareNativeProxyForScopeRestart(packageName: String): String? =
        hyperOsNativeProxy.prepareForScopeRestart(packageName, activity.hookConfigStore)

    companion object {
        private const val PRE_LAUNCH_SYNC_TIMEOUT_NANOS = 12_000_000_000L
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
