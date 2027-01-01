package io.github.kwensiu.dpis.diagnostics.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import androidx.lifecycle.Lifecycle
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.diagnostics.DiagnosticActivityVisibility
import io.github.kwensiu.dpis.diagnostics.DiagnosticFinishMode
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.DiagnosticPhase
import io.github.kwensiu.dpis.diagnostics.DiagnosticSavePicker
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
import io.github.kwensiu.dpis.ui.SecondaryDestination
import java.util.concurrent.Executors

/**
 * Sole Activity-facing owner for feedback diagnostics.
 *
 * Recording, preparation UI, confirms, and package file actions stay in this module.
 */
class FeedbackDiagnosticActivitySession(
    private val activity: MainActivity,
    retained: State? = null,
    savedState: Bundle? = null,
) {
    companion object {
        private const val STATE_PENDING_SAVE = "feedback_diagnostic.pending_save"
        const val SAVE_REQUEST = 10024

        private val diagnosticPreferenceExecutor = Executors.newSingleThreadExecutor()
        private val environmentExecutor = Executors.newSingleThreadExecutor()
    }

    class State internal constructor(
        internal val session: Session,
        internal val pageRequest: FeedbackDiagnosticPageRequest?,
        internal val presentation: FeedbackDiagnosticPreparationPresentation.State?,
        internal val pendingSave: DiagnosticPackageCache.Selection?,
    )

    private val session = retained?.session ?: Session(activity.applicationContext)
    private val visibilityCallbacks = object : Application.ActivityLifecycleCallbacks {
        private val visibility = DiagnosticActivityVisibility<Activity>()

        override fun onActivityStarted(activity: Activity) = visibility.onStarted(activity)

        override fun onActivityStopped(activity: Activity) {
            if (visibility.onStopped(activity, activity.isChangingConfigurations)) session.onDpisBackgrounded()
        }

        override fun onActivityResumed(activity: Activity) {
            if (session.isRunning()) session.onDpisResumed()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityPaused(activity: Activity) {
            if (activity === this@FeedbackDiagnosticActivitySession.activity) {
                share.cancel()
                pageController.presentation()?.cancelPathCopy()
            }
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
    private val launcher = TargetAppLauncher(activity.applicationContext)
    private val packageActions = PackageActions(activity, DiagnosticPackageCache.fileOperationsExecutor) { intent ->
        activity.launchActivityForResult(intent, SAVE_REQUEST)
    }
    private val confirm = FeedbackDiagnosticConfirm(activity) {
        activity.mainWorkspaceSession.composeShell()
    }
    private val host = Host()
    private val pageController = PageController(
        activity.applicationContext,
        environmentExecutor,
        host,
    )
    private val share = MainDiagnosticShare(
        currentPage = pageController::presentation,
        readyPackage = ::resumedPackage,
        prepare = packageActions::prepareCachedDiagnosticShare,
        launch = { intent -> packageActions.launchPreparedShare(intent) { activity.startActivity(it) } },
    )
    private var pageRequest = retained?.pageRequest
    private var pendingPresentation = retained?.presentation
    private val savePicker = DiagnosticSavePicker(
        SAVE_REQUEST,
        retained?.pendingSave ?: DiagnosticPackageCache.Selection.restore(savedState?.getStringArray(STATE_PENDING_SAVE)),
        packageActions::launchSaveCachedDiagnosticPackage,
    )

    fun saveInstanceState(outState: Bundle) {
        outState.putStringArray(STATE_PENDING_SAVE, savePicker.pending?.savedState())
    }

    fun attachHost() {
        // Do not replay a retained result whose ZIP was removed while replacing the Activity.
        val completed = session.diagnosticPackage()
        if (completed != null && completed.zipFile?.isFile != true) {
            discardCompletedPackage(completed)
        }
        session.attachHost(host)
        activity.application.registerActivityLifecycleCallbacks(visibilityCallbacks)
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
        return savePicker.handleResult(requestCode) { selection ->
            if (resultCode == Activity.RESULT_OK) {
                packageActions.saveCachedDiagnosticPackage(data?.data, selection)
            }
        }
    }

    fun onDestroy(changingConfigurations: Boolean) {
        share.cancel()
        activity.application.unregisterActivityLifecycleCallbacks(visibilityCallbacks)
        pageController.detachHost()
        if (changingConfigurations) {
            session.detachHost()
        } else {
            session.shutdown()
        }
    }

    fun onMainResumed() {
        val completed = session.diagnosticPackage() ?: return
        // A user can leave cache management before a queued deletion finishes.
        DiagnosticPackageCache.fileOperationsExecutor.execute {
            if (completed.zipFile?.let(completed.selection::matches) == true) return@execute
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) discardCompletedPackage(completed)
            }
        }
    }

    private fun discardCompletedPackage(completed: ExportBuilder.DiagnosticPackage) {
        if (session.diagnosticPackage() !== completed) return
        session.clearCompletedPackage()
        pageController.presentation()?.resetForRestart()
    }

    fun retainedState() = State(
        session,
        pageRequest,
        pageController.presentation()?.state?.copy(phase = presentationPhase(session.phase())),
        savePicker.pending,
    )

    private fun launchSavePicker(diagnosticPackage: ExportBuilder.DiagnosticPackage) {
        savePicker.launch(diagnosticPackage.selection)
    }

    private fun resumedPackage(): ExportBuilder.DiagnosticPackage? {
        if (activity.isFinishing || activity.isDestroyed || activity.isChangingConfigurations ||
            activity.lifecycle.currentState != Lifecycle.State.RESUMED || session.phase() != DiagnosticPhase.READY
        ) return null
        return session.diagnosticPackage()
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
            return launcher.restartForDiagnostic(packageName)
        }

        override fun launchTargetAppForDiagnostic(packageName: String): Boolean {
            val syncError = activity.runtimeLaunchSession.syncPendingRuntimePropertiesForTargetLaunch(packageName)
            if (syncError != null) {
                DpisLog.w("Feedback diagnostic launch skipped for $packageName: $syncError")
                return false
            }
            return launcher.launchForDiagnostic(packageName)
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

        override fun openCacheManagement() {
            share.cancel()
            activity.secondaryNavigation.open(SecondaryDestination.CacheManagement)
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


        override fun diagnosticPackage(): ExportBuilder.DiagnosticPackage? =
            session.diagnosticPackage()

        override fun saveDiagnosticPackage(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            launchSavePicker(diagnosticPackage)
        }

        override fun shareDiagnosticPackage(page: FeedbackDiagnosticPreparationPresentation) {
            share.start(page, session.diagnosticPackage() ?: return)
        }


        override fun showLsposedExplanation(title: String, explanation: String) {
            confirm.showLsposedExplanation(title, explanation)
        }

        override fun copyDiagnosticPath(request: FeedbackDiagnosticPreparationPresentation.PathCopyRequest) {
            val completed = session.diagnosticPackage() ?: return
            fun isCurrent(): Boolean =
                request.isCurrent(pageController.presentation()) && resumedPackage() === completed

            if (isCurrent()) packageActions.copyFeedbackDiagnosticPath(completed.selection, ::isCurrent)
        }

        override fun runOnUiThread(action: Runnable) = activity.runOnUiThread(action)

        override fun showToast(messageResId: Int) = activity.showToast(messageResId)

        override fun shareFeedbackDiagnostic(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            share.start(null, diagnosticPackage)
        }

        override fun saveFeedbackDiagnostic(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        ) {
            launchSavePicker(diagnosticPackage)
        }
    }

}

/** Main-thread delivery belongs to this Activity only. The result sheet dismisses itself before sharing. */
internal class MainDiagnosticShare(
    private val currentPage: () -> FeedbackDiagnosticPreparationPresentation?,
    private val readyPackage: () -> ExportBuilder.DiagnosticPackage?,
    private val prepare: (DiagnosticPackageCache.Selection, (Intent?) -> Unit) -> Unit,
    private val launch: (Intent?) -> Boolean,
) {
    private inner class Request(
        private val page: FeedbackDiagnosticPreparationPresentation?,
        private val completed: ExportBuilder.DiagnosticPackage,
    ) {
        var launched = false

        fun isCurrent(): Boolean = page === currentPage() &&
            (page == null || page.state.phase == DiagnosticPhase.READY) && readyPackage() === completed
    }

    private var pending: Request? = null

    fun start(page: FeedbackDiagnosticPreparationPresentation?, completed: ExportBuilder.DiagnosticPackage) {
        if (pending?.isCurrent() == true) return
        val request = Request(page, completed)
        if (!request.isCurrent()) return
        pending = request
        prepare(completed.selection) { intent ->
            if (pending !== request || request.launched) return@prepare
            // A second tap can arrive between startActivity and the chooser pausing its host.
            if (request.isCurrent() && launch(intent)) {
                request.launched = true
            } else {
                pending = null
            }
        }
    }

    fun cancel() {
        pending = null
    }
}
