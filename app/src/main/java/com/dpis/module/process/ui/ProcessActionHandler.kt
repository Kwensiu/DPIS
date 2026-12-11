package com.dpis.module.process.ui

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import com.dpis.module.R
import com.dpis.module.applist.AppListItem
import com.dpis.module.process.ProcessActionPolicy
import com.dpis.module.root.RootAccessProbe
import com.dpis.module.root.RootAppProcessLauncher
import com.dpis.module.root.SystemUiRestart

internal class ProcessActionHandler(
    private val activity: Activity,
    private val beforeTargetLaunch: BeforeTargetLaunch,
    private val confirmSystemApp: ConfirmSystemApp,
    restartActionState: () -> RestartActionState,
) {
    enum class Action {
        START,
        RESTART,
        STOP,
    }

    internal fun interface BeforeTargetLaunch {
        fun run(packageName: String): String?
    }

    internal fun interface ConfirmSystemApp {
        fun confirm(actionLabel: String, appLabel: String, onConfirm: Runnable)
    }

    private val rootLauncher = RootAppProcessLauncher(activity)
    private val restartDialogs = RestartActionDialogs(activity, restartActionState)

    fun execute(item: AppListItem, action: Action) {
        if (item.packageName == SystemUiRestart.PACKAGE_NAME) {
            when (action) {
                Action.RESTART -> restartDialogs.restartSystemUi {
                    syncBeforeTargetLaunch(item.packageName)
                }
                Action.START, Action.STOP -> showToast(R.string.process_action_system_ui_unsupported)
            }
            return
        }
        if (ProcessActionPolicy.requiresRoot(action)) {
            RootAccessProbe.refreshAsync { result ->
                activity.runOnUiThread {
                    if (!isActivityAlive()) return@runOnUiThread
                    if (result?.status != RootAccessProbe.Status.AVAILABLE) {
                        showToast(ProcessActionPolicy.rootRequiredMessageResId(action))
                    } else {
                        executeAfterRootCheck(item, action)
                    }
                }
            }
            return
        }
        executeAfterRootCheck(item, action)
    }

    private fun executeAfterRootCheck(item: AppListItem, action: Action) {
        if (ProcessActionPolicy.requiresSystemAppConfirmation(item.systemApp, action)) {
            showSystemAppActionConfirmation(item, action)
            return
        }
        runProcessAction(item.packageName, item.label, action)
    }

    private fun showSystemAppActionConfirmation(item: AppListItem, action: Action) {
        val actionLabel = resolveActionLabel(action)
        confirmSystemApp.confirm(
            actionLabel,
            item.label,
            Runnable { runProcessAction(item.packageName, item.label, action) },
        )
    }

    private fun resolveActionLabel(action: Action): String = when (action) {
        Action.START -> activity.getString(R.string.dialog_process_action_start)
        Action.RESTART -> activity.getString(R.string.dialog_process_action_restart)
        Action.STOP -> activity.getString(R.string.dialog_process_action_stop)
    }

    private fun runProcessAction(packageName: String, appLabel: String, action: Action) {
        val actionLabel = resolveActionLabel(action)
        Thread({
            val result = when (action) {
                Action.START -> startPackageWithOptionalSync(packageName)
                Action.STOP -> rootLauncher.forceStop(packageName)
                Action.RESTART -> {
                    syncBeforeTargetLaunch(packageName)?.let {
                        RootAppProcessLauncher.ShellResult(-1, it)
                    } ?: run {
                        val stopped = rootLauncher.forceStop(packageName)
                        if (stopped.code() == 0) startPackageAfterSync(packageName) else stopped
                    }
                }
            }
            activity.runOnUiThread {
                if (!isActivityAlive()) return@runOnUiThread
                if (result.code() == 0) {
                    showToast(R.string.dialog_process_action_success, actionLabel, appLabel)
                    return@runOnUiThread
                }
                val reason = result.output().ifEmpty { "unknown error" }
                showToast(R.string.dialog_process_action_failed, actionLabel, appLabel, reason)
            }
        }, "dpis-process-action").start()
    }

    private fun startPackageWithOptionalSync(packageName: String): RootAppProcessLauncher.ShellResult =
        if (syncBeforeTargetLaunch(packageName) == null) {
            startPackageAfterSync(packageName)
        } else {
            startPackage(packageName)
        }

    private fun startPackageAfterSync(packageName: String): RootAppProcessLauncher.ShellResult {
        val started = rootLauncher.start(packageName)
        return if (started.code() != 0) startPackage(packageName) else started
    }

    private fun syncBeforeTargetLaunch(packageName: String): String? = beforeTargetLaunch.run(packageName)

    private fun startPackage(packageName: String): RootAppProcessLauncher.ShellResult {
        val launchIntent = activity.packageManager.getLaunchIntentForPackage(packageName)
            ?: return RootAppProcessLauncher.ShellResult(-1, "launcher activity not found")
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity.runOnUiThread {
            if (isActivityAlive()) {
                activity.startActivity(launchIntent)
            }
        }
        return RootAppProcessLauncher.ShellResult(0, "")
    }


    private fun showToast(messageResId: Int, vararg formatArgs: Any?) {
        if (!isActivityAlive()) return
        Toast.makeText(
            activity,
            activity.getString(messageResId, *formatArgs),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun isActivityAlive(): Boolean = !activity.isFinishing && !activity.isDestroyed
}
