package io.github.kwensiu.dpis.process.ui

import android.app.Activity
import io.github.kwensiu.dpis.ui.MainComposeShellHost
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.dialog.ConfirmDialog
import java.util.function.Supplier

/** Routes system-app process confirmation to the Compose shell, with a platform-dialog fallback. */
class ProcessActionConfirm(
    private val activity: Activity,
    private val shell: Supplier<MainComposeShellHost?>,
) : ProcessActionHandler.ConfirmSystemApp {
    override fun confirm(actionLabel: String, appLabel: String, onConfirm: Runnable, onCancel: Runnable) {
        val host = shell.get()
        if (host != null) {
            host.showProcessActionConfirm(actionLabel, appLabel, onConfirm, onCancel)
            return
        }
        ConfirmDialog.show(
            activity,
            activity.getString(R.string.dialog_process_action_confirm_title),
            activity.getString(
                R.string.dialog_process_action_confirm_message,
                actionLabel,
                appLabel,
            ),
            onConfirm,
            onCancel,
        )
    }
}
