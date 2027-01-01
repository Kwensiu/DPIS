package io.github.kwensiu.dpis.diagnostics

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.device.DiagnosticForegroundService
import io.github.kwensiu.dpis.diagnostics.device.TargetAppLauncher
import io.github.kwensiu.dpis.diagnostics.device.PerfettoTrace
import io.github.kwensiu.dpis.root.RootAccessProbe
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Retained owner for one feedback diagnostic page session.
 *
 * It deliberately does not retain an Activity or Compose presentation. A replacement Activity
 * attaches after a configuration change, while collection and package construction keep running.
 */
class Session(context: Context) {
    private val targetAppLauncher = TargetAppLauncher(context.applicationContext)
    interface Host {
        fun hookPlanDiagnostics(packageName: String?): Coordinator.Host.HookPlanDiagnostics? = null
        fun restartTargetAppForDiagnostic(packageName: String): Boolean
        fun launchTargetAppForDiagnostic(packageName: String): Boolean
        fun systemHooksEnabled(): Boolean
        fun probeHooksEnabled(): Boolean
        fun notificationPermissionGranted(): Boolean
        fun onTargetAppLaunchSucceeded() {}
        fun onRecordingStarted(startedAtElapsedMillis: Long)
        fun onFinishing() {}
        fun onStartUnavailable(rootRequired: Boolean)
        fun onPackagingStarted()
        fun onPackageReady(diagnosticPackage: ExportBuilder.DiagnosticPackage)
        fun onPackagingFailed()
        fun onDiagnosticCancelled() {}
        fun onAutoFinished()
    }

    private val applicationContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val backgroundToastThread = HandlerThread("DpisDiagnosticToast").apply { start() }
    private val backgroundToastHandler = Handler(backgroundToastThread.looper)
    private val exportBuilder = ExportBuilder(applicationContext)
    private val exportExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile
    private var packagingFuture: java.util.concurrent.Future<*>? = null

    @Volatile
    private var host: Host? = null

    @Volatile
    private var currentPhase = DiagnosticPhase.IDLE

    @Volatile
    private var completedPackage: ExportBuilder.DiagnosticPackage? = null

    private var recordingStartedAtElapsedMillis = 0L

    private var durationEnabled = false
    private var durationSeconds = 30

    @Volatile
    // Invalidates a package build that outlives the page/session which started it.
    private var sessionGeneration = 0L

    private val coordinator: Coordinator by lazy(LazyThreadSafetyMode.NONE) {
        Coordinator(object : Coordinator.Host {
        override fun restartTargetAppForDiagnostic(packageName: String?): Boolean {
            return packageName?.let { host?.restartTargetAppForDiagnostic(it) } ?: false
        }
        override fun launchTargetAppForDiagnostic(packageName: String?): Boolean {
            return packageName?.let { host?.launchTargetAppForDiagnostic(it) ?: targetAppLauncher.launchForDiagnostic(it) } ?: false
        }
        override fun dpisPackageName(): String = applicationContext.packageName

            override fun diagnosticCacheDirectory(): String =
                applicationContext.cacheDir.absolutePath

        override fun rootAccess(): RootAccessProbe.Result = RootAccessProbe.cachedResult()

        override fun systemHooksEnabled(): Boolean = host?.systemHooksEnabled() ?: false

        override fun probeHooksEnabled(): Boolean = host?.probeHooksEnabled() ?: false

        override fun notificationPermissionGranted(): Boolean =
            host?.notificationPermissionGranted() ?: false

        override fun hookPlanDiagnostics(packageName: String?): Coordinator.Host.HookPlanDiagnostics? =
            host?.hookPlanDiagnostics(packageName)

        override fun currentTimeMillis(): Long = System.currentTimeMillis()

        override fun onFeedbackDiagnosticStarted() {
            recordingStartedAtElapsedMillis = SystemClock.elapsedRealtime()
            currentPhase = DiagnosticPhase.CAPTURING
            if (durationEnabled) {
                this@Session.coordinator.scheduleFinishAfterDelay(durationSeconds * 1_000L)
            }
            host?.onRecordingStarted(recordingStartedAtElapsedMillis)
        }

        override fun onTargetAppLaunchSucceeded() {
            host?.onTargetAppLaunchSucceeded()
        }

        override fun onFeedbackDiagnosticFinishing() {
            currentPhase = DiagnosticPhase.FINISHING
            host?.onFinishing()
        }

        override fun onFeedbackDiagnosticUnavailable() {
            currentPhase = DiagnosticPhase.FAILED
            notifyHost { it.onStartUnavailable(false) }
            currentPhase = DiagnosticPhase.IDLE
        }

        override fun onFeedbackDiagnosticRootRequired() {
            currentPhase = DiagnosticPhase.FAILED
            notifyHost { it.onStartUnavailable(true) }
            currentPhase = DiagnosticPhase.IDLE
        }

        override fun onFeedbackDiagnosticFinished(result: Coordinator.Result?) {
            if (result == null) {
                currentPhase = DiagnosticPhase.FAILED
                host?.onPackagingFailed()
                return
            }
            currentPhase = DiagnosticPhase.PACKAGING
            appendPhaseEvent(result, "FINISHING -> PACKAGING")
            val generation = sessionGeneration
            packagingFuture = exportExecutor.submit { buildPackage(result, generation) }
            host?.onPackagingStarted()
        }

        override fun onFeedbackDiagnosticAutoFinished() {
            notifyHost { it.onAutoFinished() }
        }

        override fun showFeedbackDiagnosticAutoFinishedToastInBackground(): Throwable? {
            val completed = CountDownLatch(1)
            var failure: Throwable? = null
            backgroundToastHandler.post {
                try {
                    Toast.makeText(
                        applicationContext,
                        R.string.feedback_diagnostic_auto_finished,
                        Toast.LENGTH_LONG,
                    ).show()
                } catch (throwable: Throwable) {
                    failure = throwable
                } finally {
                    completed.countDown()
                }
            }
            if (!completed.await(1L, TimeUnit.SECONDS)) {
                return IllegalStateException("background toast handler timed out")
            }
            return failure
        }

        override fun startFeedbackDiagnosticForegroundService(
            durationMs: Long,
        ): Coordinator.Host.ForegroundServiceStartResult =

            DiagnosticForegroundService.start(applicationContext, durationMs)

        override fun stopFeedbackDiagnosticForegroundService() =
            DiagnosticForegroundService.stop(applicationContext)

        })
    }

    fun attachHost(host: Host) {
        this.host = host
        replayCurrentState(host)
    }

    fun detachHost() {
        host = null
    }

    fun start(
        request: Coordinator.Request,
        durationEnabled: Boolean,
        durationSeconds: Int,
        perfettoEnabled: Boolean = false,
        startMode: DiagnosticStartMode = DiagnosticStartMode.RESTART_TARGET,
        finishMode: DiagnosticFinishMode = DiagnosticFinishMode.ON_RETURN,
    ): Boolean {
        if (currentPhase != DiagnosticPhase.IDLE &&
            currentPhase != DiagnosticPhase.READY &&
            currentPhase != DiagnosticPhase.FAILED &&
            currentPhase != DiagnosticPhase.CANCELLED
        ) return false
        currentPhase = DiagnosticPhase.PREPARING
        completedPackage = null
        sessionGeneration++
        this.durationEnabled = durationEnabled
        this.durationSeconds = durationSeconds.coerceAtLeast(1)
        val perfettoDurationMs = DiagnosticCapturePlan.perfettoDurationMs(
            perfettoEnabled = perfettoEnabled,
            durationEnabled = durationEnabled,
            durationSeconds = this.durationSeconds,
            defaultDurationMs = PerfettoTrace.SAFE_CAPTURE_DURATION_MS,
        )
        val started = coordinator.start(request, perfettoDurationMs, startMode, finishMode)
        if (!started) {
            currentPhase = DiagnosticPhase.IDLE
        }
        return started
    }

    fun isRunning(): Boolean = coordinator.isRunning()

    fun finishForAutomation(): Boolean = coordinator.finishForAutomation()

    fun finishForManualStop(): Boolean = coordinator.finishForManualStop()

    internal fun phase(): DiagnosticPhase {
        val phase = currentPhase
        return if (phase == DiagnosticPhase.CAPTURING && coordinator.isFinishing()) {
            DiagnosticPhase.FINISHING
        } else {
            phase
        }
    }

    fun onDpisResumed() {
        coordinator.onDpisResumed()
    }

    fun onDpisBackgrounded() {
        coordinator.onDpisBackgrounded()
    }

    fun hasPageState(): Boolean = currentPhase != DiagnosticPhase.IDLE || isRunning() || completedPackage != null

    fun diagnosticPackage(): ExportBuilder.DiagnosticPackage? = completedPackage

    fun clearCompletedPackage() {
        if (!isRunning()) {
            completedPackage = null
            currentPhase = DiagnosticPhase.IDLE
        }
    }

    fun cancel() {
        sessionGeneration++
        packagingFuture?.cancel(true)
        packagingFuture = null
        coordinator.cancel()
        completedPackage = null
        currentPhase = DiagnosticPhase.CANCELLED
        notifyHost { it.onDiagnosticCancelled() }
        currentPhase = DiagnosticPhase.IDLE
    }

    fun shutdown() {
        sessionGeneration++
        detachHost()
        coordinator.shutdown()
        completedPackage = null
        exportExecutor.shutdownNow()
        backgroundToastThread.quitSafely()
    }

    private fun buildPackage(result: Coordinator.Result, generation: Long) {
        val built = try {
            exportBuilder.buildPackage(result)
        } catch (error: IOException) {
            DpisLog.e("diagnostic package build failed (io)", error)
            null
        } catch (error: RuntimeException) {
            DpisLog.e("diagnostic package build failed (runtime)", error)
            null
        } catch (error: Throwable) {
            mainHandler.post {
                if (generation == sessionGeneration) {
                    DiagnosticForegroundService.stop(applicationContext)
                }
            }
            throw error
        }
        if (generation != sessionGeneration) {
            built?.deleteZipFile()
            return
        }
        if (built == null && Thread.currentThread().isInterrupted) return
        mainHandler.post {
            if (generation != sessionGeneration) {
                // Rechecking ownership can wait behind a save to a document provider.
                if (built != null) DiagnosticPackageCache.fileOperationsExecutor.execute { built.deleteZipFile() }
                return@post
            }
            if (built == null) {
                currentPhase = DiagnosticPhase.FAILED
                appendPhaseEvent(result, "PACKAGING -> FAILED")
                host?.onPackagingFailed()
            } else {
                completedPackage = built
                currentPhase = DiagnosticPhase.READY
                appendPhaseEvent(result, "PACKAGING -> READY (size=${built.zipSizeBytes})")
                appendFinishedNotificationEvent(result)
                host?.onPackageReady(built)
            }
        }
    }

    private fun appendFinishedNotificationEvent(result: Coordinator.Result) {
        val failure = DiagnosticForegroundService.postFinishedNotification(applicationContext)
        if (failure == null) {
            appendPhaseEvent(result, "finished notification posted")
        } else {
            appendPhaseEvent(
                result,
                "finished notification failed: ${failure.message ?: failure::class.java.simpleName}",
            )
        }
    }

    private fun replayCurrentState(host: Host) {
        when (phase()) {
            DiagnosticPhase.CAPTURING -> host.onRecordingStarted(recordingStartedAtElapsedMillis)
            DiagnosticPhase.FINISHING -> host.onFinishing()
            DiagnosticPhase.PACKAGING -> host.onPackagingStarted()
            DiagnosticPhase.READY -> completedPackage?.let(host::onPackageReady)
            DiagnosticPhase.FAILED -> host.onPackagingFailed()
            DiagnosticPhase.IDLE, DiagnosticPhase.PREPARING, DiagnosticPhase.CANCELLED -> Unit
        }
    }

    private fun appendPhaseEvent(result: Coordinator.Result, transition: String) {
        result.timelineEvents.add(
            "${formatTimelineTime(System.currentTimeMillis())} diagnostic phase: $transition",
        )
    }

    private fun formatTimelineTime(timeMillis: Long): String =
        SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timeMillis))

    private fun notifyHost(callback: (Host) -> Unit) {
        mainHandler.post {
            host?.let(callback)
        }
    }
}
