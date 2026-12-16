package io.github.kwensiu.dpis.diagnostics.ui

import android.widget.Toast
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.ui.MainComposeShellHost
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.ui.dialogs.ComposeMessageDialog
import io.github.kwensiu.dpis.ui.dialog.ConfirmDialog
import java.util.function.BooleanSupplier
import java.util.function.Supplier
import io.github.kwensiu.dpis.diagnostics.Session
import io.github.kwensiu.dpis.diagnostics.Coordinator

/** Owns diagnostic start/exit confirmation, log-gate prompting, and LSPosed explanation. */
class FeedbackDiagnosticConfirm(
    private val activity: LocalizedActivity,
    private val shell: Supplier<MainComposeShellHost?>,
    private val session: Supplier<Session>,
) {
    fun startFromComposeEditor(
        item: AppListItem,
        persist: BooleanSupplier,
        draft: EditorDraft,
        versionName: String,
        store: DpisConfigStore,
    ) {
        whenLogsEnabled {
            showStart(item.label) {
                if (!persist.asBoolean) return@showStart
                startSession(item, draft, versionName, store)
            }
        }
    }

    fun onPageBack(
        hasStateToClear: Boolean,
        dismiss: Runnable,
        cancel: Runnable,
    ) {
        if (!hasStateToClear) {
            dismiss.run()
            return
        }
        val onConfirm = Runnable {
            cancel.run()
            dismiss.run()
        }
        val host = shell.get()
        if (host != null) {
            host.showFeedbackExitConfirm(onConfirm)
            return
        }
        ConfirmDialog.showWithLabels(
            activity,
            activity.getString(R.string.feedback_diagnostic_action),
            activity.getString(R.string.feedback_diagnostic_exit_confirm_message),
            activity.getString(android.R.string.cancel),
            activity.getString(R.string.feedback_diagnostic_exit_clear_action),
            onConfirm,
            Runnable {},
        )
    }

    fun showLsposedExplanation(title: String, explanation: String) {
        val host = shell.get()
        if (host != null) {
            host.showLsposedExplanation(title, explanation)
            return
        }
        ComposeMessageDialog.show(
            activity,
            title,
            explanation,
            activity.getString(R.string.dialog_close_button),
        )
    }

    private fun whenLogsEnabled(onEnabled: Runnable) {
        if (LogGate.isEnabled(activity)) {
            onEnabled.run()
            return
        }
        val enableThenContinue = Runnable {
            if (LogGate.enable(activity)) {
                onEnabled.run()
            } else {
                Toast.makeText(
                    activity,
                    R.string.system_settings_save_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        val host = shell.get()
        if (host != null) {
            host.showEnableLogsConfirm(enableThenContinue, null)
            return
        }
        LogGate.ensureEnabled(activity, onEnabled, null)
    }

    private fun showStart(appLabel: String, onConfirm: Runnable) {
        val host = shell.get()
        if (host != null) {
            host.showFeedbackStartConfirm(
                activity.getString(R.string.feedback_diagnostic_confirm_message, appLabel),
                activity.getString(R.string.feedback_diagnostic_save_and_start_button),
                onConfirm,
            )
            return
        }
        ConfirmDialog.showWithLabels(
            activity,
            activity.getString(R.string.feedback_diagnostic_action),
            activity.getString(R.string.feedback_diagnostic_confirm_message, appLabel),
            activity.getString(android.R.string.cancel),
            activity.getString(R.string.feedback_diagnostic_save_and_start_button),
            onConfirm,
            Runnable {},
        )
    }

    private fun startSession(
        item: AppListItem,
        draft: EditorDraft?,
        versionName: String,
        store: DpisConfigStore,
    ) {
        val started = session.get().start(
            Coordinator.Request.fromPersisted(item, draft, versionName, store),
            false,
            30,
        )
        if (!started) {
            Toast.makeText(
                activity,
                R.string.feedback_diagnostic_unavailable,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
}
