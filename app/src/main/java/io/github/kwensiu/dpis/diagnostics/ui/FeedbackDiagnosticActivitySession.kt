package io.github.kwensiu.dpis.diagnostics.ui

import android.content.Intent
import android.text.format.Formatter
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.diagnostics.DiagnosticPhase
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.ExportBuilder
import io.github.kwensiu.dpis.diagnostics.FeedbackDiagnosticDuration
import io.github.kwensiu.dpis.diagnostics.FeedbackDiagnosticPageRequest
import io.github.kwensiu.dpis.diagnostics.PackageActions
import io.github.kwensiu.dpis.diagnostics.Session
import io.github.kwensiu.dpis.diagnostics.device.TargetAppLauncher
import io.github.kwensiu.dpis.hooks.FontMode
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import java.util.concurrent.Executors

/**
 * Sole Activity-facing owner for feedback diagnostics.
 *
 * Recording, preparation UI, confirms, and package file actions stay in this module.
 */
class FeedbackDiagnosticActivitySession(
    private val activity: MainActivity,
    retained: State? = null,
) {
    class State internal constructor(
        internal val session: Session,
        internal val pageRequest: FeedbackDiagnosticPageRequest?,
        internal val presentation: FeedbackDiagnosticPreparationPresentation.State?,
    )

    private val exportExecutor = Executors.newSingleThreadExecutor()
    private val session = retained?.session ?: Session(activity.applicationContext)
    private val launcher = TargetAppLauncher(activity)
    private val packageActions = PackageActions(activity, exportExecutor) { intent ->
        activity.launchActivityForResult(intent, SAVE_REQUEST)
    }
    private val confirm = FeedbackDiagnosticConfirm(
        activity,
        { activity.mainWorkspaceSession.composeShell() },
        { session },
    )
    private val host = Host()
    private val pageController = PageController(
        activity.applicationContext,
        exportExecutor,
        host,
    )
    private var pageRequest = retained?.pageRequest
    private var pendingPresentation = retained?.presentation

    fun attachHost() {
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
        if (requestCode != SAVE_REQUEST
            || resultCode != android.app.Activity.RESULT_OK
            || data?.data == null
        ) {
            return false
        }
        packageActions.saveFeedbackDiagnosticZip(data.data, session.diagnosticPackage())
        return true
    }

    fun onDestroy(changingConfigurations: Boolean) {
        pageController.detachHost()
        if (changingConfigurations) {
            session.detachHost()
        } else {
            session.shutdown()
            exportExecutor.shutdownNow()
        }
    }

    fun onDpisForegroundResumed() {
        if (session.isRunning()) {
            session.onDpisResumed()
        }
    }

    fun retainedState() = State(
        session,
        pageRequest,
        pageController.presentation()?.state?.let { state ->
            state.copy(phase = presentationPhase(session.phase()))
        },
    )

    private fun requireHookConfigStore(): DpisConfigStore =
        checkNotNull(activity.hookConfigStore)

    private fun persistComposeEditor(item: AppListItem, draft: EditorDraft): Boolean {
        val workflow = activity.hostWiringSession.composeAppEditorSaveWorkflow ?: return false
        if (!workflow.save(item, draft)) {
            return false
        }
        activity.hostWiringSession.composeAppEditorController?.markSaved(draft)
        return true
    }

    private fun hasStateToClear(): Boolean =
        session.phase() != DiagnosticPhase.IDLE ||
            session.diagnosticPackage() != null

    private fun presentationPhase(phase: DiagnosticPhase): DiagnosticPhase =
        when (phase) {
            DiagnosticPhase.CAPTURING -> DiagnosticPhase.CAPTURING
            DiagnosticPhase.FINISHING,
            DiagnosticPhase.PACKAGING -> DiagnosticPhase.PACKAGING
            DiagnosticPhase.READY -> DiagnosticPhase.READY
            DiagnosticPhase.FAILED -> DiagnosticPhase.FAILED
            DiagnosticPhase.IDLE,
            DiagnosticPhase.PREPARING,
            DiagnosticPhase.CANCELLED -> DiagnosticPhase.PREPARING
        }

    private fun dismissPage() {
        pageController.clear()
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
            if (launched) {
                activity.hostWiringSession.composeAppEditorController?.close()
            }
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

        override fun onRecordingStarted() {
            pageController.presentation()?.markRecording()
            activity.showToast(R.string.feedback_diagnostic_started)
        }

        override fun onStartUnavailable(rootRequired: Boolean) {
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
            pageController.presentation()?.showPackagingFailed()
            activity.showToast(R.string.feedback_diagnostic_save_failed)
        }

        override fun onDiagnosticCancelled() {
            pageController.presentation()?.resetForRestart()
        }

        override fun onAutoFinished() {
            activity.showToast(R.string.feedback_diagnostic_auto_finished)
        }

        override fun canShowDiagnosticPage(): Boolean =
            activity.mainWorkspaceSession.composeShell() != null

        override fun showDiagnosticPreparation(
            presentation: FeedbackDiagnosticPreparationPresentation,
        ) {
            activity.mainWorkspaceSession.composeShell()?.showDiagnosticPreparation(presentation)
        }

        override fun showFallbackConfirmation(item: AppListItem, draft: EditorDraft) {
            confirm.startFromComposeEditor(
                item,
                { persistComposeEditor(item, draft) },
                draft,
                activity.resolvePackageVersionName(item.packageName),
                requireHookConfigStore(),
            )
        }

        override fun onBackRequested() {
            confirm.onPageBack(
                hasStateToClear(),
                { dismissPage() },
                { session.cancel() },
            )
        }

        override fun saveAppConfig(item: AppListItem, draft: EditorDraft): Boolean =
            persistComposeEditor(item, draft)

        override fun startDiagnostic(
            item: AppListItem,
            draft: EditorDraft,
            versionName: String,
            durationEnabled: Boolean,
            durationSeconds: Int,
            perfettoEnabled: Boolean,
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
        )

        override fun diagnosticPackage(): ExportBuilder.DiagnosticPackage? =
            session.diagnosticPackage()

        override fun saveDiagnosticPackage(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            packageActions.launchSaveFeedbackDiagnosticPicker(diagnosticPackage)
        }

        override fun shareDiagnosticPackage(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            packageActions.shareFeedbackDiagnostic(diagnosticPackage)
        }

        override fun discardDiagnostic() {
            session.cancel()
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
            packageActions.launchSaveFeedbackDiagnosticPicker(diagnosticPackage)
        }
    }

    companion object {
        const val SAVE_REQUEST = 10024
    }
}
