package io.github.kwensiu.dpis.diagnostics.ui

import android.content.Context
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticFinishMode
import io.github.kwensiu.dpis.diagnostics.DiagnosticPhase
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.DiagnosticStartMode
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.diagnostics.ExportBuilder
import io.github.kwensiu.dpis.diagnostics.device.LsposedLogReader
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.settings.AppLocaleManager
import java.util.concurrent.ExecutorService

/** Coordinates construction and environment updates for the diagnostic preparation page. */
class PageController(
    context: Context,
    private val executor: ExecutorService,
    host: Host,
) {
    // Keep the lightweight application context, but apply the same app-level locale as the page.
    private val context = AppLocaleManager.wrap(context.applicationContext)
    private var host: Host? = host
    private var presentation: FeedbackDiagnosticPreparationPresentation? = null
    private var currentVersionName: String = ""
    private var startupPending = false
    private var rootAvailable = false

    data class DiagnosticActionSettings(
        val restartAppEnabled: Boolean,
        val backToStopEnabled: Boolean,
        val durationEnabled: Boolean,
        val durationSeconds: Int,
    )

    interface Host {
        fun showDiagnosticPreparation(
            presentation: FeedbackDiagnosticPreparationPresentation,
        )

        fun onBackRequested()

        fun diagnosticActionSettings(): DiagnosticActionSettings

        fun diagnosticPhase(): DiagnosticPhase

        fun setDiagnosticRestartAppEnabled(enabled: Boolean)

        fun setDiagnosticBackToStopEnabled(enabled: Boolean)

        fun setDiagnosticDurationEnabled(enabled: Boolean)

        fun setDiagnosticDurationSeconds(seconds: Int)

        fun startDiagnostic(
            item: AppListItem,
            draft: EditorDraft,
            versionName: String,
            durationEnabled: Boolean,
            durationSeconds: Int,
            perfettoEnabled: Boolean,
            startMode: DiagnosticStartMode,
            finishMode: DiagnosticFinishMode,
        ): Boolean

        fun stopDiagnostic(): Boolean

        fun diagnosticPackage(): ExportBuilder.DiagnosticPackage?
        fun cachedDiagnosticPackages(): List<DiagnosticPackageCache.Entry>
        fun saveCachedDiagnosticPackage(entry: DiagnosticPackageCache.Entry)
        fun shareCachedDiagnosticPackage(entry: DiagnosticPackageCache.Entry)
        fun deleteCachedDiagnosticPackage(entry: DiagnosticPackageCache.Entry)

        fun saveDiagnosticPackage(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        )

        fun shareDiagnosticPackage(
            diagnosticPackage: ExportBuilder.DiagnosticPackage,
        )

        fun showLsposedExplanation(title: String, explanation: String)

        fun copyDiagnosticPath(path: String?)

        fun runOnUiThread(action: Runnable)

        fun showToast(messageResId: Int)
    }

    fun presentation(): FeedbackDiagnosticPreparationPresentation? = presentation

    fun clear() {
        presentation = null
    }

    /** Releases the Activity-backed host before the owning Activity is destroyed. */
    fun detachHost() {
        presentation = null
        host = null
    }

    fun show(
        item: AppListItem,
        draft: EditorDraft,
        versionName: String,
    ): FeedbackDiagnosticPreparationPresentation? {
        val host = host ?: return null
        currentVersionName = versionName
        val actionSettings = host.diagnosticActionSettings()
        startupPending = host.diagnosticPhase() == DiagnosticPhase.PREPARING
        rootAvailable = RootAccessProbe.cachedResult().status == RootAccessProbe.Status.AVAILABLE
        val initialState = FeedbackDiagnosticPreparationPresentation.State(
            item.label,
            item.packageName,
            item.icon,
            versionName,
            feedbackDiagnosticRootStatus(),
            context.getString(R.string.feedback_diagnostic_log_session_enabled),
            context.getString(R.string.feedback_diagnostic_lsposed_checking),
            0,
            context.getString(R.string.feedback_diagnostic_lsposed_checking_message),
            RootAccessProbe.cachedResult().status == RootAccessProbe.Status.AVAILABLE,
            DiagnosticPhase.PREPARING,
            "",
            "",
            "",
            emptyList(),
            actionSettings.durationEnabled,
            actionSettings.durationSeconds,
            false,
            actionSettings.restartAppEnabled,
            actionSettings.backToStopEnabled,
        )
        val created = FeedbackDiagnosticPreparationPresentation(
            initialState,
            onBack = {
                host.onBackRequested()
            },
            onStart = {
                startDiagnostic(item, draft)
            },
            onStop = {
                stopDiagnostic()
            },
            onSave = {
                host.diagnosticPackage()?.let(host::saveDiagnosticPackage)
            },
            onShare = {
                host.diagnosticPackage()?.let(host::shareDiagnosticPackage)
            },
            onRefreshRootPermission = {
                presentation?.let { current ->
                    refreshEnvironment(
                        current,
                        current.lsposedAvailabilityCode()
                                == LsposedLogReader.Availability.NO_PERMISSION.ordinal + 1,
                    )
                }
            },
            onRefreshLsposedAvailability = {
                refreshLsposedAvailability(presentation)
            },
            onExplainLsposedUnavailable = {
                presentation?.let { current ->
                    host.showLsposedExplanation(
                        current.lsposedStatus(),
                        current.lsposedExplanation(),
                    )
                }
            },
            onCopyPackagePath = host::copyDiagnosticPath,
            onRestartAppChanged = host::setDiagnosticRestartAppEnabled,
            onBackToStopChanged = host::setDiagnosticBackToStopEnabled,
            onDurationEnabledChanged = host::setDiagnosticDurationEnabled,
            onDurationSecondsChanged = host::setDiagnosticDurationSeconds,
            onRefreshCachedPackages = { deliver ->
                val requestingPage = presentation
                executor.execute {
                    val packages = host.cachedDiagnosticPackages()
                    host.runOnUiThread(Runnable {
                        if (this.host === host && presentation === requestingPage) {
                            deliver(packages)
                        }
                    })
                }
            },
            onCachedPackageAction = { entry, action ->
                when (action) {
                    FeedbackDiagnosticPreparationPresentation.CachedPackageAction.SAVE ->
                        host.saveCachedDiagnosticPackage(entry)
                    FeedbackDiagnosticPreparationPresentation.CachedPackageAction.SHARE ->
                        host.shareCachedDiagnosticPackage(entry)
                    FeedbackDiagnosticPreparationPresentation.CachedPackageAction.DELETE ->
                        host.deleteCachedDiagnosticPackage(entry)
                }
            },
        )
        presentation = created
        created.setStartEnabled(rootAvailable && !startupPending)
        host.showDiagnosticPreparation(created)
        refreshEnvironment(created, refreshLsposed = true)
        return created
    }

    fun restoreState(state: FeedbackDiagnosticPreparationPresentation.State?) {
        if (state != null) {
            presentation?.show(state)
        }
    }

    fun refreshEnvironment(
        target: FeedbackDiagnosticPreparationPresentation?,
        refreshLsposed: Boolean,
    ) {
        if (target == null) {
            return
        }
        val logStatus = context.getString(R.string.feedback_diagnostic_log_session_enabled)
        val lsposedStatus = if (refreshLsposed) {
            context.getString(R.string.feedback_diagnostic_lsposed_checking)
        } else {
            target.lsposedStatus()
        }
        val lsposedAvailabilityCode = if (refreshLsposed) {
            0
        } else {
            target.lsposedAvailabilityCode()
        }
        val lsposedExplanation = if (refreshLsposed) {
            context.getString(R.string.feedback_diagnostic_lsposed_checking_message)
        } else {
            target.lsposedExplanation()
        }
        target.updateEnvironment(
            context.getString(R.string.feedback_diagnostic_root_checking),
            logStatus,
            lsposedStatus,
            lsposedAvailabilityCode,
            lsposedExplanation,
            false,
        )
        RootAccessProbe.refreshAsync { result ->
            executor.execute {
                val rootAccess = result ?: RootAccessProbe.Result.unavailable()
                val availabilityResult = if (refreshLsposed &&
                    rootAccess.status == RootAccessProbe.Status.AVAILABLE
                ) {
                    LsposedLogReader.readLsposedAvailability()
                } else {
                    null
                }
                val availability = if (refreshLsposed &&
                    rootAccess.status == RootAccessProbe.Status.AVAILABLE
                ) {
                    LsposedLogReader.availability(availabilityResult)
                } else if (refreshLsposed) {
                    LsposedLogReader.Availability.NO_PERMISSION
                } else {
                    LsposedLogReader.Availability.values()[
                        (lsposedAvailabilityCode - 1).coerceAtLeast(0)
                    ]
                }
                host?.runOnUiThread {
                    if (presentation !== target) {
                        return@runOnUiThread
                    }
                    rootAvailable = rootAccess.status == RootAccessProbe.Status.AVAILABLE
                    target.updateEnvironment(
                        feedbackDiagnosticRootStatus(),
                        logStatus,
                        context.getString(feedbackDiagnosticLsposedStatusRes(availability)),
                        availability.ordinal + 1,
                        feedbackDiagnosticLsposedExplanation(availability),
                        rootAvailable && !startupPending,
                    )
                }
            }
        }
    }

    fun refreshLsposedAvailability(
        target: FeedbackDiagnosticPreparationPresentation?,
    ) {
        if (target == null) {
            return
        }
        target.updateEnvironment(
            target.rootStatus(),
            target.logStatus(),
            context.getString(R.string.feedback_diagnostic_lsposed_checking),
            0,
            context.getString(R.string.feedback_diagnostic_lsposed_checking_message),
            target.isStartEnabled(),
        )
        RootAccessProbe.refreshAsync { result ->
            executor.execute {
                val rootAccess = result ?: RootAccessProbe.Result.unavailable()
                val availabilityResult =
                    if (rootAccess.status == RootAccessProbe.Status.AVAILABLE) {
                        LsposedLogReader.readLsposedAvailability()
                    } else {
                        null
                    }
                val availability = if (rootAccess.status == RootAccessProbe.Status.AVAILABLE) {
                    LsposedLogReader.availability(availabilityResult)
                } else {
                    LsposedLogReader.Availability.NO_PERMISSION
                }
                host?.runOnUiThread {
                    if (presentation !== target) {
                        return@runOnUiThread
                    }
                    target.updateEnvironment(
                        target.rootStatus(),
                        target.logStatus(),
                        context.getString(feedbackDiagnosticLsposedStatusRes(availability)),
                        availability.ordinal + 1,
                        feedbackDiagnosticLsposedExplanation(availability),
                        target.isStartEnabled(),
                    )
                }
            }
        }
    }

    private fun startDiagnostic(
        item: AppListItem,
        draft: EditorDraft,
    ) {
        val host = host ?: return
        val current = presentation
        if (startupPending) return
        val displayed = current ?: return
        startupPending = true
        displayed.setStartEnabled(false)
        val started = host.startDiagnostic(
            item,
            draft,
            currentVersionName,
            displayed.state.durationEnabled,
            displayed.state.durationSeconds,
            displayed.isPerfettoEnabled(),
            if (displayed.state.restartAppEnabled) {
                DiagnosticStartMode.RESTART_TARGET
            } else {
                DiagnosticStartMode.CURRENT_PROCESS
            },
            if (!displayed.state.backToStopEnabled) {
                DiagnosticFinishMode.MANUAL
            } else {
                DiagnosticFinishMode.ON_RETURN
            },
        )
        if (!started) {
            startupPending = false
            displayed.setStartEnabled(rootAvailable)
            displayed.markStartFailed()
            host.showToast(R.string.feedback_diagnostic_unavailable)
        }
    }

    fun markStartupSucceeded() {
        startupPending = false
        presentation?.setStartEnabled(rootAvailable)
    }

    fun markStartupFailed() {
        startupPending = false
        presentation?.setStartEnabled(rootAvailable)
    }

    private fun stopDiagnostic() {
        val host = host ?: return
        if (host.stopDiagnostic()) {
            presentation?.markStopping()
        }
    }

    private fun feedbackDiagnosticRootStatus(): String {
        val result = RootAccessProbe.cachedResult()
        return when (result.status) {
            RootAccessProbe.Status.AVAILABLE -> context.getString(
                R.string.feedback_diagnostic_root_available,
                result.provider,
            )
            RootAccessProbe.Status.UNAVAILABLE -> context.getString(
                R.string.feedback_diagnostic_root_unavailable,
            )
            else -> context.getString(R.string.feedback_diagnostic_root_checking)
        }
    }

    private fun feedbackDiagnosticLsposedStatusRes(
        availability: LsposedLogReader.Availability,
    ): Int = when (availability) {
        LsposedLogReader.Availability.NO_LOGS -> R.string.feedback_diagnostic_lsposed_no_logs
        LsposedLogReader.Availability.NO_VALID_LOGS ->
            R.string.feedback_diagnostic_lsposed_no_valid_logs
        LsposedLogReader.Availability.AVAILABLE -> R.string.feedback_diagnostic_lsposed_available
        LsposedLogReader.Availability.NO_PERMISSION ->
            R.string.feedback_diagnostic_lsposed_no_permission
    }

    private fun feedbackDiagnosticLsposedExplanation(
        availability: LsposedLogReader.Availability,
    ): String = when (availability) {
        LsposedLogReader.Availability.NO_LOGS ->
            context.getString(R.string.feedback_diagnostic_lsposed_no_logs_message)
        LsposedLogReader.Availability.NO_VALID_LOGS ->
            context.getString(R.string.feedback_diagnostic_lsposed_no_valid_logs_message)
        LsposedLogReader.Availability.AVAILABLE ->
            context.getString(R.string.feedback_diagnostic_lsposed_available_message)
        LsposedLogReader.Availability.NO_PERMISSION ->
            context.getString(R.string.feedback_diagnostic_lsposed_no_permission_message)
    }
}
