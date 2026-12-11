package com.dpis.module.process.ui

import android.app.Activity
import android.widget.Toast
import androidx.annotation.StringRes
import com.dpis.module.R
import com.dpis.module.process.HookReload
import com.dpis.module.process.ScopeRestart
import com.dpis.module.root.RootRestartCommands
import com.dpis.module.root.SystemUiRestart
import com.dpis.module.ui.dialog.ConfirmDialog
import kotlin.concurrent.thread

internal class RestartActionDialogs(
    private val activity: Activity,
    private val actionState: () -> RestartActionState,
) {
    fun rebootDevice() {
        val title = R.string.restart_device_title
        val root = RootRestartCommands(activity)
        run(title, { root.checkReboot().error }, terminalFailure = { error ->
            error?.let { text(R.string.restart_device_unavailable, it) }
        }) { error ->
            if (error != null) report(title, text(R.string.restart_device_unavailable, error))
            else confirm(title, text(R.string.restart_device_confirm)) {
                runAndReport(title, { root.requestReboot().error }) { failure ->
                    if (failure == null) text(R.string.restart_device_requested)
                    else text(R.string.restart_device_unconfirmed, failure)
                }
            }
        }
    }

    fun reloadHook() {
        val title = R.string.restart_hook_title
        runAndReport(title, { HookReload(activity).reload() }) { result ->
            result.error ?: summarize(result.outcomes.map { it.target to it.error })
        }
    }

    fun restartScope(
        onBeforeLaunch: (String) -> String?,
        prepareNativeProxy: (String) -> String?,
    ) {
        val title = R.string.restart_scope_title
        val restart = ScopeRestart(activity)
        run(title, restart::prepare, terminalFailure = { plan ->
            plan.error ?: if (plan.targets.isEmpty()) text(R.string.restart_scope_empty) else null
        }) { plan ->
            when {
                plan.error != null -> report(title, plan.error)
                plan.targets.isEmpty() -> report(title, text(R.string.restart_scope_empty))
                else -> confirm(title, text(
                    R.string.restart_scope_confirm,
                    plan.targets.size,
                    plan.targets.joinToString("\n") { it.packageName },
                )) {
                    runAndReport(
                        title,
                        { restart.restart(plan.targets, onBeforeLaunch, prepareNativeProxy) },
                    ) { outcomes ->
                        summarize(outcomes.map { it.target.packageName to it.error })
                    }
                }
            }
        }
    }

    fun restartSystemUi(onBeforeRestart: () -> String?) {
        val title = R.string.restart_system_ui_title
        val restart = SystemUiRestart(activity)
        run(title, restart::checkAvailability, terminalFailure = { it }) { error ->
            if (error != null) report(title, error)
            else confirm(title, text(R.string.restart_system_ui_confirm)) {
                runAndReport(title, {
                    onBeforeRestart() ?: restart.restart()
                }) { failure ->
                    failure ?: text(R.string.restart_system_ui_rebuilt)
                }
            }
        }
    }

    private fun <T> run(
        @StringRes title: Int,
        work: () -> T,
        terminalFailure: (T) -> String? = { null },
        onComplete: (T) -> Unit,
    ) {
        val state = actionState()
        if (!state.tryStart()) {
            Toast.makeText(activity, R.string.restart_action_busy, Toast.LENGTH_SHORT).show()
            return
        }
        thread(name = "dpis-restart-action") {
            val result = try {
                Result.success(work())
            } catch (e: Exception) {
                if (e is InterruptedException) Thread.currentThread().interrupt()
                state.complete(
                    RestartActionState.Result(title, e.localizedMessage ?: e.javaClass.simpleName),
                )
                return@thread
            }
            val value = result.getOrThrow()
            val failure = terminalFailure(value)
            if (failure != null) {
                state.complete(RestartActionState.Result(title, failure))
                return@thread
            }
            activity.runOnUiThread {
                // A rotation cancels a successful preflight confirmation; restart work starts only after confirmation.
                if (activity.isFinishing || activity.isDestroyed) {
                    state.finishAction()
                    return@runOnUiThread
                }
                try {
                    onComplete(value)
                } finally {
                    state.finishAction()
                }
            }
        }
    }

    private fun <T> runAndReport(
        @StringRes title: Int,
        work: () -> T,
        message: (T) -> String,
    ) {
        val state = actionState()
        if (!state.tryStart()) {
            Toast.makeText(activity, R.string.restart_action_busy, Toast.LENGTH_SHORT).show()
            return
        }
        thread(name = "dpis-restart-action") {
            val resultMessage = try {
                message(work())
            } catch (e: Exception) {
                if (e is InterruptedException) Thread.currentThread().interrupt()
                e.localizedMessage ?: e.javaClass.simpleName
            }
            state.complete(RestartActionState.Result(title, resultMessage))
        }
    }

    private fun confirm(@StringRes title: Int, message: String, onConfirm: () -> Unit) {
        ConfirmDialog.show(activity, text(title), message, Runnable { onConfirm() }, Runnable {})
    }

    private fun report(@StringRes title: Int, message: String) {
        actionState().publish(RestartActionState.Result(title, message))
    }

    private fun summarize(results: List<Pair<String, String?>>): String = buildString {
        val success = results.count { it.second == null }
        appendLine(text(R.string.restart_result_summary, success, results.size - success))
        results.forEach { (target, error) ->
            appendLine(text(R.string.restart_result_detail, target, error ?: text(R.string.restart_result_success)))
        }
    }.trimEnd()

    private fun text(@StringRes id: Int, vararg args: Any) = activity.getString(id, *args)
}
