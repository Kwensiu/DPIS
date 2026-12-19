package io.github.kwensiu.dpis.process.ui

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.process.ProcessActionPolicy
import io.github.kwensiu.dpis.process.SinglePackageProcessActionGate
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.root.RootAppProcessLauncher
import io.github.kwensiu.dpis.root.SystemUiRestart
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

internal class ProcessActionHandler(
    private val activity: Activity,
    private val beforeTargetLaunch: BeforeTargetLaunch,
    private val confirmSystemApp: ConfirmSystemApp,
    private val packageActionGate: SinglePackageProcessActionGate = SinglePackageProcessActionGate.processWide,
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
        fun confirm(actionLabel: String, appLabel: String, onConfirm: Runnable, onCancel: Runnable)
    }

    private val rootLauncher = RootAppProcessLauncher(activity)
    private val restartDialogs = RestartActionDialogs(activity)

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

        val attempt = acquireActionAttempt(item.packageName) ?: return
        try {
            if (!attempt.isActive || !isActivityAlive()) {
                attempt.cancelPending()
                return
            }
            if (ProcessActionPolicy.requiresRoot(action)) {
                val probeCompleted = AtomicBoolean()
                RootAccessProbe.refreshAsync { result ->
                    if (!probeCompleted.compareAndSet(false, true)) return@refreshAsync
                    dispatchToActivity(attempt) {
                        if (result?.status != RootAccessProbe.Status.AVAILABLE) {
                            try {
                                showToast(ProcessActionPolicy.rootRequiredMessageResId(action))
                            } finally {
                                attempt.cancelPending()
                            }
                        } else {
                            executeAfterRootCheck(item, action, attempt)
                        }
                    }
                }
                return
            }
            executeAfterRootCheck(item, action, attempt)
        } catch (failure: Throwable) {
            attempt.cancelPending()
            throw failure
        }
    }

    private fun executeAfterRootCheck(
        item: AppListItem,
        action: Action,
        attempt: ActionAttempt,
    ) {
        if (!attempt.isActive || !isActivityAlive()) {
            attempt.cancelPending()
            return
        }
        if (ProcessActionPolicy.requiresSystemAppConfirmation(item.systemApp, action)) {
            showSystemAppActionConfirmation(item, action, attempt)
            return
        }
        runProcessAction(item.packageName, item.label, action, attempt)
    }

    private fun showSystemAppActionConfirmation(
        item: AppListItem,
        action: Action,
        attempt: ActionAttempt,
    ) {
        val actionLabel = resolveActionLabel(action)
        val decided = AtomicBoolean()
        confirmSystemApp.confirm(
            actionLabel,
            item.label,
            {
                if (decided.compareAndSet(false, true)) {
                    if (!attempt.isActive || !isActivityAlive()) {
                        attempt.cancelPending()
                    } else {
                        runProcessAction(item.packageName, item.label, action, attempt)
                    }
                }
            },
            {
                if (decided.compareAndSet(false, true)) attempt.cancelPending()
            },
        )
    }

    private fun acquireActionAttempt(packageName: String): ActionAttempt? {
        val lease = packageActionGate.tryAcquire(packageName) ?: return null
        val lifecycle = (activity as? LifecycleOwner)?.lifecycle
        val observerRegistered = AtomicBoolean()
        var attempt: ActionAttempt? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) attempt?.cancelPending()
        }
        val createdAttempt = ActionAttempt(lease) {
            if (observerRegistered.compareAndSet(true, false)) lifecycle?.removeObserver(observer)
        }
        attempt = createdAttempt
        if (lifecycle != null) {
            try {
                observerRegistered.set(true)
                lifecycle.addObserver(observer)
                if (lifecycle.currentState == Lifecycle.State.DESTROYED) createdAttempt.cancelPending()
            } catch (failure: Throwable) {
                createdAttempt.close()
                throw failure
            }
        }
        return createdAttempt
    }

    private fun dispatchToActivity(attempt: ActionAttempt, block: () -> Unit) {
        try {
            activity.runOnUiThread {
                if (!attempt.isActive) return@runOnUiThread
                if (!isActivityAlive()) {
                    attempt.cancelPending()
                    return@runOnUiThread
                }
                try {
                    block()
                } catch (failure: Throwable) {
                    attempt.cancelPending()
                    throw failure
                }
            }
        } catch (failure: Throwable) {
            attempt.cancelPending()
            throw failure
        }
    }

    private fun resolveActionLabel(action: Action): String = when (action) {
        Action.START -> activity.getString(R.string.dialog_process_action_start)
        Action.RESTART -> activity.getString(R.string.dialog_process_action_restart)
        Action.STOP -> activity.getString(R.string.dialog_process_action_stop)
    }

    private fun runProcessAction(
        packageName: String,
        appLabel: String,
        action: Action,
        attempt: ActionAttempt,
    ) {
        if (!attempt.beginWork()) return
        try {
            val actionLabel = resolveActionLabel(action)
            Thread({
                try {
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
                } finally {
                    attempt.close()
                }
            }, "dpis-process-action").start()
        } catch (failure: Throwable) {
            attempt.close()
            throw failure
        }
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
        val launched = CountDownLatch(1)
        var result = RootAppProcessLauncher.ShellResult(-1, "activity is no longer available")
        activity.runOnUiThread {
            try {
                if (isActivityAlive()) {
                    result = try {
                        activity.startActivity(launchIntent)
                        RootAppProcessLauncher.ShellResult(0, "")
                    } catch (failure: Exception) {
                        RootAppProcessLauncher.ShellResult(-1, failure.message.orEmpty())
                    }
                }
            } finally {
                launched.countDown()
            }
        }
        var interrupted = false
        while (true) {
            try {
                launched.await()
                break
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
        return result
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

    private class ActionAttempt(
        private val lease: SinglePackageProcessActionGate.Lease,
        private val detachLifecycleObserver: () -> Unit,
    ) {
        val isActive: Boolean get() = lease.isActive

        fun cancelPending() {
            lease.cancelPending()
            if (!lease.isActive) detachLifecycleObserver()
        }

        fun beginWork(): Boolean {
            val started = lease.beginWork()
            if (started || !lease.isActive) detachLifecycleObserver()
            return started
        }

        fun close() {
            lease.close()
            detachLifecycleObserver()
        }
    }
}
