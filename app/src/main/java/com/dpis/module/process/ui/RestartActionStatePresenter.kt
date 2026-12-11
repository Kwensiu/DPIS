package com.dpis.module.process.ui

import android.app.Activity
import android.widget.Toast
import com.dpis.module.R
import com.dpis.module.ui.dialogs.ComposeMessageDialog

internal class RestartActionStatePresenter(
    private val activity: Activity,
    private val state: RestartActionState,
) : RestartActionState.Listener {
    override fun onRestartActionRunning() {
        activity.runOnUiThread {
            if (isActivityAlive()) {
                Toast.makeText(activity, R.string.restart_action_busy, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun showRestartActionResult(
        result: RestartActionState.Result,
        acknowledge: () -> Unit,
    ) {
        activity.runOnUiThread {
            if (!isActivityAlive() || !state.isCurrent(result)) return@runOnUiThread
            ComposeMessageDialog.show(
                activity,
                activity.getString(result.titleRes),
                result.message,
                activity.getString(R.string.dialog_close_button),
                acknowledge,
            )
        }
    }

    private fun isActivityAlive(): Boolean = !activity.isFinishing && !activity.isDestroyed
}
