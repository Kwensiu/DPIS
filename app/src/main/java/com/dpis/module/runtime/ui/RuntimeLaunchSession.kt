package com.dpis.module.runtime.ui

import com.dpis.module.DpisApplication
import com.dpis.module.MainActivity
import com.dpis.module.R
import com.dpis.module.appconfig.AppConfigProcessAction
import com.dpis.module.applist.AppListItem
import com.dpis.module.process.ui.ProcessActionConfirm
import com.dpis.module.process.ui.ProcessActionHandler
import com.dpis.module.runtime.delivery.PackageRuntimeProperties
import com.dpis.module.runtime.delivery.RuntimeConfigDelivery
import com.dpis.module.runtime.font.FontRuntimePropertySyncer
import com.dpis.module.runtime.transport.PendingRuntimePropertySync
import com.dpis.module.runtime.hyperos.HyperOsNativeProxyFacade
import com.dpis.module.viewport.ViewportPropertySyncer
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
        val generation = pendingRuntimePropertySync.markPending(packageName)
        PackageRuntimeProperties.shared.syncAfterSaveAsync(packageName, store) { synced ->
            if (synced) {
                pendingRuntimePropertySync.clearPending(packageName, generation)
            } else {
                pendingRuntimePropertySync.markPending(packageName)
            }
            if (!synced) activity.runOnUiThread {
                activity.showToast(R.string.runtime_property_sync_incomplete)
            }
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
            syncPendingRuntimePropertiesForTargetLaunch(packageName)
        },
        ProcessActionConfirm(activity) { composeShell() },
    )

    internal fun syncAfterAppConfigSave(packageName: String, onRuntimeSyncComplete: (Boolean) -> Unit) {
        val generation = pendingRuntimePropertySync.markPending(packageName)
        PackageRuntimeProperties.shared.syncAfterSaveAsync(packageName, activity.hookConfigStore) { synced ->
            if (synced) {
                pendingRuntimePropertySync.clearPending(packageName, generation)
            } else {
                pendingRuntimePropertySync.markPending(packageName)
            }
            onRuntimeSyncComplete(synced)
        }
        onRuntimeConfigSaved()
    }

    fun onRuntimeConfigSaved() {
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        requestAppsLoad()
    }

    internal fun syncPendingRuntimePropertiesForTargetLaunch(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        val deadline = System.nanoTime() + PRE_LAUNCH_SYNC_TIMEOUT_NANOS
        return pendingRuntimePropertySync.syncForLaunch(packageName, deadline, ::syncFailureMessage) {
            writeRuntimeProperties(packageName, it)
        }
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

    private fun writeRuntimeProperties(packageName: String, deadline: Long): String? {
        val store = activity.hookConfigStore ?: return syncFailureMessage(false)
        val owner = store.packageConfigOwnerUserId()
        return PackageRuntimeProperties.shared.withPackageLock(
            owner,
            packageName,
            deadline,
            onTimeout = { syncFailureMessage(true) },
            onInterrupted = { syncFailureMessage(false) },
        ) {
            val viewport = ViewportPropertySyncer.syncTargetForRestart(packageName, store, deadline)
            if (!viewport.success) return@withPackageLock syncFailureMessage(viewport.timedOut)
            val font = FontRuntimePropertySyncer.syncTargetForRestart(packageName, store, deadline)
            if (!font.success) return@withPackageLock syncFailureMessage(font.timedOut)
            null
        }
    }

    private fun syncFailureMessage(timedOut: Boolean) = activity.getString(
        if (timedOut) R.string.process_action_sync_timeout else R.string.process_action_sync_failed,
    )

    companion object {
        private const val PRE_LAUNCH_SYNC_TIMEOUT_NANOS = 12_000_000_000L
        private val pendingRuntimePropertySync = PendingRuntimePropertySync()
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
