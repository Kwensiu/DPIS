package com.dpis.module.process.presentation

import android.app.Activity
import android.widget.Toast
import androidx.annotation.StringRes
import com.dpis.module.R
import com.dpis.module.process.HookReload
import com.dpis.module.process.ScopeRestart
import com.dpis.module.root.RootRestartCommands
import com.dpis.module.root.SystemUiRestart
import com.dpis.module.ui.dialog.ConfirmDialog
import com.dpis.module.ui.presentation.dialogs.ComposeMessageDialog
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal class RestartActionDialogs(private val activity: Activity) {
    fun rebootDevice() {
        val title = R.string.restart_device_title
        val root = RootRestartCommands(activity)
        run(title, { root.checkReboot().error }) { error ->
            if (error != null) report(title, text(R.string.restart_device_unavailable, error))
            else confirm(title, text(R.string.restart_device_confirm)) {
                run(title, { root.requestReboot().error }) { failure ->
                    report(title, if (failure == null) text(R.string.restart_device_requested)
                    else text(R.string.restart_device_unconfirmed, failure))
                }
            }
        }
    }

    fun reloadHook() {
        val title = R.string.restart_hook_title
        run(title, { HookReload(activity).reload() }) { result ->
            report(title, result.error ?: summarize(result.outcomes.map { it.target to it.error }))
        }
    }

    fun restartScope(onBeforeLaunch: (String) -> Unit) {
        val title = R.string.restart_scope_title
        val restart = ScopeRestart(activity)
        run(title, restart::prepare) { plan ->
            when {
                plan.error != null -> report(title, plan.error)
                plan.targets.isEmpty() -> report(title, text(R.string.restart_scope_empty))
                else -> confirm(title, text(
                    R.string.restart_scope_confirm,
                    plan.targets.size,
                    plan.targets.joinToString("\n") { it.packageName },
                )) {
                    run(title, { restart.restart(plan.targets, onBeforeLaunch) }) { outcomes ->
                        report(title, summarize(outcomes.map { it.target.packageName to it.error }))
                    }
                }
            }
        }
    }

    fun restartSystemUi(onBeforeRestart: () -> Unit) {
        val title = R.string.restart_system_ui_title
        val restart = SystemUiRestart(activity)
        run(title, restart::checkAvailability) { error ->
            if (error != null) report(title, error)
            else confirm(title, text(R.string.restart_system_ui_confirm)) {
                run(title, {
                    onBeforeRestart()
                    restart.restart()
                }) { failure ->
                    report(title, failure ?: text(R.string.restart_system_ui_rebuilt))
                }
            }
        }
    }

    private fun <T> run(@StringRes title: Int, work: () -> T, onComplete: (T) -> Unit) {
        if (!running.compareAndSet(false, true)) {
            Toast.makeText(activity, R.string.restart_action_busy, Toast.LENGTH_SHORT).show()
            return
        }
        thread(name = "dpis-restart-action") {
            val result = try {
                Result.success(work())
            } catch (e: Exception) {
                if (e is InterruptedException) Thread.currentThread().interrupt()
                Result.failure(e)
            } finally {
                running.set(false)
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.fold(onComplete) { report(title, it.localizedMessage ?: it.javaClass.simpleName) }
            }
        }
    }

    private fun confirm(@StringRes title: Int, message: String, onConfirm: () -> Unit) {
        ConfirmDialog.show(activity, text(title), message, Runnable { onConfirm() }, Runnable {})
    }

    private fun report(@StringRes title: Int, message: String) {
        ComposeMessageDialog.show(activity, text(title), message, text(R.string.dialog_close_button))
    }

    private fun summarize(results: List<Pair<String, String?>>): String = buildString {
        val success = results.count { it.second == null }
        appendLine(text(R.string.restart_result_summary, success, results.size - success))
        results.forEach { (target, error) ->
            appendLine(text(R.string.restart_result_detail, target, error ?: text(R.string.restart_result_success)))
        }
    }.trimEnd()

    private fun text(@StringRes id: Int, vararg args: Any) = activity.getString(id, *args)

    companion object {
        private val running = AtomicBoolean()
    }
}
