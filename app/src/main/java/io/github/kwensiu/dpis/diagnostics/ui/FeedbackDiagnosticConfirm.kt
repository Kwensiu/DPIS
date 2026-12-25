package io.github.kwensiu.dpis.diagnostics.ui

import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.ui.MainComposeShellHost
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.dialog.ComposeMessageDialog
import java.util.function.Supplier

/** Handles the diagnostic page's back action and LSPosed explanation. */
class FeedbackDiagnosticConfirm(
    private val activity: LocalizedActivity,
    private val shell: Supplier<MainComposeShellHost?>,
) {
    fun onPageBack(dismiss: Runnable) {
        dismiss.run()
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
}
