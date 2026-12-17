package com.dpis.module.process.ui

import android.app.Activity
import android.widget.Toast
import androidx.annotation.StringRes
import com.dpis.module.R
import com.dpis.module.process.HookReload
import com.dpis.module.process.HookReloadOutcome
import com.dpis.module.process.RestartActionGate
import com.dpis.module.process.ScopeStop
import com.dpis.module.root.RootRestartCommands
import com.dpis.module.root.SystemUiRestart
import com.dpis.module.ui.dialog.ConfirmDialog
import kotlin.concurrent.thread

internal class RestartActionDialogs(private val activity: Activity) {
    private val context get() = activity.applicationContext

    fun rebootDevice() = confirm(R.string.restart_device_title, R.string.restart_device_confirm) {
        execute(RestartActionGate.Lane.PROCESS_ACTION) {
            val root = RootRestartCommands(activity)
            val unavailable = root.checkReboot().error
            if (unavailable != null) {
                activity.getString(R.string.restart_device_unavailable, unavailable)
            } else {
                root.requestReboot().error?.let {
                    activity.getString(R.string.restart_device_unconfirmed, it)
                }
            }
        }
    }

    fun reloadHook() = confirm(R.string.restart_hook_title, R.string.restart_hook_confirm) {
        val notifications = RestartActionNotifications(context)
        execute(
            RestartActionGate.Lane.HOOK_RELOAD,
            onFailure = { notifications.failHookReloadUnexpectedly(::showNotificationPermissionHint) },
            onRejected = { notifications.postHookReloadBusy(::showNotificationPermissionHint) },
        ) {
            val outcome = HookReload().reload(
                onStarted = { total ->
                    notifications.startHookReload(total, ::showNotificationPermissionHint)
                },
                onProgress = { progress ->
                    notifications.updateHookReload(progress, ::showNotificationPermissionHint)
                },
            )
            notifications.finishHookReload(outcome, ::showNotificationPermissionHint)
            null
        }
    }

    fun stopScope(onBeforeTargetStop: (String) -> String?) =
        confirm(R.string.stop_scope_title, R.string.stop_scope_confirm) {
        val notifications = RestartActionNotifications(context)
        execute(
            RestartActionGate.Lane.PROCESS_ACTION,
            onFailure = { error ->
                notifications.finishScopeStop(
                    ScopeStop.Result(total = 0, stopped = 0, failed = 1, error = error),
                    ::showNotificationPermissionHint,
                )
            },
            onRejected = { notifications.postScopeStopBusy(::showNotificationPermissionHint) },
        ) {
            notifications.startScopeStopPreparation(::showNotificationPermissionHint)
            val result = ScopeStop(activity).stop(
                beforeTargetStop = onBeforeTargetStop,
                onStarted = { total ->
                    notifications.startScopeStop(total, ::showNotificationPermissionHint)
                },
                onProgress = { stopped, completed, total ->
                    notifications.updateScopeStop(
                        stopped,
                        completed,
                        total,
                        ::showNotificationPermissionHint,
                    )
                },
            )
            notifications.finishScopeStop(result, ::showNotificationPermissionHint)
            null
        }
    }

    fun restartSystemUi(onBeforeRestart: () -> String?) =
        confirm(R.string.restart_system_ui_title, R.string.restart_system_ui_confirm) {
            execute(RestartActionGate.Lane.PROCESS_ACTION) {
                val restart = SystemUiRestart(activity)
                restart.checkAvailability() ?: onBeforeRestart() ?: restart.restart()
            }
        }

    private fun confirm(@StringRes title: Int, @StringRes message: Int, onConfirm: () -> Unit) {
        ConfirmDialog.show(
            activity,
            activity.getString(title),
            activity.getString(message),
            Runnable(onConfirm),
            Runnable {},
        )
    }

    private fun execute(
        lane: RestartActionGate.Lane,
        onFailure: (String) -> Unit = ::showErrorToast,
        onRejected: () -> Unit = { showToast(R.string.restart_action_busy) },
        work: () -> String?,
    ) {
        if (!actionGate.tryAcquire(lane)) {
            onRejected()
            return
        }
        thread(name = "dpis-restart-action") {
            val error = try {
                work()
            } catch (e: Exception) {
                if (e is InterruptedException) Thread.currentThread().interrupt()
                e.localizedMessage ?: e.javaClass.simpleName
            } finally {
                actionGate.release(lane)
            }
            if (error != null) activity.runOnUiThread { onFailure(error) }
        }
    }

    private fun showErrorToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    private fun showToast(@StringRes messageResId: Int) {
        activity.runOnUiThread {
            Toast.makeText(context, messageResId, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showNotificationPermissionHint() =
        showToast(R.string.restart_hook_notification_permission_hint)

    private companion object {
        val actionGate = RestartActionGate()
    }
}
