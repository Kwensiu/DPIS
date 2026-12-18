package io.github.kwensiu.dpis.diagnostics.ui

import android.widget.Toast
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticLogEnablement
import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.ui.dialog.ConfirmDialog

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
        DiagnosticLogEnablement.enable(
            resolveStore = { DpisApplication.getActiveHookConfigStore(activity) },
        )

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
