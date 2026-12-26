package io.github.kwensiu.dpis.diagnostics.ui

import android.content.Intent
import android.text.format.Formatter
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.diagnostics.DiagnosticFinishMode
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.DiagnosticPhase
import io.github.kwensiu.dpis.diagnostics.DiagnosticStartMode
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.ExportBuilder
import io.github.kwensiu.dpis.diagnostics.FeedbackDiagnosticDuration
import io.github.kwensiu.dpis.diagnostics.FeedbackDiagnosticPageRequest
import io.github.kwensiu.dpis.diagnostics.PackageActions
import io.github.kwensiu.dpis.diagnostics.Session
import io.github.kwensiu.dpis.diagnostics.device.TargetAppLauncher
import io.github.kwensiu.dpis.hooks.FontMode
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * Sole Activity-facing owner for feedback diagnostics.
 *
 * Recording, preparation UI, confirms, and package file actions stay in this module.
 */
class FeedbackDiagnosticActivitySession(
    private val activity: MainActivity,
    retained: State? = null,
    savedState: android.os.Bundle? = null,
) {
    companion object {
        const val STATE_PENDING_SAVE_FILENAME = "feedback_diagnostic.pending_save_filename"
        const val SAVE_REQUEST = 10024

        private val diagnosticPreferenceExecutor = Executors.newSingleThreadExecutor()
        private var activeInstance: WeakReference<FeedbackDiagnosticActivitySession>? = null
    }

    class State internal constructor(
        internal val session: Session,
        internal val pageRequest: FeedbackDiagnosticPageRequest?,
        internal val presentation: FeedbackDiagnosticPreparationPresentation.State?,
        internal val pendingSavePackageFileName: String?,
    )

    private val exportExecutor = Executors.newSingleThreadExecutor()
    private val session = retained?.session ?: Session(activity.applicationContext)
    private val launcher = TargetAppLauncher(activity.applicationContext)
    private val packageActions = PackageActions(activity, exportExecutor) { intent ->
        activity.launchActivityForResult(intent, SAVE_REQUEST)
    }
    private val confirm = FeedbackDiagnosticConfirm(activity) {
        activity.mainWorkspaceSession.composeShell()
    }
    private val host = Host()
    private val pageController = PageController(
        activity.applicationContext,
        exportExecutor,
        host,
    )
    private var pageRequest = retained?.pageRequest
    private var pendingPresentation = retained?.presentation
    // The package selected from history must survive the activity result round-trip.
    private var pendingSavePackage: ExportBuilder.DiagnosticPackage? = null
    private var pendingSavePackageFileName = retained?.pendingSavePackageFileName
        ?: savedState?.getString(STATE_PENDING_SAVE_FILENAME)
    private var shutdownExportExecutorAfterSaveResult = false

    fun saveInstanceState(outState: android.os.Bundle) {
        outState.putString(STATE_PENDING_SAVE_FILENAME, pendingSavePackage?.fileName ?: pendingSavePackageFileName)
    }

    fun attachHost() {
        activeInstance = WeakReference(this)
        // A deletion can finish while the old Activity is being replaced. Do not replay a
        // retained package whose cache file has already disappeared.
        session.diagnosticPackage()?.let { diagnosticPackage ->
            if (diagnosticPackage.zipFile?.exists() != true) {
                session.clearCompletedPackage()
            }
        }
        session.attachHost(host)
    }

    fun restorePage() {
        val request = pageRequest ?: return
        val state = pendingPresentation ?: return
        pendingPresentation = null
        showPreparation(request.item, request.draft)
        pageController.restoreState(state)
    }

    fun showPreparation(item: AppListItem, draft: EditorDraft) {
        if (activity.mainWorkspaceSession.composeShell() == null) return
        activity.requestDiagnosticNotificationPermissionIfNeeded()
        pageRequest = FeedbackDiagnosticPageRequest(
            item,
            draft,
            activity.resolvePackageVersionName(item.packageName),
        )
        val shown = pageController.show(
            item,
            draft,
            pageRequest!!.versionName,
        )
        if (shown == null) {
            pageRequest = null
        }
    }

    fun handleActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != SAVE_REQUEST) return false
        val selectedPackageFileName = pendingSavePackage?.fileName ?: pendingSavePackageFileName
        pendingSavePackage = null
        pendingSavePackageFileName = null
        if (resultCode == android.app.Activity.RESULT_OK && selectedPackageFileName != null) {
            exportExecutor.execute {
                val selectedPackage = DiagnosticPackageCache().list(activity.cacheDir)
                    .firstOrNull { it.file.name == selectedPackageFileName && it.file.isFile && it.file.length() > 0L }
                    ?.let { entry -> ExportBuilder.DiagnosticPackage(null, entry.file.name, entry.file, entry.file.length(), emptyList()) }
                activity.runOnUiThread {
                        if (selectedPackage == null) {
                            activity.showToast(R.string.feedback_diagnostic_save_failed)
                        } else {
                            packageActions.saveFeedbackDiagnosticZip(data?.data, selectedPackage)
                        }
                        if (shutdownExportExecutorAfterSaveResult) {
                            shutdownExportExecutorAfterSaveResult = false
                            shutdownExportExecutor()
                        }
                    }
            }
        } else if (shutdownExportExecutorAfterSaveResult) {
            shutdownExportExecutorAfterSaveResult = false
            shutdownExportExecutor()
        }
        return true
    }

    fun onDestroy(changingConfigurations: Boolean) {
        pageController.detachHost()
        if (changingConfigurations) {
            session.detachHost()
        } else {
            session.shutdown()
            if (pendingSavePackageFileName != null) {
                // The cache lookup and the actual copy are two executor submissions. Keep
                // the executor accepting work until the lookup has queued the copy task.
                shutdownExportExecutorAfterSaveResult = true
            } else {
                shutdownExportExecutor()
            }
        }
    }

    private fun shutdownExportExecutor() {
        if (!exportExecutor.isShutdown) {
            exportExecutor.shutdown()
        }
    }

    private fun invalidateDeletedPackage(file: java.io.File) {
        pageController.presentation()?.invalidatePackageIf(file)
        if (session.diagnosticPackage()?.zipFile?.absolutePath == file.absolutePath) {
            session.clearCompletedPackage()
        }
    }

    fun onDpisForegroundResumed() {
        if (session.isRunning()) {
            session.onDpisResumed()
        }
    }

    fun onDpisBackgrounded() {
        if (!activity.isChangingConfigurations) session.onDpisBackgrounded()
    }

    fun retainedState() = State(
        session,
        pageRequest,
        pageController.presentation()?.state?.copy(phase = presentationPhase(session.phase())),
        pendingSavePackage?.fileName,
    )

    private fun launchSavePicker(diagnosticPackage: ExportBuilder.DiagnosticPackage) {
        pendingSavePackage = diagnosticPackage
        pendingSavePackageFileName = diagnosticPackage.fileName
        packageActions.launchSaveFeedbackDiagnosticPicker(diagnosticPackage)
    }

    private fun requireHookConfigStore(): DpisConfigStore =
        checkNotNull(activity.hookConfigStore)


    private fun presentationPhase(phase: DiagnosticPhase): DiagnosticPhase =
        when (phase) {
            DiagnosticPhase.CAPTURING -> DiagnosticPhase.CAPTURING
            DiagnosticPhase.FINISHING -> DiagnosticPhase.FINISHING
            DiagnosticPhase.PACKAGING -> DiagnosticPhase.PACKAGING
            DiagnosticPhase.READY -> DiagnosticPhase.READY
            DiagnosticPhase.FAILED -> DiagnosticPhase.FAILED
            DiagnosticPhase.IDLE,
            DiagnosticPhase.PREPARING,
            DiagnosticPhase.CANCELLED -> DiagnosticPhase.PREPARING
        }

    private fun dismissPage() {
        pageController.clear()
        session.clearCompletedPackage()
        pageRequest = null
        activity.mainWorkspaceSession.composeShell()?.dismissDiagnosticPreparation()
    }

    private fun showReady(diagnosticPackage: ExportBuilder.DiagnosticPackage?) {
        if (diagnosticPackage == null) return
        val presentation = pageController.presentation()
        if (presentation == null) {
            ResultSheet(activity, host).show(diagnosticPackage)
            return
        }
        presentation.showReady(
            diagnosticPackage.fileName,
            packageActions.feedbackDiagnosticSharedCachePath(diagnosticPackage),
            activity.getString(
                R.string.feedback_diagnostic_package_metadata,
                FeedbackDiagnosticDuration.format(diagnosticPackage.result!!.durationMs),
                Formatter.formatFileSize(activity, diagnosticPackage.zipSizeBytes),
            ),
            diagnosticPackage.entries.map { entry ->
                FeedbackDiagnosticPreparationPresentation.OutputEntry(
                    entry.name,
                    if (entry.hasLineCount) {
                        activity.resources.getQuantityString(
                            R.plurals.feedback_diagnostic_result_entry_meta,
                            entry.lineCount,
                            entry.lineCount,
                            Formatter.formatFileSize(activity, entry.byteCount.toLong()),
                        )
                    } else {
                        Formatter.formatFileSize(activity, entry.byteCount.toLong())
                    },
                )
            },
        )
    }

    private inner class Host : Session.Host, PageController.Host, ResultSheet.Host {
        override fun restartTargetAppForDiagnostic(packageName: String): Boolean {
            val syncError = activity.runtimeLaunchSession.syncPendingRuntimePropertiesForTargetLaunch(packageName)
            if (syncError != null) {
                DpisLog.w("Feedback diagnostic restart skipped for $packageName: $syncError")
                return false
            }
            val launched = launcher.restartForDiagnostic(packageName)
            if (launched) session.onTargetAppLaunchSucceeded()
            return launched
        }

        override fun launchTargetAppForDiagnostic(packageName: String): Boolean {
            val syncError = activity.runtimeLaunchSession.syncPendingRuntimePropertiesForTargetLaunch(packageName)
            if (syncError != null) {
                DpisLog.w("Feedback diagnostic launch skipped for $packageName: $syncError")
                return false
            }
            val launched = launcher.launchForDiagnostic(packageName)
            if (launched) session.onTargetAppLaunchSucceeded()
            return launched
        }

        override fun systemHooksEnabled(): Boolean =
            activity.startupSession.isSystemHookEnabledFromStore

        override fun probeHooksEnabled(): Boolean =
            HookRuntimePolicy.fromStore(activity.hookConfigStore).probeHooksEnabled

        override fun notificationPermissionGranted(): Boolean =
            activity.diagnosticNotificationPermissionGranted()

        override fun hookPlanDiagnostics(packageName: String?): Coordinator.Host.HookPlanDiagnostics? {
            val store = activity.hookConfigStore ?: return null
            val plan =
                io.github.kwensiu.dpis.diagnostics.DiagnosticHookPlanResolver.resolve(store, packageName)
                    ?: return null
            return Coordinator.Host.HookPlanDiagnostics(
                viewportHandlingEnabled = plan.viewportEnabled,
                fontHandlingEnabled = plan.fontMode != FontMode.OFF,
                resourcesImplRouteEnabled = plan.resourcesImplHookEnabled,
                resourcesReadRouteEnabled = plan.resourcesReadHooksEnabled,
                resolvedViewportMode = plan.resolvedViewportMode,
            )
        }

        override fun onTargetAppLaunchSucceeded() {
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.hostWiringSession.composeAppEditorController?.close()
            }
        }

        override fun onRecordingStarted(startedAtElapsedMillis: Long) {
            pageController.markStartupSucceeded()
            pageController.presentation()?.markRecording(startedAtElapsedMillis)
            activity.showToast(R.string.feedback_diagnostic_started)
        }
        override fun onFinishing() {
            pageController.presentation()?.markStopping()
        }


        override fun onStartUnavailable(rootRequired: Boolean) {
            pageController.markStartupFailed()
            pageController.presentation()?.markStartFailed()
            activity.showToast(
                if (rootRequired) {
                    R.string.feedback_diagnostic_root_required
                } else {
                    R.string.feedback_diagnostic_unavailable
                },
            )
        }

        override fun onPackagingStarted() {
            pageController.presentation()?.markPackaging()
        }

        override fun onPackageReady(diagnosticPackage: ExportBuilder.DiagnosticPackage) {
            showReady(diagnosticPackage)
        }

        override fun onPackagingFailed() {
            pageController.markStartupFailed()
            pageController.presentation()?.resetForRestart()
            activity.showToast(R.string.feedback_diagnostic_save_failed)
        }

        override fun onDiagnosticCancelled() {
            pageController.markStartupFailed()
            pageController.presentation()?.resetForRestart()
        }

        override fun onAutoFinished() {
            activity.showToast(R.string.feedback_diagnostic_auto_finished)
        }

        override fun showDiagnosticPreparation(
            presentation: FeedbackDiagnosticPreparationPresentation,
        ) {
            activity.mainWorkspaceSession.composeShell()?.showDiagnosticPreparation(presentation)
        }

        override fun onBackRequested() {
            when (session.phase()) {
                DiagnosticPhase.CAPTURING -> {
                    pageController.presentation()?.rejectBackWhileRecording()
                    activity.showToast(R.string.feedback_diagnostic_stop_before_leaving)
                }
                DiagnosticPhase.FINISHING,
                DiagnosticPhase.PACKAGING -> {
                    // Keep the originating page attached until its package is ready; otherwise
                    // a newly opened page could display the previous request's result.
                    activity.showToast(R.string.feedback_diagnostic_packaging_keep_foreground)
                }
                DiagnosticPhase.PREPARING -> {
                    // Startup is asynchronous. Keep the page so the stop action remains reachable.
                }
                else -> confirm.onPageBack { dismissPage() }
            }
        }

        override fun diagnosticPhase(): DiagnosticPhase = session.phase()

        override fun diagnosticActionSettings(): PageController.DiagnosticActionSettings {
            val config = requireHookConfigStore()
            return PageController.DiagnosticActionSettings(
                restartAppEnabled = config.diagnosticRestartAppEnabled,
                backToStopEnabled = config.diagnosticBackToStopEnabled,
                durationEnabled = config.diagnosticDurationEnabled,
                durationSeconds = config.diagnosticDurationSeconds,
            )
        }

        override fun setDiagnosticRestartAppEnabled(enabled: Boolean) {
            val store = requireHookConfigStore()
            diagnosticPreferenceExecutor.execute {
                if (!store.setDiagnosticRestartAppEnabled(enabled)) activity.runOnUiThread { activity.showToast(R.string.feedback_diagnostic_save_failed) }
            }
        }

        override fun setDiagnosticBackToStopEnabled(enabled: Boolean) {
            val store = requireHookConfigStore()
            diagnosticPreferenceExecutor.execute {
                if (!store.setDiagnosticBackToStopEnabled(enabled)) activity.runOnUiThread { activity.showToast(R.string.feedback_diagnostic_save_failed) }
            }
        }

        override fun setDiagnosticDurationEnabled(enabled: Boolean) {
            val store = requireHookConfigStore()
            diagnosticPreferenceExecutor.execute {
                if (!store.setDiagnosticDurationEnabled(enabled)) activity.runOnUiThread { activity.showToast(R.string.feedback_diagnostic_save_failed) }
            }
        }

        override fun setDiagnosticDurationSeconds(seconds: Int) {
            val store = requireHookConfigStore()
            diagnosticPreferenceExecutor.execute {
                if (!store.setDiagnosticDurationSeconds(seconds)) activity.runOnUiThread { activity.showToast(R.string.feedback_diagnostic_save_failed) }
            }
        }


        override fun startDiagnostic(
            item: AppListItem,
            draft: EditorDraft,
            versionName: String,
            durationEnabled: Boolean,
            durationSeconds: Int,
            perfettoEnabled: Boolean,
            startMode: DiagnosticStartMode,
            finishMode: DiagnosticFinishMode,
        ): Boolean = session.start(
            Coordinator.Request.fromPersisted(
                item,
                draft,
                versionName,
                requireHookConfigStore(),
            ),
            durationEnabled,
            durationSeconds,
            perfettoEnabled,
            startMode,
            finishMode,
        )

        override fun stopDiagnostic(): Boolean = session.finishForManualStop()

        override fun cachedDiagnosticPackages(): List<DiagnosticPackageCache.Entry> =
            DiagnosticPackageCache().list(activity.cacheDir)

        override fun saveCachedDiagnosticPackage(entry: DiagnosticPackageCache.Entry) {
            val diagnosticPackage = ExportBuilder.DiagnosticPackage(
                result = null,
                fileName = entry.file.name,
                zipFile = entry.file,
                zipSizeBytes = entry.file.length(),
                entries = emptyList(),
            )
            launchSavePicker(diagnosticPackage)
        }

        override fun shareCachedDiagnosticPackage(entry: DiagnosticPackageCache.Entry) {
            packageActions.shareCachedDiagnosticPackage(entry.file)
        }

        override fun deleteCachedDiagnosticPackage(entry: DiagnosticPackageCache.Entry) {
            val requestingPresentation = pageController.presentation()
            val sharedPackage = ExportBuilder.DiagnosticPackage(
                result = null,
                fileName = entry.file.name,
                zipFile = entry.file,
                zipSizeBytes = entry.file.length(),
                entries = emptyList(),
            )
            val sharedFile = java.io.File(packageActions.feedbackDiagnosticSharedCachePath(sharedPackage))
            exportExecutor.execute {
                val deleted = (!entry.file.exists() || entry.file.delete()) &&
                    (!sharedFile.exists() || sharedFile.delete())
                activity.runOnUiThread {
                    if (deleted) {
                        (activeInstance?.get() ?: this@FeedbackDiagnosticActivitySession).invalidateDeletedPackage(entry.file)
                    }
                    if (!deleted) {
                        activity.showToast(R.string.feedback_diagnostic_save_failed)
                    } else if (pageController.presentation() !== requestingPresentation) {
                        // The retained session may now be attached to a replacement Activity.
                        pageController.presentation()?.invalidatePackageIf(entry.file)
                    }
                }
            }
        }

        override fun diagnosticPackage(): ExportBuilder.DiagnosticPackage? =
            session.diagnosticPackage()

        override fun saveDiagnosticPackage(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            launchSavePicker(diagnosticPackage)
        }

        override fun shareDiagnosticPackage(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            packageActions.shareFeedbackDiagnostic(diagnosticPackage)
        }


        override fun showLsposedExplanation(title: String, explanation: String) {
            confirm.showLsposedExplanation(title, explanation)
        }

        override fun copyDiagnosticPath(path: String?) {
            packageActions.copyFeedbackDiagnosticPath(path)
        }

        override fun runOnUiThread(action: Runnable) = activity.runOnUiThread(action)

        override fun showToast(messageResId: Int) = activity.showToast(messageResId)

        override fun shareFeedbackDiagnostic(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            packageActions.shareFeedbackDiagnostic(diagnosticPackage)
        }

        override fun saveFeedbackDiagnostic(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            launchSavePicker(diagnosticPackage)
        }
    }

}
