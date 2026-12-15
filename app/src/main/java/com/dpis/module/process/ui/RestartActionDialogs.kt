package com.dpis.module.process.ui

import android.app.Activity
import android.widget.Toast
import androidx.annotation.StringRes
import com.dpis.module.R
import com.dpis.module.process.HookReload
import com.dpis.module.process.ScopeStop
import com.dpis.module.root.RootRestartCommands
import com.dpis.module.root.SystemUiRestart
import com.dpis.module.ui.dialog.ConfirmDialog
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal class RestartActionDialogs(private val activity: Activity) {
    fun rebootDevice() = confirm(R.string.restart_device_title, R.string.restart_device_confirm) {
        val root = RootRestartCommands(activity)
        val unavailable = root.checkReboot().error
        if (unavailable != null) {
            activity.getString(R.string.restart_device_unavailable, unavailable)
        } else {
            root.requestReboot().error?.let { activity.getString(R.string.restart_device_unconfirmed, it) }
        }
    }

    fun reloadHook() = confirm(R.string.restart_hook_title, R.string.restart_hook_confirm) {
        HookReload(activity).reload {
            activity.runOnUiThread {
                Toast.makeText(
                    activity.applicationContext,
                    R.string.restart_hook_attempted,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun stopScope(beforeTargetStop: (String) -> String? = { null }) =
        confirm(R.string.stop_scope_title, R.string.stop_scope_confirm) {
            ScopeStop(activity, beforeTargetStop).stop()
        }

    fun restartSystemUi(onBeforeRestart: () -> String?) =
        confirm(R.string.restart_system_ui_title, R.string.restart_system_ui_confirm) {
            val restart = SystemUiRestart(activity)
            restart.checkAvailability() ?: onBeforeRestart() ?: restart.restart()
        }

    private fun confirm(@StringRes title: Int, @StringRes message: Int, work: () -> String?) {
        ConfirmDialog.show(
            activity,
            activity.getString(title),
            activity.getString(message),
            Runnable { execute(work) },
            Runnable {},
        )
    }

    private fun execute(work: () -> String?) {
        val context = activity.applicationContext
        if (!actionRunning.compareAndSet(false, true)) {
            Toast.makeText(context, R.string.restart_action_busy, Toast.LENGTH_SHORT).show()
            return
        }
        thread(name = "dpis-restart-action") {
            val error = try {
                work()
            } catch (e: Exception) {
                if (e is InterruptedException) Thread.currentThread().interrupt()
                e.localizedMessage ?: e.javaClass.simpleName
            } finally {
                actionRunning.set(false)
            }
            if (error != null) {
                activity.runOnUiThread { Toast.makeText(context, error, Toast.LENGTH_LONG).show() }
            }
        }
    }

    private companion object {
        val actionRunning = AtomicBoolean()
    }
}
