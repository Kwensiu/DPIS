package io.github.kwensiu.dpis.quickconfig.ui

import android.app.Activity
import android.content.Intent
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.diagnostics.ExportBuilder
import io.github.kwensiu.dpis.diagnostics.ExportBuilder.DiagnosticPackage
import io.github.kwensiu.dpis.diagnostics.PackageActions
import io.github.kwensiu.dpis.diagnostics.device.TargetAppLauncher
import io.github.kwensiu.dpis.diagnostics.device.PerfettoTrace
import io.github.kwensiu.dpis.diagnostics.ui.LogGate
import io.github.kwensiu.dpis.diagnostics.ui.PackagingDialog
import io.github.kwensiu.dpis.diagnostics.ui.ResultSheet
import io.github.kwensiu.dpis.quickconfig.DiagnosticLaunchPolicy
import io.github.kwensiu.dpis.quickconfig.QuickConfigActivity
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.ui.dialog.ComposeOverlay
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Owns Quick Config feedback-diagnostic start, packaging, and result-file actions.
 */
internal class QuickConfigDiagnosticSession(
    private val activity: QuickConfigActivity,
    private val syncRuntimeForLaunch: (String?) -> String?,
    private val currentDraft: () -> EditorDraft? = { null },
) {
    private val launcher = TargetAppLauncher(activity)
    private val exportBuilder = ExportBuilder(activity)
    private val exportExecutor = Executors.newSingleThreadExecutor()
    private val packageActions = PackageActions(activity, exportExecutor) { intent ->
        @Suppress("DEPRECATION")
        activity.startActivityForResult(intent, SAVE_REQUEST)
    }
    private val coordinator = Coordinator(createHost())
    private var resumed = false
    private var pendingResult: Coordinator.Result? = null
    private var pendingPackage: DiagnosticPackage? = null
    private var packagingDialog: ComposeOverlay? = null
    private val runtimeSyncFailure = AtomicReference<String?>()

    fun onResume() {
        resumed = true
        coordinator.onDpisResumed()
        maybeShowPendingResult()
    }

    fun onStop() {
        resumed = false
        if (!activity.isChangingConfigurations) {
            coordinator.onDpisBackgrounded()
        }
    }

    fun onDestroy() {
        dismissPackagingDialog()
        coordinator.shutdown()
        exportExecutor.shutdownNow()
    }

    fun handleActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != SAVE_REQUEST ||
            resultCode != Activity.RESULT_OK ||
            data?.data == null
        ) {
            return false
        }
        packageActions.saveFeedbackDiagnosticZip(data.data, pendingPackage)
        pendingPackage = null
        return true
    }

    fun start(item: AppListItem, draft: EditorDraft?) {
        if (LogGate.isEnabled(activity)) {
            showStartConfirmation(item, draft)
            return
        }
        activity.presentation?.show(
            QuickConfigDialog.EnableLogs {
                if (LogGate.enable(activity)) {
                    showStartConfirmation(item, draft)
                } else {
                    activity.showToast(R.string.system_settings_save_failed)
                }
            },
        )
    }


    private fun showStartConfirmation(item: AppListItem, draft: EditorDraft?) {
        activity.presentation?.show(
            QuickConfigDialog.FeedbackStart(
                activity.getString(R.string.feedback_diagnostic_confirm_message, item.label),
                activity.getString(R.string.feedback_diagnostic_start_recording_button),
            ) {
                runtimeSyncFailure.set(null)
                val started = coordinator.start(
                    Coordinator.Request.fromPersisted(
                        item,
                        currentDraft()?.takeIf { it.packageName == item.packageName } ?: draft,
                        activity.resolvePackageVersionName(item.packageName),
                        activity.hookConfigStore,
                    ),
                    PerfettoTrace.SAFE_CAPTURE_DURATION_MS,
                    io.github.kwensiu.dpis.diagnostics.DiagnosticStartMode.RESTART_TARGET,
                )
                if (!started) {
                    activity.showToast(R.string.feedback_diagnostic_unavailable)
                }
            },
        )
    }

    private fun maybeShowPendingResult() {
        val diagnosticPackage = pendingPackage
        if (diagnosticPackage != null && resumed) {
            pendingPackage = null
            dismissPackagingDialog()
            showResultSheet(diagnosticPackage)
            return
        }
        val result = pendingResult
        if (result == null || !resumed) {
            return
        }
        pendingResult = null
        showPackagingDialog()
        exportExecutor.execute {
            val built = try {
                exportBuilder.buildPackage(result)
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                null
            }
            activity.runOnUiThread {
                dismissPackagingDialog()
                if (built == null) {
                    activity.showToast(R.string.feedback_diagnostic_save_failed)
                } else if (!resumed) {
                    pendingPackage = built
                } else {
                    showResultSheet(built)
                }
            }
        }
    }

    private fun showResultSheet(diagnosticPackage: DiagnosticPackage) {
        ResultSheet(
            activity,
            object : ResultSheet.Host {
                override fun shareFeedbackDiagnostic(diagnosticPackage: DiagnosticPackage) {
                    packageActions.shareFeedbackDiagnostic(diagnosticPackage)
                }

                override fun saveFeedbackDiagnostic(diagnosticPackage: DiagnosticPackage) {
                    pendingPackage = diagnosticPackage
                    packageActions.launchSaveFeedbackDiagnosticPicker(diagnosticPackage)
                }
            },
        ).show(diagnosticPackage)
    }

    private fun showPackagingDialog() {
        dismissPackagingDialog()
        packagingDialog = PackagingDialog.show(activity)
    }

    private fun dismissPackagingDialog() {
        packagingDialog?.dismiss()
        packagingDialog = null
    }

    private fun createHost(): Coordinator.Host = object : Coordinator.Host {
        override fun restartTargetAppForDiagnostic(packageName: String?): Boolean =
            DiagnosticLaunchPolicy.launchAfterRuntimeSync(
                syncRuntime = { syncRuntimeForLaunch(packageName) },
                launch = { launcher.restartForDiagnostic(packageName) },
                onSyncFailure = runtimeSyncFailure::set,
            )
        override fun launchTargetAppForDiagnostic(packageName: String?): Boolean =
            DiagnosticLaunchPolicy.launchAfterRuntimeSync(
                syncRuntime = { syncRuntimeForLaunch(packageName) },
                launch = { launcher.launchForDiagnostic(packageName) },
                onSyncFailure = runtimeSyncFailure::set,
            )

        override fun dpisPackageName(): String? = activity.packageName

        override fun diagnosticCacheDirectory(): String = activity.cacheDir.absolutePath

        override fun rootAccess(): RootAccessProbe.Result = RootAccessProbe.cachedResult()

        override fun systemHooksEnabled(): Boolean = activity.isSystemHookEnabled

        override fun currentTimeMillis(): Long = System.currentTimeMillis()

        override fun onFeedbackDiagnosticStarted() {
            activity.showToast(R.string.feedback_diagnostic_started)
            coordinator.scheduleFinishAfterDelay(PerfettoTrace.SAFE_CAPTURE_DURATION_MS)
        }

        override fun onFeedbackDiagnosticUnavailable() {
            val syncFailure = runtimeSyncFailure.getAndSet(null)
            if (syncFailure == null) {
                activity.showToast(R.string.feedback_diagnostic_unavailable)
            } else {
                activity.showToastMessage(syncFailure)
            }
        }

        override fun onFeedbackDiagnosticRootRequired() {
            activity.showToast(R.string.feedback_diagnostic_root_required)
        }

        override fun onFeedbackDiagnosticFinished(result: Coordinator.Result?) {
            pendingResult = result
            maybeShowPendingResult()
        }
    }

    companion object {
        private const val SAVE_REQUEST = 20024
    }
}
