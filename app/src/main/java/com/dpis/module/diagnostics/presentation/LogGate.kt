package com.dpis.module.diagnostics.presentation

import android.widget.Toast
import com.dpis.module.DpisApplication
import com.dpis.module.R
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.runtime.delivery.RuntimeConfigDelivery
import com.dpis.module.runtime.delivery.RuntimeDebugPropertySyncer
import com.dpis.module.settings.LocalizedActivity
import com.dpis.module.ui.dialog.ConfirmDialog

object LogGate {
    @JvmStatic
    fun isEnabled(activity: LocalizedActivity?): Boolean {
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            return false
        }
        return DpisApplication.getActiveHookConfigStore(activity)?.isGlobalLogEnabled() ?: false
    }

    @JvmStatic
    fun enable(activity: LocalizedActivity): Boolean =
        enableWithStoreResolver(
            resolveStore = { DpisApplication.getActiveHookConfigStore(activity) },
            enableLogging = { DpisLog.setLoggingEnabled(true) },
            publishDebugProperty = { overlayEnabled ->
                RuntimeDebugPropertySyncer.publishAsync(true, overlayEnabled)
            },
            publishSnapshot = RuntimeConfigDelivery::publishLocalSnapshotAfterSave,
        )

    internal fun enableWithStoreResolver(
        resolveStore: () -> DpisConfigStore?,
        enableLogging: () -> Unit,
        publishDebugProperty: (Boolean) -> Unit,
        publishSnapshot: () -> Unit,
    ): Boolean {
        val store = resolveStore() ?: return false
        if (!store.setGlobalLogEnabled(true)) {
            return false
        }
        enableLogging()
        publishDebugProperty(store.isFontDebugOverlayEnabled)
        publishSnapshot()
        return true
    }

    @JvmStatic
    fun ensureEnabled(
        activity: LocalizedActivity?,
        onEnabled: Runnable?,
        onCancelled: Runnable?,
    ): Boolean {
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            return false
        }
        if (isEnabled(activity)) {
            return true
        }
        ConfirmDialog.showWithLabels(
            activity,
            activity.getString(R.string.diagnostic_log_required_title),
            activity.getString(R.string.diagnostic_log_required_message),
            activity.getString(android.R.string.cancel),
            activity.getString(R.string.diagnostic_log_enable_action),
            {
                if (enable(activity) && onEnabled != null) {
                    onEnabled.run()
                } else {
                    Toast.makeText(
                        activity,
                        R.string.system_settings_save_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            { onCancelled?.run() },
        )
        return false
    }
}
