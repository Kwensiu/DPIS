package io.github.kwensiu.dpis.process.ui

import android.app.Activity
import android.widget.Toast
import androidx.annotation.StringRes
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.process.HookReload
import io.github.kwensiu.dpis.process.HookReloadOutcome
import io.github.kwensiu.dpis.process.RestartActionGate
import io.github.kwensiu.dpis.process.ScopeStop
import io.github.kwensiu.dpis.root.RootRestartCommands
import io.github.kwensiu.dpis.root.SystemUiRestart
import io.github.kwensiu.dpis.ui.dialog.ConfirmDialog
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
            onRejected = {
                notifications.postHookReloadBusy { showToast(R.string.restart_action_busy) }
            },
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

    fun stopScope() =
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
                onRejected = {
                    notifications.postScopeStopBusy { showToast(R.string.restart_action_busy) }
                },
            ) {
                val result = ScopeStop(activity).stop()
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
        showToast(R.string.process_action_notification_permission_hint)


    private companion object {
        val actionGate = RestartActionGate()
    }
}
