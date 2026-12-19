package io.github.kwensiu.dpis.quickconfig.ui

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.quickconfig.QuickConfigActivity
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery

/** Owns Quick Config's package configuration/runtime synchronization workflows. */
internal class QuickConfigRuntimeHost(
    private val activity: QuickConfigActivity,
) {
    fun publishAfterSave(packageName: String, onPublished: (Boolean) -> Unit) {
        PackageRuntimeProperties.shared.syncAfterSaveAsync(packageName, activity.hookConfigStore) { synced ->
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) onPublished(synced)
            }
        }
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
    }

    fun setDpisEnabled(packageName: String?, enabled: Boolean): Boolean {
        if (!DpisApplication.isXposedConfigReady()) {
            activity.showToast(R.string.system_settings_save_failed)
            return false
        }
        val targetPackageName = packageName ?: return false
        val store = activity.hookConfigStore
        if (store == null || !store.setTargetDpisEnabled(targetPackageName, enabled)) {
            activity.showToast(R.string.system_settings_save_failed)
            return false
        }
        PackageRuntimeProperties.shared.syncAfterSaveAsync(targetPackageName, store) { synced ->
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
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        return true
    }

    fun syncRuntimePropertiesForTargetLaunch(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        val store = activity.hookConfigStore
            ?: return activity.getString(R.string.process_action_sync_failed)
        val deadline = System.nanoTime() + PRE_LAUNCH_SYNC_TIMEOUT_NANOS
        val result = PackageRuntimeProperties.shared.syncForLaunch(packageName, store, deadline)
        return if (result.success) {
            null
        } else {
            activity.getString(
                if (result.timedOut) {
                    R.string.process_action_sync_timeout
                } else {
                    R.string.process_action_sync_failed
                },
            )
        }
    }

    companion object {
        private const val PRE_LAUNCH_SYNC_TIMEOUT_NANOS = 12_000_000_000L
    }
}
