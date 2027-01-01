package io.github.kwensiu.dpis.diagnostics

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.kwensiu.dpis.appconfig.AppConfigInput
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.device.DiagnosticForegroundService
import io.github.kwensiu.dpis.diagnostics.device.ForegroundAppReader
import io.github.kwensiu.dpis.diagnostics.device.PerfettoTrace
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.diagnostics.device.TransportSelfTest
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Coordinates one feedback diagnostic recording and its asynchronous packaging inputs. */
class Coordinator private constructor(
    val host: Host,
    private val handler: Handler,
    probeExecutor: ExecutorService,
    private val packagingExecutor: ExecutorService,
    private val cleanupExecutor: ExecutorService,
    private val finishScheduler: ScheduledExecutorService,
    private val summaryBuilder: SummaryBuilder,
    private val probeRoot: () -> RootAccessProbe.Result,
    private val runtimeShellRunner: RuntimeTransport.ShellRunner?,
) {
    constructor(host: Host) : this(
        host,
        Handler(Looper.getMainLooper()),
        Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadScheduledExecutor(),
        SummaryBuilder(),
        RootAccessProbe::refreshBlocking,
        null,
    )

    internal constructor(
        host: Host,
        handler: Handler,
        executor: ExecutorService,
        finishScheduler: ScheduledExecutorService,
        summaryBuilder: SummaryBuilder,
        probeRoot: () -> RootAccessProbe.Result = RootAccessProbe::refreshBlocking,
        runtimeShellRunner: RuntimeTransport.ShellRunner? = null,
    ) : this(
        host,
        handler,
        executor,
        Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadExecutor(),
        finishScheduler,
        summaryBuilder,
        probeRoot,
        runtimeShellRunner,
    )

    interface Host {
        data class HookPlanDiagnostics(
            val viewportHandlingEnabled: Boolean,
            val fontHandlingEnabled: Boolean,
            val resourcesImplRouteEnabled: Boolean,
            val resourcesReadRouteEnabled: Boolean,
            val resolvedViewportMode: String? = null,
        )

        fun restartTargetAppForDiagnostic(packageName: String?): Boolean
        fun launchTargetAppForDiagnostic(packageName: String?): Boolean
        fun dpisPackageName(): String?
        fun rootAccess(): RootAccessProbe.Result
        fun systemHooksEnabled(): Boolean
        fun probeHooksEnabled(): Boolean = false
        fun notificationPermissionGranted(): Boolean = true
        fun hookPlanDiagnostics(packageName: String?): HookPlanDiagnostics? = null
        fun currentTimeMillis(): Long
        fun onFeedbackDiagnosticStarted()
        fun onTargetAppLaunchSucceeded() {}
        fun onFeedbackDiagnosticFinishing() {}
        fun onFeedbackDiagnosticUnavailable()
        fun onFeedbackDiagnosticRootRequired()
        fun onFeedbackDiagnosticFinished(result: Result?)
        fun onFeedbackDiagnosticAutoFinished() {}
        fun showFeedbackDiagnosticAutoFinishedToastInBackground(): Throwable? = null
        sealed interface ForegroundServiceStartResult {
            /** The start request was accepted; this does not confirm onStartCommand/startForeground. */
            data object Requested : ForegroundServiceStartResult

            data object DisabledByPreference : ForegroundServiceStartResult
            data object NotConfigured : ForegroundServiceStartResult
            data class Failed(val error: Throwable) : ForegroundServiceStartResult
        }

        fun startFeedbackDiagnosticForegroundService(
            durationMs: Long,
        ): ForegroundServiceStartResult = ForegroundServiceStartResult.NotConfigured
        fun stopFeedbackDiagnosticForegroundService() = Unit

        fun diagnosticCacheDirectory(): String? = null
    }

    class Request @JvmOverloads constructor(
        packageName: String?,
        label: String?,
        versionName: String?,
        @JvmField val scopeKnown: Boolean,
        @JvmField val inScope: Boolean,
        @JvmField val dpisEnabled: Boolean,
        @JvmField val previewFromGlobalPrefill: Boolean,
        viewportTargetSpec: ViewportTargetSpec?,
        viewportApplyMode: String?,
        fontScalePercent: Int?,
        fontApplyMode: String?,
        typefaceId: String?,
        fontHookDomainsRaw: String?,
        wechatDpi: Int?,
        dpisUserId: Int? = null,
        targetUserId: Int? = null,
    ) {
        @JvmField val packageName = valueOrEmpty(packageName)
        @JvmField val label = valueOrEmpty(label)
        @JvmField val versionName = valueOrEmpty(versionName)
        @JvmField val viewportTargetSpec = viewportTargetSpec ?: ViewportTargetSpec.off()
        @JvmField val viewportApplyMode = ViewportApplyMode.normalize(viewportApplyMode)
        @JvmField val fontApplyMode = FontApplyMode.normalize(fontApplyMode)
        @JvmField val fontScalePercent = fontScalePercent
        @JvmField val typefaceId = normalizeNullableString(typefaceId)
        @JvmField val fontHookDomainsRaw = normalizeNullableString(fontHookDomainsRaw)
        @JvmField val wechatDpi = wechatDpi
        @JvmField val dpisUserId = dpisUserId
        @JvmField val targetUserId = targetUserId

        fun isValid(): Boolean = packageName.isNotBlank()

        companion object {
            @JvmStatic
            fun from(item: AppListItem?, draft: EditorDraft?): Request = from(item, draft, "")

            @JvmStatic
            fun from(item: AppListItem?, draft: EditorDraft?, versionName: String?): Request {
                val actualItem = requireNotNull(item)
                val useDraft = draft != null
                return Request(
                    if (useDraft && !valueOrEmpty(draft.packageName).isBlank()) {
                        draft.packageName
                    } else actualItem.packageName,
                    actualItem.label,
                    versionName,
                    actualItem.scopeKnown,
                    if (useDraft) draft.scopeSelected else actualItem.inScope,
                    if (useDraft) draft.dpisEnabled else actualItem.dpisEnabled,
                    actualItem.previewFromGlobalPrefill,
                    actualItem.viewportTargetSpec,
                    if (useDraft) draft.viewportApplyMode else actualItem.viewportMode,
                    actualItem.fontScalePercent,
                    actualItem.fontMode,
                    if (useDraft) draft.selectedTypefaceId else actualItem.typefaceId,
                    if (useDraft) draft.draftFontHookDomainsRaw else actualItem.effectiveFontHookDomainsRaw(),
                    actualItem.wechatDpi
                )
            }

            @JvmStatic
            fun fromPersisted(
                item: AppListItem?,
                draft: EditorDraft?,
                versionName: String?,
                store: DpisConfigStore?
            ): Request {
                val draftPackageName = valueOrEmpty(draft?.packageName)
                val packageName = if (draftPackageName.isNotBlank()) draftPackageName
                else item?.packageName ?: ""
                if (store == null || packageName.isBlank() || item == null) {
                    return from(item, draft, versionName)
                }
                val ownerUserId = store.packageConfigOwnerUserId()
                return Request(
                    packageName,
                    item.label,
                    versionName,
                    item.scopeKnown,
                    draft?.scopeSelected ?: item.inScope,
                    store.isTargetDpisEnabled(packageName),
                    false,
                    store.getTargetViewportSpec(packageName),
                    store.getTargetViewportApplyMode(packageName),
                    store.getTargetFontScalePercent(packageName),
                    store.getTargetFontApplyMode(packageName),
                    store.getTargetTypefaceId(packageName),
                    store.getTargetFontHookDomainsRaw(packageName),
                    store.getWechatDpi(packageName),
                    ownerUserId,
                    ownerUserId.takeIf { item.installed },
                )
            }
        }
    }

    class Result internal constructor(
        @JvmField val request: Request,
        @JvmField val startedAtMillis: Long,
        @JvmField val finishedAtMillis: Long,
        @JvmField val durationMs: Long,
        @JvmField val targetLaunchStarted: Boolean,
        rootAccess: RootAccessProbe.Result?,
        @JvmField val systemHooksEnabled: Boolean,
        summary: String?,
        timelineEvents: List<String>?,
        performanceSnapshot: PerformanceSnapshot?,
        @JvmField val perfettoAvailable: Boolean,
        perfettoSizeBytes: Long,
        @JvmField val perfettoTruncated: Boolean,
        perfettoNote: String?,
        perfettoTraceBytes: ByteArray?,
        @JvmField val perfettoTraceFilePath: String? = null,
        @JvmField val requestedPerfettoDurationMs: Long = 0L,
        @JvmField val traceDurationMs: Long = 0L,
        @JvmField val probeHooksEnabled: Boolean = false,
        @JvmField val notificationPermissionGranted: Boolean = true,
        hookPlanDiagnostics: Host.HookPlanDiagnostics? = null,
    ) {
        @JvmField val rootAccess = rootAccess ?: RootAccessProbe.Result.unknown()
        @JvmField val summary = summary ?: ""
        @JvmField val timelineEvents = ArrayList(timelineEvents ?: emptyList())
        @JvmField val performanceSnapshot = performanceSnapshot ?: PerformanceSnapshot.EMPTY
        @JvmField val perfettoSizeBytes = perfettoSizeBytes.coerceAtLeast(0L)
        @JvmField val perfettoNote = perfettoNote ?: ""
        @JvmField val perfettoTraceBytes = perfettoTraceBytes ?: ByteArray(0)
        @JvmField val viewportHandlingEnabled = hookPlanDiagnostics?.viewportHandlingEnabled ?: false
        @JvmField val fontHandlingEnabled = hookPlanDiagnostics?.fontHandlingEnabled ?: false
        @JvmField val resourcesImplRouteEnabled = hookPlanDiagnostics?.resourcesImplRouteEnabled ?: false
        @JvmField val resourcesReadRouteEnabled = hookPlanDiagnostics?.resourcesReadRouteEnabled ?: false
        @JvmField
        val resolvedViewportMode = hookPlanDiagnostics?.resolvedViewportMode

        constructor(
            request: Request, startedAtMillis: Long, finishedAtMillis: Long, durationMs: Long,
            targetLaunchStarted: Boolean, rootAccess: RootAccessProbe.Result?,
            systemHooksEnabled: Boolean, summary: String?, timelineEvents: List<String>?
        ) : this(request, startedAtMillis, finishedAtMillis, durationMs, targetLaunchStarted,
            rootAccess, systemHooksEnabled, summary, timelineEvents, PerformanceSnapshot.EMPTY,
            false, 0L, false, "", ByteArray(0), null
        )

        constructor(
            request: Request, startedAtMillis: Long, finishedAtMillis: Long, durationMs: Long,
            targetLaunchStarted: Boolean, rootAccess: RootAccessProbe.Result?,
            systemHooksEnabled: Boolean, summary: String?, timelineEvents: List<String>?,
            performanceSnapshot: PerformanceSnapshot?
        ) : this(request, startedAtMillis, finishedAtMillis, durationMs, targetLaunchStarted,
            rootAccess, systemHooksEnabled, summary, timelineEvents, performanceSnapshot,
            false, 0L, false, "", ByteArray(0), null
        )

        constructor(
            request: Request, startedAtMillis: Long, finishedAtMillis: Long, durationMs: Long,
            targetLaunchStarted: Boolean, rootAccess: RootAccessProbe.Result?,
            systemHooksEnabled: Boolean, summary: String?, timelineEvents: List<String>?,
            performanceSnapshot: PerformanceSnapshot?, perfettoAvailable: Boolean,
            perfettoSizeBytes: Long, perfettoTruncated: Boolean, perfettoNote: String?
        ) : this(request, startedAtMillis, finishedAtMillis, durationMs, targetLaunchStarted,
            rootAccess, systemHooksEnabled, summary, timelineEvents, performanceSnapshot,
            perfettoAvailable,
            perfettoSizeBytes,
            perfettoTruncated,
            perfettoNote,
            ByteArray(0),
            null
        )
    }

    @Volatile private var running = false
    @Volatile private var runningRequest: Request? = null
    @Volatile private var captureAttempt: CaptureAttempt? = null
    private var runningStartedAtMillis = 0L
    @Volatile private var runningCaptureStarted = false
    @Volatile private var runningDpisDeparted = false
    @Volatile private var runningFinishMode = DiagnosticFinishMode.ON_RETURN
    private val finishing: Boolean get() = captureAttempt?.isFinishing == true
    private var requestedPerfettoDurationMs = 0L
    private var traceStartedElapsedMs = 0L
    private var lastObservedForegroundPackage: String? = null
    private val foregroundCheckSeq = AtomicInteger(0)
    private val timelineLock = Any()
    private val runningTimelineEvents = ArrayList<String>()
    @Volatile private var runningPerfettoTrace: PerfettoTrace? = null

    private val captureWorkers = CaptureWorkers(probeExecutor)
    private val activeHandler: Handler get() = handler
    private val activeFinishScheduler: ScheduledExecutorService get() = finishScheduler
    private val activeSummaryBuilder: SummaryBuilder get() = summaryBuilder
    private var pendingStartFailure: CaptureAttempt? = null
    @Volatile private var livenessPollerActive = false
    private var livenessPollerFuture: Future<*>? = null

    fun start(request: Request?): Boolean {
        return start(request, PerfettoTrace.MAX_CAPTURE_DURATION_MS, DiagnosticStartMode.RESTART_TARGET)
    }

    /**
     * Starts a diagnostic session, optionally skipping Perfetto when duration is non-positive.
     */
    @Synchronized
    fun start(
        request: Request?,
        perfettoDurationMs: Long,
        startMode: DiagnosticStartMode = DiagnosticStartMode.RESTART_TARGET,
        finishMode: DiagnosticFinishMode = DiagnosticFinishMode.ON_RETURN,
    ): Boolean {
        if (running || captureWorkers.isShutdown || request == null || !request.isValid()) return false
        pendingStartFailure = null
        running = true
        val attempt = CaptureAttempt()
        captureAttempt = attempt
        runningFinishMode = finishMode
        runningRequest = request
        foregroundCheckSeq.set(0)
        synchronized(timelineLock) { runningTimelineEvents.clear() }
        recordTimelineEvent("session requested")
        captureWorkers.probes.execute {
            try {
                val rootAccess = probeRoot()
            if (rootAccess.status != RootAccessProbe.Status.AVAILABLE) {
                failStart(attempt, rootRequired = true)
                return@execute
            }
            synchronized(this@Coordinator) {
                if (captureAttempt !== attempt) return@execute
                recordTimelineEvent("root available: ${rootProvider(rootAccess)}")
            }
            val transportStatus = RuntimeTransport.start(request.packageName, runtimeShellRunner)
            // The optional service keeps the session runnable behind the target when enabled.
            // Capture continues if it is disabled or startup fails.
            // Serialize the request check and service start with cancel(), which stops it.
            synchronized(this@Coordinator) {
                if (!attempt.acceptsPreparation(captureAttempt)) {
                    RuntimeTransport.cancel(transportStatus, runtimeShellRunner, ::enqueueCleanup)
                    return@execute
                }
                attempt.transport = transportStatus
                recordTimelineEvent(if (transportStatus.available) "runtime transport prepared" else transportStatus.message)
                when (val startResult = host.startFeedbackDiagnosticForegroundService(perfettoDurationMs)) {
                    Host.ForegroundServiceStartResult.Requested ->
                        recordTimelineEvent("diagnostic foreground service start requested")
                    Host.ForegroundServiceStartResult.DisabledByPreference ->
                        recordTimelineEvent("diagnostic foreground service skipped: disabled by preference")
                    Host.ForegroundServiceStartResult.NotConfigured ->
                        recordTimelineEvent("diagnostic foreground service not configured")
                    is Host.ForegroundServiceStartResult.Failed ->

                        recordTimelineEvent(
                            "diagnostic foreground service start failed: " +
                                (startResult.error.message ?: startResult.error::class.java.simpleName),
                        )
                }
            }
            if (perfettoDurationMs <= 0L) {
                synchronized(this@Coordinator) {
                    if (captureAttempt !== attempt) return@execute
                    recordTimelineEvent("perfetto not requested")
                }
            } else {
                if (attempt.isCancelled) return@execute
                val perfettoStart = PerfettoTrace.start(null, perfettoDurationMs)
                val accepted = synchronized(this@Coordinator) {
                    if (!attempt.acceptsPreparation(captureAttempt)) false else {
                        runningPerfettoTrace = perfettoStart.trace
                        requestedPerfettoDurationMs = perfettoDurationMs
                        traceStartedElapsedMs = SystemClock.elapsedRealtime()
                        RuntimeHotPathEvents.armCounterWindow(perfettoDurationMs)
                        recordTimelineEvent(if (perfettoStart.available) "perfetto trace prepared" else "perfetto unavailable: ${perfettoStart.note}")
                        true
                    }
                }
                if (!accepted) {
                    perfettoStart.trace?.discard()
                    return@execute
                }
                if (!perfettoStart.available || perfettoStart.trace == null) {
                    failStart(attempt, rootRequired = false)
                    return@execute
                }
            }
            if (!attempt.acceptsPreparation(captureAttempt)) return@execute
            val transportSelfTest = TransportSelfTest.runUiTransportSelfTest(request.packageName, runtimeShellRunner)
            activeHandler.post capture@{
                val shouldContinue = synchronized(this@Coordinator) {
                    if (!attempt.acceptsPreparation(captureAttempt)) return@capture
                    recordTimelineEvent(
                        if (transportSelfTest.uiWriteReadOk) "transport self-test succeeded"
                        else "transport self-test failed: ${transportSelfTest.message}",
                    )
                    startCapture(request)
                    attempt.acceptsLaunch(captureAttempt)
                }
                if (!shouldContinue) return@capture

                host.onFeedbackDiagnosticStarted()

                val trace = synchronized(this@Coordinator) {
                    if (!attempt.acceptsLaunch(captureAttempt)) return@capture
                    runningPerfettoTrace
                }
                trace?.let { startPerfettoLivenessPoller(attempt, it) }
                launchTarget(attempt, request, startMode)
            }
            } catch (error: RuntimeException) {
                DpisLog.e("feedback diagnostic preparation failed", error)
                failStart(attempt, rootRequired = false)
            } finally {
                attempt.markPreparationSettled()
            }
        }
        return true
    }

    private fun launchTarget(attempt: CaptureAttempt, request: Request, startMode: DiagnosticStartMode) {
        captureWorkers.probes.execute launch@{
            val restarting = startMode == DiagnosticStartMode.RESTART_TARGET
            val action = if (restarting) "root force-stop/start" else "target app launch"
            synchronized(this@Coordinator) {
                if (!attempt.acceptsLaunch(captureAttempt)) return@launch
                if (attempt.launchTimedOut(SystemClock.elapsedRealtime())) {
                    failStart(attempt, rootRequired = false)
                    return@launch
                }
                if (!attempt.markLaunchStarted()) return@launch
                recordTimelineEvent("$action requested")
            }
            try {
                val launched = try {
                    if (restarting) host.restartTargetAppForDiagnostic(request.packageName)
                    else host.launchTargetAppForDiagnostic(request.packageName)
                } catch (error: RuntimeException) {
                    DpisLog.e("feedback diagnostic $action failed", error)
                    false
                }
                synchronized(this@Coordinator) {
                    if (captureAttempt !== attempt) return@launch
                    val accepted = launched && attempt.confirmLaunch(SystemClock.elapsedRealtime())
                    val outcome = if (accepted) "$action succeeded" else "$action failed"
                    DpisLog.i(
                        "feedback diagnostic $outcome: " +
                            "package=${request.packageName}, targetRestarted=${restarting && accepted}",
                    )
                    recordTimelineEvent(outcome)
                    if (attempt.isFinishing) return@launch
                    if (!accepted) {
                        failStart(attempt, rootRequired = false)
                        return@launch
                    }
                    activeHandler.post {
                        if (captureAttempt === attempt && attempt.shouldDeliver) host.onTargetAppLaunchSucceeded()
                    }
                }
            } finally {
                attempt.markLaunchSettled()
            }
        }
    }

    fun isRunning(): Boolean = running

    internal fun isFinishing(): Boolean = finishing

    /** Ends an automation capture through the normal packaging path. */
    fun finishForAutomation(): Boolean = requestFinish(captureAttempt, "diagnostic timer elapsed")

    fun finishForManualStop(): Boolean = requestFinish(captureAttempt, "manual stop")

    @Synchronized
    fun cancel() {
        pendingStartFailure = null
        val attempt = captureAttempt ?: return
        if (attempt.isFinishing) {
            attempt.cancelDelivery()
            recordTimelineEvent("diagnostic phase: FINISHING -> CANCELLED")
        } else {
            attempt.cancel()
            stopForegroundService(attempt)
            discardCapture()
        }
    }

    @Synchronized
    fun shutdown() {
        cancel()
        activeFinishScheduler.shutdownNow()
        captureWorkers.shutdown()
        packagingExecutor.shutdown()
        cleanupExecutor.shutdown()
    }

    @Synchronized
    fun onDpisBackgrounded() {
        if (running && runningCaptureStarted) runningDpisDeparted = true
    }

    @Synchronized
    fun onDpisResumed() {
        if (DiagnosticFinishPolicy.canFinishAfterDpisResume(
                running,
                runningCaptureStarted && runningDpisDeparted,
                finishing,
                runningFinishMode,
            )
        ) {
            val attempt = captureAttempt
            activeHandler.post { requestFinish(attempt, "foreground returned to DPIS") }
        }
    }

    @Synchronized
    fun scheduleFinishAfterDelay(delayMs: Long): Boolean {
        val attempt = captureAttempt ?: return false
        if (!runningCaptureStarted || finishing || delayMs <= 0L) return false
        val now = SystemClock.elapsedRealtime()
        val started = traceStartedElapsedMs.takeIf { it > 0L } ?: now
        val deadline = started + delayMs
        attempt.scheduleDeadline(activeFinishScheduler, deadline, now) {
            requestFinish(attempt, "diagnostic timer elapsed", deadline)
        }
        return true
    }

    private fun requestFinish(attempt: CaptureAttempt?, reason: String, deadline: Long? = null): Boolean {
        if (attempt == null) return false
        val onCallbackThread = Looper.myLooper() == activeHandler.looper
        val accepted = synchronized(this) {
            if (deadline != null) {
                when (attempt.deadlineAction(captureAttempt, deadline)) {
                    CaptureAttempt.DeadlineAction.IGNORE -> return@synchronized false
                    CaptureAttempt.DeadlineAction.FAIL_START -> {
                        DpisLog.w("feedback diagnostic target launch timed out")
                        failStart(attempt, rootRequired = false)
                        return@synchronized false
                    }
                    CaptureAttempt.DeadlineAction.FINISH -> Unit
                }
            }
            if (!running || !attempt.canFinish(runningCaptureStarted) ||
                !attempt.beginFinish(captureAttempt)
            ) {
                return@synchronized false
            }
            attempt.cancelDeadline()
            stopPerfettoLivenessPoller()
            recordTimelineEvent(reason)
            recordTimelineEvent("diagnostic phase: CAPTURING -> FINISHING (reason=$reason)")
            stopForegroundService(attempt)
            true
        }
        if (!accepted) return false
        if (!onCallbackThread) {
            activeHandler.post {
                val deliver = synchronized(this@Coordinator) {
                    captureAttempt === attempt && attempt.shouldDeliver
                }
                if (deliver) host.onFeedbackDiagnosticFinishing()
            }
        }
        try {
            packagingExecutor.execute {
                try {
                    finishInBackground(attempt, reason)
                } catch (error: RuntimeException) {
                    failFinish(attempt, error)
                }
            }
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            failFinish(attempt, error)
        }
        if (onCallbackThread) host.onFeedbackDiagnosticFinishing()
        return true
    }

    private fun failFinish(attempt: CaptureAttempt, error: RuntimeException) {
        DpisLog.e("feedback diagnostic finish failed", error)
        activeHandler.post {
            val deliver = synchronized(this@Coordinator) {
                if (captureAttempt !== attempt) false else {
                    discardCapture()
                    attempt.shouldDeliver
                }
            }
            if (deliver) host.onFeedbackDiagnosticFinished(null)
        }
    }

    private fun notifyAutoFinish(attempt: CaptureAttempt, reason: String) {
        if (reason != "foreground returned to DPIS" && reason != "manual stop") {
            recordTimelineEvent("background toast attempted")
            val toastFailure = try {
                host.showFeedbackDiagnosticAutoFinishedToastInBackground()
            } catch (throwable: Throwable) {
                throwable
            }
            if (toastFailure == null) {
                recordTimelineEvent("background toast completed")
            } else {
                recordTimelineEvent(
                    "background toast failed: " +
                        (toastFailure.message ?: toastFailure::class.java.simpleName),
                )
                activeHandler.post {
                    if (captureAttempt === attempt && attempt.shouldDeliver) host.onFeedbackDiagnosticAutoFinished()
                }
            }

        }
    }

    @Synchronized
    private fun failStart(attempt: CaptureAttempt, rootRequired: Boolean) {
        if (captureAttempt !== attempt || attempt.isFinishing) return
        stopForegroundService(attempt)
        if (rootRequired) clearRunningState() else discardCapture()
        pendingStartFailure = attempt
        activeHandler.post {
            synchronized(this@Coordinator) {
                if (pendingStartFailure !== attempt) return@post
                pendingStartFailure = null
                if (rootRequired) host.onFeedbackDiagnosticRootRequired()
                else host.onFeedbackDiagnosticUnavailable()
            }
        }
    }

    private fun stopForegroundService(attempt: CaptureAttempt) {
        if (attempt.claimForegroundServiceStop()) host.stopFeedbackDiagnosticForegroundService()
    }

    private fun discardCapture() {
        RuntimeEvents.cancel()
        captureAttempt?.transport?.let { RuntimeTransport.cancel(it, runtimeShellRunner, ::enqueueCleanup) }
        runningPerfettoTrace?.let { enqueueCleanup(it::discard) }
        clearRunningState()
    }

    private fun enqueueCleanup(task: Runnable) {
        try {
            cleanupExecutor.execute(task)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Preparation can finish after shutdown has closed the cleanup executor.
            Thread(task, "dpis-capture-cleanup").start()
        }
    }

    private fun startCapture(request: Request) {
        runningStartedAtMillis = host.currentTimeMillis()
        RuntimeEvents.start(request.packageName, request)
        recordTimelineEvent("diagnostic phase: PREPARING -> CAPTURING (package=${request.packageName})")
        recordTimelineEvent("session started")
        recordTimelineEvent("app config resolved")
        DpisLog.i(
            "feedback diagnostic session started: package=${request.packageName}, " +
                "versionName=${valueOrEmpty(request.versionName)}",
        )
        runningCaptureStarted = true
        runningDpisDeparted = false
        lastObservedForegroundPackage = null
        captureAttempt?.let(::scheduleForegroundCheck)
    }

    private fun scheduleForegroundCheck(attempt: CaptureAttempt) {
        if (runningFinishMode != DiagnosticFinishMode.ON_RETURN) return
        activeHandler.postDelayed({ checkForegroundPackage(attempt) }, FOREGROUND_CHECK_INTERVAL_MS)
    }

    @Synchronized
    private fun checkForegroundPackage(attempt: CaptureAttempt) {
        if (captureAttempt !== attempt || attempt.isFinishing) return
        captureWorkers.probes.execute {
            val sequence = synchronized(this@Coordinator) {
                if (captureAttempt !== attempt || attempt.isFinishing) return@execute
                foregroundCheckSeq.incrementAndGet().also {
                    if (it % FOREGROUND_CHECK_DIAGNOSTIC_EVERY == 1) {
                        recordTimelineEvent("foreground check started #$it")
                    }
                }
            }
            val packageName = ForegroundAppReader.readForegroundPackage()
            activeHandler.post {
                synchronized(this@Coordinator) {
                    if (captureAttempt !== attempt || attempt.isFinishing) return@synchronized
                    if (sequence % FOREGROUND_CHECK_DIAGNOSTIC_EVERY == 1) {
                        recordTimelineEvent("foreground check completed #$sequence package=${valueOrEmpty(packageName)}")
                    }
                    handleForegroundPackage(attempt, packageName)
                }
            }
        }
    }

    private fun handleForegroundPackage(attempt: CaptureAttempt, packageName: String?) {
        val request = runningRequest ?: return
        if (!packageName.isNullOrBlank()) {
            when {
                samePackage(packageName, request.packageName) -> runningDpisDeparted = true
                samePackage(packageName, host.dpisPackageName()) -> {
                    // requestFinish records the return once, only after DPIS was left.
                    onDpisResumed()
                }
                else -> {
                    runningDpisDeparted = true
                    if (!samePackage(packageName, lastObservedForegroundPackage)) {
                        recordTimelineEvent("foreground changed to $packageName")
                    }
                }
            }
            lastObservedForegroundPackage = packageName
        }
        if (!attempt.isFinishing) scheduleForegroundCheck(attempt)
    }

    private fun finishInBackground(attempt: CaptureAttempt, reason: String) {
        attempt.awaitPreparationSettled()
        if (Thread.currentThread().isInterrupted || captureAttempt !== attempt) return
        val request = runningRequest ?: return
        val startedAt = runningStartedAtMillis
        val finishedAt = host.currentTimeMillis()
        recordTimelineEvent("session finished")
        // Every step below can block on root shell work or byte copies, and the timeline is only
        // flushed into the package at the end. Persist the boundaries so a packaging phase that
        // outlives the caller stays localizable instead of leaving no trace at all.
        DpisLog.i("feedback diagnostic finish started: package=${request.packageName}")
        val performanceSnapshot = RuntimeEvents.stopPerformanceSnapshot()
        if (Thread.currentThread().isInterrupted) return
        val runtimeEvents = RuntimeEvents.stopSnapshot()
        if (Thread.currentThread().isInterrupted) return
        val transportSnapshot = RuntimeTransport.stopSnapshot(checkNotNull(attempt.transport), runtimeShellRunner)
        if (Thread.currentThread().isInterrupted) return
        val trace = runningPerfettoTrace
        recordTimelineEvent("trace stop requested")
        if (Thread.currentThread().isInterrupted) return
        DpisLog.i("feedback diagnostic finish: stopping perfetto trace")
        val traceStopStartedElapsedMs = SystemClock.elapsedRealtime()
        var perfettoStop = trace?.stop() ?: PerfettoTrace.StopResult.unavailable("Perfetto trace was not started")
        if (Thread.currentThread().isInterrupted) return
        val traceStopDurationMs = (SystemClock.elapsedRealtime() - traceStopStartedElapsedMs).coerceAtLeast(0L)
        recordTimelineEvent("trace stop completed: ${traceStopDurationMs}ms")
        DpisLog.i(
            "feedback diagnostic finish: perfetto stop completed in ${traceStopDurationMs}ms " +
                "(available=${perfettoStop.available}, sizeBytes=${perfettoStop.sizeBytes}, " +
                "truncated=${perfettoStop.truncated})"
        )
        if (!perfettoStop.available) {
            val stopState = if (trace == null || perfettoStop.note.contains("not started")) {
                "already-stopped"
            } else {
                "unavailable"
            }
            recordTimelineEvent("trace stop $stopState: ${perfettoStop.note}")
        }
        val traceDurationMs = if (traceStartedElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - traceStartedElapsedMs).coerceAtLeast(0L)
        } else {
            0L
        }
        if (trace != null && perfettoStop.available) {
            if (Thread.currentThread().isInterrupted) return
            val destination = host.diagnosticCacheDirectory()?.let { directory ->
                DiagnosticPackageCache.traceDestination(File(directory))
            }
            perfettoStop = CaptureAttempt.consumeStoppedTraceOrUnavailable(perfettoStop) {
                trace.consumeStoppedTrace(perfettoStop, destination)
            }
            if (Thread.currentThread().isInterrupted) return
            DpisLog.i(
                "feedback diagnostic finish: perfetto export done " +
                    "(available=${perfettoStop.available}, sizeBytes=${perfettoStop.sizeBytes}, " +
                    "path=${perfettoStop.traceFilePath ?: "none"})"
            )
        }
        // Stop collection immediately, but don't promise a report before launch succeeds.
        val launched = attempt.awaitLaunchSettled()
        if (!launched) {
            perfettoStop.traceFilePath?.let { File(it).delete() }
            activeHandler.post {
                if (finishDelivery(attempt)) host.onFeedbackDiagnosticUnavailable()
            }
            return
        }
        if (attempt.shouldDeliver) notifyAutoFinish(attempt, reason)
        val timelineEvents = synchronized(timelineLock) { ArrayList(runningTimelineEvents) }
        timelineEvents.addAll(DiagnosticForegroundService.drainLifecycleEvents())
        timelineEvents.addAll(runtimeEvents)
        timelineEvents.addAll(transportSnapshot.events)
        val transportProbeEvents = transportSnapshot.events.count { it?.contains(" stage=probe ") == true }
        timelineEvents.add(
            "${formatTime(host.currentTimeMillis())} source=runtime-transport " +
                    "category=diagnostic stage=snapshot " +
                    "fileBytes=${transportSnapshot.fileBytes} " +
                    "fileLines=${transportSnapshot.fileLines} " +
                    "parsedEvents=${transportSnapshot.parsedEventCount} " +
                    "probeEvents=$transportProbeEvents " +
                    "exportLimitBytes=${transportSnapshot.exportLimitBytes} " +
                    "exportTruncated=${transportSnapshot.exportTruncated} " +
                    "enqueueCount=${transportSnapshot.writeStats.enqueueCount} " +
                    "writeAttempt=${transportSnapshot.writeStats.writeAttempt} " +
                    "writeSuccess=${transportSnapshot.writeStats.writeSuccess} " +
                    "writeFailure=${transportSnapshot.writeStats.writeFailure} " +
                    "lastWriteError=${valueOrEmpty(transportSnapshot.writeStats.lastWriteError)} " +
                    "pending=${transportSnapshot.writeStats.pending} " +
                    "dropped=${transportSnapshot.writeStats.dropped} " +
                    "writerAlive=${transportSnapshot.writeStats.writerAlive}"
        )
        if (!transportSnapshot.available || transportSnapshot.events.isEmpty()) {
            val note = transportSnapshot.note.takeIf { it.isNotBlank() } ?: "runtime transport empty"
            timelineEvents.add("${formatTime(host.currentTimeMillis())} source=runtime-transport stage=transport_note message=$note")
        }
        // Service callbacks are asynchronous; collect a second batch so onDestroy is retained.
        timelineEvents.addAll(DiagnosticForegroundService.drainLifecycleEvents())
        if (!perfettoStop.available) {
            timelineEvents.add("${formatTime(host.currentTimeMillis())} source=perfetto stage=stop_failed message=${valueOrEmpty(perfettoStop.note)}")
        }
        timelineEvents.sort()
        val durationMs = (finishedAt - startedAt).coerceAtLeast(0L)
        val rootAccess = host.rootAccess()
        val systemHooksEnabled = host.systemHooksEnabled()
        val probeHooksEnabled = host.probeHooksEnabled()
        val notificationPermissionGranted = host.notificationPermissionGranted()
        val hookPlanDiagnostics = host.hookPlanDiagnostics(request.packageName)
        DpisLog.i("feedback diagnostic session finished: package=${request.packageName}, durationMs=$durationMs")
        val result = Result(
            request, startedAt, finishedAt, durationMs, launched, rootAccess, systemHooksEnabled,
            activeSummaryBuilder.build(summaryInput(request), startedAt, finishedAt, durationMs,
                launched, rootAccess, systemHooksEnabled), timelineEvents, performanceSnapshot,
            perfettoStop.available, perfettoStop.sizeBytes, perfettoStop.truncated,
            perfettoStop.note,
            if (perfettoStop.traceFilePath != null) null else perfettoStop.traceBytes,
            perfettoStop.traceFilePath,
            requestedPerfettoDurationMs, traceDurationMs, probeHooksEnabled,
            notificationPermissionGranted, hookPlanDiagnostics,
        )
        activeHandler.post {
            if (finishDelivery(attempt)) host.onFeedbackDiagnosticFinished(result)
            else result.perfettoTraceFilePath?.let { File(it).delete() }
        }
    }

    @Synchronized
    private fun finishDelivery(attempt: CaptureAttempt): Boolean {
        if (captureAttempt !== attempt) return false
        clearRunningState()
        return attempt.shouldDeliver
    }

    private fun clearRunningState() {
        captureAttempt?.cancelDeadline()
        stopPerfettoLivenessPoller()
        running = false
        runningRequest = null
        captureAttempt = null
        runningStartedAtMillis = 0L
        runningCaptureStarted = false
        runningDpisDeparted = false
        runningFinishMode = DiagnosticFinishMode.ON_RETURN
        requestedPerfettoDurationMs = 0L
        traceStartedElapsedMs = 0L
        lastObservedForegroundPackage = null
        foregroundCheckSeq.set(0)
        synchronized(timelineLock) { runningTimelineEvents.clear() }
        runningPerfettoTrace = null
    }

    @Synchronized
    private fun startPerfettoLivenessPoller(attempt: CaptureAttempt, trace: PerfettoTrace) {
        if (captureAttempt !== attempt) return
        if (livenessPollerActive) return
        livenessPollerActive = true
        recordTimelineEvent("perfetto liveness poller started")
        livenessPollerFuture = captureWorkers.liveness.submit {
            synchronized(this@Coordinator) {
                if (captureAttempt !== attempt || attempt.isFinishing) return@submit
                recordTimelineEvent("poller task entered")
            }
            var iterations = 0
            var aliveCount = 0
            var finishedCount = 0
            var unknownCount = 0
            var maxLivenessMs = 0L
            var totalLivenessMs = 0L
            var finishedAttempts = 0
            var continuePolling = true
            try {
                while (continuePolling && captureAttempt === attempt && !attempt.isFinishing) {
                    try {
                        Thread.sleep(PERFETTO_LIVENESS_POLL_INTERVAL_MS)
                    } catch (_: InterruptedException) {
                        continuePolling = false
                        continue
                    }
                    if (captureAttempt !== attempt || attempt.isFinishing) break
                    val probeStartedAt = SystemClock.elapsedRealtime()
                    val liveness = trace.liveness()
                    val livenessMs = SystemClock.elapsedRealtime() - probeStartedAt
                    iterations++
                    totalLivenessMs += livenessMs
                    maxLivenessMs = maxOf(maxLivenessMs, livenessMs)
                    when (liveness) {
                        PerfettoTrace.Liveness.ALIVE -> {
                            aliveCount++
                            finishedAttempts = 0
                        }
                        PerfettoTrace.Liveness.UNKNOWN -> {
                            unknownCount++
                            finishedAttempts = 0
                        }
                        PerfettoTrace.Liveness.FINISHED -> {
                            finishedCount++
                            finishedAttempts++
                            if (finishedAttempts >= PERFETTO_FINISHED_CONFIRMATION_COUNT) {
                                synchronized(this@Coordinator) {
                                    if (captureAttempt === attempt && !attempt.isFinishing) {
                                        recordTimelineEvent("perfetto exited detected (attempt=$finishedAttempts)")
                                        if (attempt.shouldFinishAfterTraceExpiry(runningFinishMode)) {
                                            activeHandler.post { requestFinish(attempt, "perfetto exited") }
                                        }
                                    }
                                }
                                continuePolling = false
                            }
                        }
                    }
                }
            } finally {
                val lastProbe = trace.lastProbe
                synchronized(this@Coordinator) {
                    if (captureAttempt === attempt) {
                        recordTimelineEvent(
                            "poller task exited: iterations=$iterations alive=$aliveCount " +
                                "finished=$finishedCount unknown=$unknownCount " +
                                "maxLivenessMs=$maxLivenessMs " +
                                "avgLivenessMs=${if (iterations > 0) totalLivenessMs / iterations else 0} " +
                                "lastProbe=${lastProbe?.state ?: "none"}/" +
                                "code=${lastProbe?.shellExitCode ?: "none"}/" +
                                "elapsedMs=${lastProbe?.elapsedMs ?: "none"}/" +
                                "output=${lastProbe?.output ?: "none"}",
                        )
                        markPerfettoLivenessPollerStopped()
                    }
                }
            }
        }
    }

    private fun stopPerfettoLivenessPoller() {
        livenessPollerFuture?.cancel(true)
        livenessPollerFuture = null
        markPerfettoLivenessPollerStopped()
    }

    private fun markPerfettoLivenessPollerStopped() {
        if (livenessPollerActive) {
            livenessPollerActive = false
            recordTimelineEvent("perfetto liveness poller stopped")
        }
    }

    private fun recordTimelineEvent(event: String?) {
        val normalized = valueOrEmpty(event)
        if (normalized.isNotEmpty()) synchronized(timelineLock) {
            runningTimelineEvents.add("${formatTime(host.currentTimeMillis())} $normalized")
        }
    }

    internal class CaptureWorkers(
        val probes: ExecutorService = Executors.newSingleThreadExecutor(),
    ) {
        // A long-lived trace poll must not occupy the worker that starts the target.
        val liveness: ExecutorService = Executors.newSingleThreadExecutor()
        val isShutdown: Boolean get() = probes.isShutdown

        fun shutdown() {
            probes.shutdownNow()
            liveness.shutdownNow()
        }
    }

    internal class CaptureAttempt {
        private val finishAccepted = AtomicBoolean()
        private val cancelled = AtomicBoolean()
        private var deadlineElapsedMs: Long? = null
        private var pendingFinish: ScheduledFuture<*>? = null
        var launchSucceeded = false
            private set
        private val launchSettled = CountDownLatch(1)
        private val preparationSettled = CountDownLatch(1)
        private val foregroundServiceStopIssued = AtomicBoolean()
        var transport: RuntimeTransport.Status? = null

        private var launchWasStarted = false
        val isFinishing: Boolean get() = finishAccepted.get()
        val isCancelled: Boolean get() = cancelled.get()
        fun cancel() { cancelled.set(true) }
        fun acceptsPreparation(current: CaptureAttempt?): Boolean =
            this === current && !isFinishing && !isCancelled
        fun markLaunchStarted(): Boolean {
            if (isFinishing || isCancelled || launchWasStarted) return false
            launchWasStarted = true
            return true
        }

        // The coordinator serializes deadline changes and launch confirmation under its lock.
        fun scheduleDeadline(
            scheduler: ScheduledExecutorService,
            deadline: Long,
            now: Long,
            elapsed: () -> Unit,
        ) {
            cancelDeadline()
            deadlineElapsedMs = deadline
            pendingFinish = scheduler.schedule(elapsed, (deadline - now).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        }

        fun cancelDeadline() {
            pendingFinish?.cancel(false)
            pendingFinish = null
            deadlineElapsedMs = null
        }

        enum class DeadlineAction { IGNORE, FAIL_START, FINISH }

        fun deadlineAction(current: CaptureAttempt?, deadline: Long): DeadlineAction = when {
            !acceptsLaunch(current) || deadline != deadlineElapsedMs -> DeadlineAction.IGNORE
            launchSucceeded -> DeadlineAction.FINISH
            else -> DeadlineAction.FAIL_START
        }

        fun launchTimedOut(now: Long): Boolean = deadlineElapsedMs?.let { now >= it } == true

        fun confirmLaunch(now: Long): Boolean {
            if (!launchWasStarted || isCancelled || launchTimedOut(now)) return false
            launchSucceeded = true
            return true
        }

        fun markLaunchSettled() { launchSettled.countDown() }
        fun awaitLaunchSettled(): Boolean {
            launchSettled.await()
            return launchSucceeded
        }
        fun markPreparationSettled() { preparationSettled.countDown() }
        fun awaitPreparationSettled() { preparationSettled.await() }
        @Volatile var shouldDeliver = true
            private set

        fun acceptsLaunch(current: CaptureAttempt?): Boolean = this === current && !isFinishing && !isCancelled

        fun beginFinish(current: CaptureAttempt?): Boolean =
            this === current && finishAccepted.compareAndSet(false, true)

        fun canFinish(captureStarted: Boolean): Boolean =
            captureStarted && launchWasStarted && !isFinishing && !isCancelled

        fun shouldFinishAfterTraceExpiry(finishMode: DiagnosticFinishMode): Boolean =
            finishMode == DiagnosticFinishMode.ON_RETURN

        companion object {
            fun consumeStoppedTraceOrUnavailable(
                stopped: PerfettoTrace.StopResult,
                consume: () -> PerfettoTrace.StopResult,
            ): PerfettoTrace.StopResult = try {
                consume()
            } catch (error: java.io.IOException) {
                DpisLog.e("feedback diagnostic perfetto trace export failed", error)
                PerfettoTrace.StopResult.unavailable(
                    stopped.sizeBytes,
                    stopped.truncated,
                    error.message ?: error::class.java.simpleName,
                )
            }
        }

        fun cancelDelivery() {
            shouldDeliver = false
        }

        fun claimForegroundServiceStop(): Boolean = foregroundServiceStopIssued.compareAndSet(false, true)
    }

    companion object {
        private const val FOREGROUND_CHECK_INTERVAL_MS = 1_000L
        private const val FOREGROUND_CHECK_DIAGNOSTIC_EVERY = 10
        private const val PERFETTO_LIVENESS_POLL_INTERVAL_MS = 500L
        private const val PERFETTO_FINISHED_CONFIRMATION_COUNT = 2

        @JvmStatic
        private fun summaryInput(request: Request?): SummaryBuilder.Input? = request?.let {
            SummaryBuilder.Input(it.packageName, it.label, it.versionName, it.scopeKnown, it.inScope,
                it.dpisEnabled, it.previewFromGlobalPrefill, viewportSummary(it), it.viewportApplyMode,
                it.fontScalePercent,
                it.fontApplyMode,
                it.typefaceId,
                it.fontHookDomainsRaw,
                it.dpisUserId,
                it.targetUserId
            )
        }

        @JvmStatic
        private fun viewportSummary(request: Request?): String {
            val spec = request?.viewportTargetSpec ?: return "off"
            return when {
                spec.isRelativeScale -> "scale=${AppConfigInput.formatScaleMilliPercent(spec.scaleMilliPercent())}"
                spec.isAbsoluteDp -> "widthDp=${spec.absoluteWidthDp()}"
                else -> "off"
            }
        }

        private fun samePackage(first: String?, second: String?): Boolean = valueOrEmpty(first) == valueOrEmpty(second)

        private fun rootProvider(rootAccess: RootAccessProbe.Result?): String =
            rootAccess?.provider?.takeUnless { it.isBlank() } ?: "unknown"

        private fun formatTime(millis: Long): String =
            SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(millis))

        private fun valueOrEmpty(value: String?): String = value?.trim() ?: ""

        private fun normalizeNullableString(value: String?): String? = valueOrEmpty(value).takeIf { it.isNotEmpty() }
    }
}
