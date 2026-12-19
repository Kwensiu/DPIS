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
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Coordinates one feedback diagnostic recording and its asynchronous packaging inputs. */
class Coordinator private constructor(
    val host: Host,
    private val handler: Handler,
    private val probeExecutor: ExecutorService,
    private val packagingExecutor: ExecutorService,
    private val cleanupExecutor: ExecutorService,
    private val finishScheduler: ScheduledExecutorService,
    private val summaryBuilder: SummaryBuilder,
    @Suppress("UNUSED_PARAMETER") marker: Unit
) {
    constructor(host: Host) : this(
        host,
        Handler(Looper.getMainLooper()),
        Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadScheduledExecutor(),
        SummaryBuilder(),
        Unit
    )

    internal constructor(
        host: Host,
        handler: Handler,
        executor: ExecutorService,
        finishScheduler: ScheduledExecutorService,
        summaryBuilder: SummaryBuilder
    ) : this(
        host,
        handler,
        executor,
        Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadExecutor(),
        finishScheduler,
        summaryBuilder,
        Unit,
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
        fun dpisPackageName(): String?
        fun rootAccess(): RootAccessProbe.Result
        fun systemHooksEnabled(): Boolean
        fun probeHooksEnabled(): Boolean = false
        fun notificationPermissionGranted(): Boolean = true
        fun hookPlanDiagnostics(packageName: String?): HookPlanDiagnostics? = null
        fun currentTimeMillis(): Long
        fun onFeedbackDiagnosticStarted()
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
    private var runningStartedAtMillis = 0L
    @Volatile private var runningTargetLaunchStarted = false
    private val finishing = AtomicBoolean(false)
    private var requestedPerfettoDurationMs = 0L
    private var traceStartedElapsedMs = 0L
    private var lastObservedForegroundPackage: String? = null
    private val foregroundCheckSeq = AtomicInteger(0)
    private val timelineLock = Any()
    private val runningTimelineEvents = ArrayList<String>()
    @Volatile private var runningPerfettoTrace: PerfettoTrace? = null

    private val activeHandler: Handler get() = handler
    private val activeFinishScheduler: ScheduledExecutorService get() = finishScheduler
    private val activeSummaryBuilder: SummaryBuilder get() = summaryBuilder
    private var pendingFinish: ScheduledFuture<*>? = null
    @Volatile private var packagingFuture: Future<*>? = null
    @Volatile private var livenessPollerActive = false
    private var livenessPollerFuture: Future<*>? = null

    fun start(request: Request?): Boolean {
        return start(request, PerfettoTrace.MAX_CAPTURE_DURATION_MS)
    }

    /**
     * Starts a diagnostic session, optionally skipping Perfetto when duration is non-positive.
     */
    @Synchronized
    fun start(request: Request?, perfettoDurationMs: Long): Boolean {
        if (running || request == null || !request.isValid()) return false
        running = true
        runningRequest = request
        foregroundCheckSeq.set(0)
        synchronized(timelineLock) { runningTimelineEvents.clear() }
        recordTimelineEvent("session requested")
        probeExecutor.execute {
            val rootAccess = ensureRootAccess()
            if (rootAccess.status != RootAccessProbe.Status.AVAILABLE) {
                activeHandler.post { failForMissingRoot(request) }
                return@execute
            }
            if (!isActiveRequest(request)) return@execute
            recordTimelineEvent("root available: ${rootProvider(rootAccess)}")
            val transportStatus = RuntimeTransport.start(request.packageName, null)
            if (!isActiveRequest(request)) {
                RuntimeTransport.cancel(null)
                return@execute
            }
            recordTimelineEvent(if (transportStatus.available) "runtime transport prepared" else transportStatus.message)
            // The optional service keeps the session runnable behind the target when enabled.
            // Capture continues if it is disabled or startup fails.
            // Serialize the request check and service start with cancel(), which stops it.
            synchronized(this@Coordinator) {
                if (!isActiveRequest(request)) return@execute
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
                recordTimelineEvent("perfetto not requested")
            } else {
                val perfettoStart = PerfettoTrace.start(null, perfettoDurationMs)
                runningPerfettoTrace = perfettoStart.trace
                requestedPerfettoDurationMs = perfettoDurationMs
                traceStartedElapsedMs = SystemClock.elapsedRealtime()
                RuntimeHotPathEvents.armCounterWindow(perfettoDurationMs)
                if (!isActiveRequest(request)) {
                    host.stopFeedbackDiagnosticForegroundService()
                    runningPerfettoTrace = null
                    perfettoStart.trace?.discard()
                    RuntimeTransport.cancel(null)
                    return@execute
                }
                recordTimelineEvent(if (perfettoStart.available) "perfetto trace prepared" else "perfetto unavailable: ${perfettoStart.note}")
                if (!perfettoStart.available || perfettoStart.trace == null) {
                    host.stopFeedbackDiagnosticForegroundService()
                    RuntimeTransport.cancel(null)
                    clearRunningState()
                    activeHandler.post { host.onFeedbackDiagnosticUnavailable() }
                    return@execute
                }
                startPerfettoLivenessPoller(perfettoStart.trace)
            }
            if (!isActiveRequest(request)) return@execute
            val selfTest = TransportSelfTest.runUiTransportSelfTest(request.packageName, null)
            recordTimelineEvent(if (selfTest.uiWriteReadOk) "runtime transport self-test ok" else "runtime transport self-test failed: ${selfTest.message}")
            if (!isActiveRequest(request)) return@execute
            recordTimelineEvent("root force-stop/start requested")
            val launched = host.restartTargetAppForDiagnostic(request.packageName)
            recordTimelineEvent(if (launched) "root force-stop/start succeeded" else "root force-stop/start failed")
            activeHandler.post { startAfterRootLaunch(request, launched) }
        }
        return true
    }

    fun isRunning(): Boolean = running

    /** Ends an automation capture through the normal packaging path. */
    fun finishForAutomation(): Boolean {
        if (!running || !runningTargetLaunchStarted || finishing.get()) return false
        requestFinish("diagnostic timer elapsed")
        return true
    }

    @Synchronized
    fun cancel() {
        cancelPendingFinish()
        stopPerfettoLivenessPoller()
        host.stopFeedbackDiagnosticForegroundService()
        RuntimeEvents.cancel()
        RuntimeTransport.cancel(null)
        val trace = runningPerfettoTrace
        runningPerfettoTrace = null
        if (packagingFuture != null) {
            recordTimelineEvent("diagnostic phase: PACKAGING -> CANCELLED")
        }
        packagingFuture?.cancel(true)
        packagingFuture = null
        trace?.let { cleanupExecutor.execute(it::discard) }
        clearRunningState()
        activeHandler.removeCallbacksAndMessages(null)
    }

    fun shutdown() {
        cancel()
        activeFinishScheduler.shutdownNow()
        probeExecutor.shutdownNow()
        packagingExecutor.shutdownNow()
        cleanupExecutor.shutdownNow()
    }

    fun onDpisResumed() {
        if (DiagnosticFinishPolicy.canFinishAfterDpisResume(
                running,
                runningTargetLaunchStarted,
                finishing.get(),
            )
        ) {
            requestFinish("foreground returned to DPIS")
        }
    }

    fun scheduleFinishAfterDelay(delayMs: Long): Boolean {
        if (!running || !runningTargetLaunchStarted || finishing.get() || delayMs <= 0L) return false
        cancelPendingFinish()
        val fallbackDelayMs = delayMs + PERFETTO_LIVENESS_FALLBACK_GRACE_MS
        val remainingDelayMs = if (traceStartedElapsedMs > 0L) {
            (traceStartedElapsedMs + fallbackDelayMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else {
            fallbackDelayMs
        }
        pendingFinish = activeFinishScheduler.schedule(
            { requestFinish("diagnostic timer elapsed") },
            remainingDelayMs,
            TimeUnit.MILLISECONDS,
        )
        return true
    }

    private fun requestFinish(reason: String) {
        if (!running || !runningTargetLaunchStarted) return
        if (!finishing.compareAndSet(false, true)) return
        cancelPendingFinish()
        stopPerfettoLivenessPoller()
        activeHandler.removeCallbacksAndMessages(null)
        recordTimelineEvent(reason)
        recordTimelineEvent("diagnostic phase: CAPTURING -> FINISHING (reason=$reason)")
        host.stopFeedbackDiagnosticForegroundService()
        if (reason != "foreground returned to DPIS") {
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
                activeHandler.post { host.onFeedbackDiagnosticAutoFinished() }
            }

        }
        packagingFuture = packagingExecutor.submit(::finishInBackground)
    }

    private fun failForMissingRoot(request: Request) {
        if (!running || runningRequest !== request) return
        host.stopFeedbackDiagnosticForegroundService()
        clearRunningState()
        host.onFeedbackDiagnosticRootRequired()
    }

    private fun startAfterRootLaunch(request: Request, launched: Boolean) {
        if (!running || runningRequest !== request) return
        if (!launched) {
            host.stopFeedbackDiagnosticForegroundService()
            RuntimeEvents.cancel()
            RuntimeTransport.cancel(null)
            val trace = runningPerfettoTrace
            runningPerfettoTrace = null
            trace?.let { cleanupExecutor.execute(it::discard) }
            clearRunningState()
            host.onFeedbackDiagnosticUnavailable()
            return
        }
        runningStartedAtMillis = host.currentTimeMillis()
        RuntimeEvents.start(request.packageName, request)
        recordTimelineEvent("diagnostic phase: PREPARING -> CAPTURING (package=${request.packageName})")
        recordTimelineEvent("session started")
        recordTimelineEvent("app config resolved")
        DpisLog.i("feedback diagnostic session started: package=${request.packageName}, versionName=${valueOrEmpty(request.versionName)}")
        runningTargetLaunchStarted = true
        lastObservedForegroundPackage = request.packageName
        host.onFeedbackDiagnosticStarted()
        scheduleForegroundCheck()
    }

    private fun ensureRootAccess(): RootAccessProbe.Result = RootAccessProbe.refreshBlocking()

    private fun scheduleForegroundCheck() {
        activeHandler.postDelayed(::checkForegroundPackage, FOREGROUND_CHECK_INTERVAL_MS)
    }

    private fun checkForegroundPackage() {
        if (!running) return
        probeExecutor.execute {
            val sequence = foregroundCheckSeq.incrementAndGet()
            val shouldRecord = sequence % FOREGROUND_CHECK_DIAGNOSTIC_EVERY == 1
            if (shouldRecord) recordTimelineEvent("foreground check started #$sequence")
            val packageName = ForegroundAppReader.readForegroundPackage()
            if (shouldRecord) {
                recordTimelineEvent("foreground check completed #$sequence package=${valueOrEmpty(packageName)}")
            }
            activeHandler.post { handleForegroundPackage(packageName) }
        }
    }

    private fun handleForegroundPackage(packageName: String?) {
        if (!running) return
        val request = runningRequest ?: return
        if (samePackage(packageName, request.packageName)) {
            scheduleForegroundCheck()
            return
        }
        if (samePackage(packageName, host.dpisPackageName())) {
            recordTimelineEvent("foreground returned to DPIS")
            onDpisResumed()
            return
        }
        if (!packageName.isNullOrBlank() && !samePackage(packageName, lastObservedForegroundPackage)) {
            recordTimelineEvent("foreground changed to $packageName")
            lastObservedForegroundPackage = packageName
        }
        scheduleForegroundCheck()
    }

    private fun finishInBackground() {
        if (Thread.currentThread().isInterrupted) return
        val request = runningRequest ?: return
        val startedAt = runningStartedAtMillis
        val launched = runningTargetLaunchStarted
        recordTimelineEvent("session finished")
        // Every step below can block on root shell work or byte copies, and the timeline is only
        // flushed into the package at the end. Persist the boundaries so a packaging phase that
        // outlives the caller stays localizable instead of leaving no trace at all.
        DpisLog.i("feedback diagnostic finish started: package=${request.packageName}")
        val performanceSnapshot = RuntimeEvents.stopPerformanceSnapshot()
        if (Thread.currentThread().isInterrupted) return
        val runtimeEvents = RuntimeEvents.stopSnapshot()
        if (Thread.currentThread().isInterrupted) return
        val transportSnapshot = RuntimeTransport.stopSnapshot(null)
        if (Thread.currentThread().isInterrupted) return
        val trace = runningPerfettoTrace
        runningPerfettoTrace = null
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
                File(directory).apply { mkdirs() }
                    .resolve("dpis-perfetto-${startedAt}-${request.packageName.hashCode()}.pftrace")
            }
            perfettoStop = trace.consumeStoppedTrace(perfettoStop, destination)
            if (Thread.currentThread().isInterrupted) return
            DpisLog.i(
                "feedback diagnostic finish: perfetto export done " +
                    "(available=${perfettoStop.available}, sizeBytes=${perfettoStop.sizeBytes}, " +
                    "path=${perfettoStop.traceFilePath ?: "none"})"
            )
        }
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
        val finishedAt = host.currentTimeMillis()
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
        clearRunningState()
        packagingFuture = null
        result.timelineEvents.add(
            "${formatTime(finishedAt)} diagnostic phase: FINISHING -> PACKAGING",
        )
        activeHandler.post { host.onFeedbackDiagnosticFinished(result) }
    }

    private fun clearRunningState() {
        stopPerfettoLivenessPoller()
        running = false
        runningRequest = null
        runningStartedAtMillis = 0L
        runningTargetLaunchStarted = false
        finishing.set(false)
        requestedPerfettoDurationMs = 0L
        traceStartedElapsedMs = 0L
        lastObservedForegroundPackage = null
        foregroundCheckSeq.set(0)
        synchronized(timelineLock) { runningTimelineEvents.clear() }
        runningPerfettoTrace = null
        packagingFuture = null
    }

    private fun cancelPendingFinish() {
        pendingFinish?.cancel(false)
        pendingFinish = null
    }

    private fun startPerfettoLivenessPoller(trace: PerfettoTrace) {
        if (livenessPollerActive) return
        livenessPollerActive = true
        recordTimelineEvent("perfetto liveness poller started")
        livenessPollerFuture = probeExecutor.submit {
            recordTimelineEvent("poller task entered")
            var iterations = 0
            var aliveCount = 0
            var finishedCount = 0
            var unknownCount = 0
            var maxLivenessMs = 0L
            var totalLivenessMs = 0L
            var finishedAttempts = 0
            var continuePolling = true
            try {
                while (continuePolling && running && runningPerfettoTrace === trace && !finishing.get()) {
                    try {
                        Thread.sleep(PERFETTO_LIVENESS_POLL_INTERVAL_MS)
                    } catch (_: InterruptedException) {
                        continuePolling = false
                        continue
                    }
                    if (!running || runningPerfettoTrace !== trace || finishing.get()) break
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
                                recordTimelineEvent("perfetto exited detected (attempt=$finishedAttempts)")
                                requestFinish("perfetto exited")
                                continuePolling = false
                            }
                        }
                    }
                }
            } finally {
                val lastProbe = trace.lastProbe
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

    private fun isActiveRequest(request: Request): Boolean = running && runningRequest === request

    private fun recordTimelineEvent(event: String?) {
        val normalized = valueOrEmpty(event)
        if (normalized.isNotEmpty()) synchronized(timelineLock) {
            runningTimelineEvents.add("${formatTime(host.currentTimeMillis())} $normalized")
        }
    }

    companion object {
        private const val FOREGROUND_CHECK_INTERVAL_MS = 1_000L
        private const val FOREGROUND_CHECK_DIAGNOSTIC_EVERY = 10
        private const val PERFETTO_LIVENESS_POLL_INTERVAL_MS = 500L
        private const val PERFETTO_FINISHED_CONFIRMATION_COUNT = 2
        private const val PERFETTO_LIVENESS_FALLBACK_GRACE_MS = 120_000L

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
