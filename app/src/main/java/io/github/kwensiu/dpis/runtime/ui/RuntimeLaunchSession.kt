package io.github.kwensiu.dpis.runtime.ui

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigProcessAction
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.process.ui.ProcessActionConfirm
import io.github.kwensiu.dpis.process.ui.ProcessActionHandler
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.runtime.transport.PendingRuntimePropertySync
import io.github.kwensiu.dpis.runtime.hyperos.HyperOsNativeProxyFacade
import io.github.kwensiu.dpis.ui.MainComposeShellHost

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
        val result = PackageRuntimeProperties.shared.syncForLaunch(packageName, store, deadline)
        return if (result.success) null else syncFailureMessage(result.timedOut)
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
