package io.github.kwensiu.dpis.diagnostics

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.applist.InstalledAppCatalogPolicy
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.device.TargetAppLauncher
import io.github.kwensiu.dpis.hooks.FontMode
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.root.RootAppProcessLauncher
import java.io.File
import java.util.UUID


/**
 * Debug-only automatic diagnostic host.
 *
 * This is neither the Quick Config page nor the feedback-diagnostic page. It exists so a
 * device-side automation can run one complete capture without a confirmation dialog or a manual
 * tap. It owns no collection logic: it builds the same [Coordinator.Request] the normal page
 * builds from [DpisConfigStore], then drives the existing [Session].
 *
 * Admitted only when [BuildConfig.DEBUG], the explicit [ACTION_RUN] action, and [EXTRA_TOKEN]
 * all match. No normal user-facing entry point reaches it.
 */
class DiagnosticAutomationActivity : ComponentActivity() {
    private val launcher = TargetAppLauncher(this)
    private val processLauncher = RootAppProcessLauncher(this)
    private var session: Session? = null
    private var store: DpisConfigStore? = null
    private var experimentLabel: String = ""
    private var sessionId: String = ""
    private var targetPackage: String = ""
    private var screenWakeLock: PowerManager.WakeLock? = null
    // Resolve the optional hook-plan evidence while the automation host is still foreground.
    // ColorOS may freeze this process after QQ takes focus; repeating config resolution during
    // packaging can then delay or prevent package_ready even though collection already ended.
    private var hookPlanDiagnosticsCache: Coordinator.Host.HookPlanDiagnostics? = null

    private val host = Host()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val admission = admit(intent)
        if (admission == null) {
            Log.w(TAG, "rejected: automation gate not satisfied")
            finish()
            return
        }
        experimentLabel = admission.experimentLabel
        sessionId = UUID.randomUUID().toString()
        targetPackage = admission.request.packageName
        val activeSession = Session(applicationContext)
        if (!DiagnosticAutomationSessionRegistry.install(activeSession, sessionId, experimentLabel)) {
            Log.w(TAG, "rejected: another automation session is still active")
            finish()
            return
        }
        acquireScreenWakeLock(admission.durationSeconds)
        store = DpisApplication.getActiveHookConfigStore(this)
        hookPlanDiagnosticsCache = resolveHookPlanDiagnostics(
            store,
            admission.request.packageName,
        )
        runCatching { statusFile().delete() }
        writeStatus(
            "starting",
            mapOf(
                "targetPackage" to admission.request.packageName,
                "sessionId" to sessionId,
                "durationSeconds" to admission.durationSeconds.toString(),
                "startedElapsedMs" to SystemClock.elapsedRealtime().toString(),
                "startedEpochMs" to System.currentTimeMillis().toString(),
            ),
        )
        session = activeSession
        activeSession.attachHost(host)
        val started = activeSession.start(
            admission.request,
            durationEnabled = true,
            durationSeconds = admission.durationSeconds,
            perfettoEnabled = admission.perfettoEnabled,
        )
        if (!started) {
            writeStatus("start_unavailable", mapOf("reason" to "Session.start returned false"))
            DiagnosticAutomationSessionRegistry.clear(activeSession)
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action != ACTION_STOP ||
            intent.getStringExtra(EXTRA_TOKEN) != AUTOMATION_TOKEN ||
            intent.getStringExtra(EXTRA_SESSION_ID) != sessionId
        ) {
            return
        }
        writeStatus("stop_requested")
        val accepted = DiagnosticAutomationSessionRegistry.finish(sessionId)
        writeStatus(
            if (accepted) "stop_accepted" else "stop_unavailable",
            mapOf("phase" to (session?.phase()?.name ?: "none")),
        )
    }

    /**
     * The target app owns the foreground for the whole capture, so this host is stopped almost
     * immediately after it starts the session. Stopping must not tear the session down; only a
     * real destroy (or the session finishing on its own) ends collection.
     */
    override fun onStop() {
        super.onStop()
        writeStatus("host_backgrounded")
    }

    override fun onDestroy() {
        // The target app takes focus for the whole capture and ColorOS may destroy this host
        // Activity while the retained Session is still packaging. Keep the host attached until a
        // terminal callback; otherwise the ZIP is built but package_ready/status delivery is lost.
        if (session?.phase() == DiagnosticPhase.IDLE || session == null) {
            session?.let(DiagnosticAutomationSessionRegistry::clear)
            session?.detachHost()
            session = null
        } else {
            writeStatus("host_destroyed_session_retained")
        }
        releaseScreenWakeLock()
        super.onDestroy()
    }

    private fun finishAutomation() {
        val activeSession = session
        session = null
        activeSession?.let(DiagnosticAutomationSessionRegistry::clear)
        activeSession?.detachHost()
        releaseScreenWakeLock()
        finish()
    }

    /**
     * The automation host is intentionally backgrounded behind the target app. Keep the display
     * awake for this debug-only capture so SurfaceFlinger can emit real frame timeline rows for
     * the injected workload; normal diagnostic sessions do not use this lock.
     */
    private fun acquireScreenWakeLock(durationSeconds: Int) {
        runCatching {
            val manager = getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION") // Required to wake the display for this debug-only capture.
            screenWakeLock = manager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "dpis:diagnostic-automation-screen",
            ).apply {
                setReferenceCounted(false)
                acquire(durationSeconds * 1_000L + SCREEN_WAKE_LOCK_GRACE_MS)
            }
        }.onFailure {
            writeStatus("screen_wake_lock_failed", mapOf("reason" to (it.message ?: it::class.java.simpleName)))
        }
    }

    private fun releaseScreenWakeLock() {
        val lock = screenWakeLock ?: return
        screenWakeLock = null
        runCatching {
            if (lock.isHeld) lock.release()
        }
    }

    private fun admit(rawIntent: Intent?): Admission? {
        if (!BuildConfig.DEBUG) return null
        if (rawIntent?.action != ACTION_RUN) return null
        if (rawIntent.getStringExtra(EXTRA_TOKEN) != AUTOMATION_TOKEN) return null
        val packageName = rawIntent.getStringExtra(EXTRA_TARGET_PACKAGE)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_TARGET_PACKAGE
        val installed = runCatching {
            packageManager.getPackageInfo(packageName, 0)
        }.getOrNull() ?: return null
        val durationSeconds = (rawIntent.getIntExtra(EXTRA_DURATION_MS, DEFAULT_DURATION_MS) / 1_000)
            .coerceIn(MIN_DURATION_SECONDS, MAX_DURATION_SECONDS)
        val configStore = DpisApplication.getActiveHookConfigStore(this) ?: return null
        val request = buildRequest(configStore, packageName, installed.versionName.orEmpty())
            ?: return null
        return Admission(
            request,
            rawIntent.getStringExtra(EXTRA_EXPERIMENT_LABEL).orEmpty(),
            durationSeconds,
            rawIntent.getBooleanExtra(EXTRA_PERFETTO_ENABLED, true),
        )
    }

    /**
     * Mirrors the persisted-config request the normal feedback page builds. Nothing here
     * overrides viewport, font mode, TTL, generation or cache settings.
     */
    private fun buildRequest(
        configStore: DpisConfigStore,
        packageName: String,
        versionName: String,
    ): Coordinator.Request? {
        val scopePackages: Set<String> = runCatching {
            DpisApplication.xposedService?.scope?.let(::HashSet)
        }.getOrNull().orEmpty()
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0))
                .toString()
        }.getOrDefault(packageName)
        val item: AppListItem = InstalledAppCatalogPolicy.createAppListItem(
            configStore,
            scopePackages,
            scopeKnown = DpisApplication.xposedService != null,
            label,
            packageName,
            systemApp = false,
            hyperOsNativeProxyCandidate = false,
            installed = true,
            icon = null,
        )
        return Coordinator.Request.fromPersisted(item, null, versionName, configStore)
            .takeIf { it.isValid() }
    }

    private fun resolveHookPlanDiagnostics(
        configStore: DpisConfigStore?,
        packageName: String?,
    ): Coordinator.Host.HookPlanDiagnostics? {
        if (configStore == null || packageName.isNullOrBlank()) return null
        return runCatching {
            val plan = DiagnosticHookPlanResolver.resolve(configStore, packageName)
                ?: return@runCatching null
            Coordinator.Host.HookPlanDiagnostics(
                viewportHandlingEnabled = plan.viewportEnabled,
                fontHandlingEnabled = plan.fontMode != FontMode.OFF,
                resourcesImplRouteEnabled = plan.resourcesImplHookEnabled,
                resourcesReadRouteEnabled = plan.resourcesReadHooksEnabled,
                resolvedViewportMode = plan.resolvedViewportMode,
            )
        }.onFailure {
            writeStatus("hook_plan_unavailable", mapOf("reason" to it.toString()))
        }.getOrNull()
    }

    private fun writeStatus(state: String, extra: Map<String, String> = emptyMap()) {
        val body = buildString {
            appendLine("state=$state")
            appendLine("emittedElapsedMs=${SystemClock.elapsedRealtime()}")
            appendLine("emittedEpochMs=${System.currentTimeMillis()}")
            appendLine("experimentLabel=$experimentLabel")
            appendLine("sessionId=$sessionId")
            extra.forEach { (key, value) -> appendLine("$key=$value") }
        }
        Log.i(TAG, body.replace('\n', ' ').trim())
        if (sessionId.isNotEmpty() &&
            !DiagnosticAutomationSessionRegistry.isCurrent(sessionId, experimentLabel)
        ) {
            return
        }
        // Status writes are low-frequency control-plane events. Keep them synchronous so a
        // terminal package_ready record cannot be lost when the registry is cleared immediately.
        runCatching { statusFile().appendText(body + "\n") }
    }

    private fun writeIdentityStatus(
        state: String,
        diagnosticPackage: ExportBuilder.DiagnosticPackage?,
        extra: Map<String, String> = emptyMap(),
    ) {
        val zipPath = diagnosticPackage?.zipFile?.absolutePath
        writeStatus(
            state,
            buildMap {
                putAll(extra)
                put("zipPath", zipPath ?: "none")
                put("zipBytes", (diagnosticPackage?.zipSizeBytes ?: 0L).toString())
                put("zipFileName", diagnosticPackage?.fileName.orEmpty())
                if (zipPath != null) {
                    put("zipSha256", sha256Of(File(zipPath)))
                }
            },
        )
    }

    private fun statusFile(): File = File(applicationContext.cacheDir, STATUS_FILE_NAME)

    /**
     * Leaves the target app stopped once the capture is over, so the next experiment starts from
     * a cold process instead of inheriting this run's warm state.
     */
    private fun stopTargetAfterCapture() {
        val packageName = targetPackage
        if (packageName.isBlank()) return
        val result = runCatching { processLauncher.forceStop(packageName) }.getOrNull()
        writeStatus(
            "target_stopped",
            mapOf(
                "targetPackage" to packageName,
                "exitCode" to (result?.code() ?: -1).toString(),
            ),
        )
    }

    private inner class Host : Session.Host {
        override fun restartTargetAppForDiagnostic(packageName: String): Boolean {
            writeStatus("restart_target", mapOf("targetPackage" to packageName))
            return launcher.restartForDiagnostic(packageName)
        }
        override fun launchTargetAppForDiagnostic(packageName: String): Boolean {
            writeStatus("launch_target", mapOf("targetPackage" to packageName))
            return launcher.launchForDiagnostic(packageName)
        }

        override fun systemHooksEnabled(): Boolean =
            store?.isSystemServerHooksEnabled() ?: true

        override fun probeHooksEnabled(): Boolean =
            HookRuntimePolicy.fromStore(store).probeHooksEnabled

        override fun notificationPermissionGranted(): Boolean = true

        override fun hookPlanDiagnostics(
            packageName: String?,
        ): Coordinator.Host.HookPlanDiagnostics? {
            return hookPlanDiagnosticsCache
        }

        override fun onRecordingStarted(startedAtElapsedMillis: Long) {
            writeStatus("recording")
        }

        override fun onStartUnavailable(rootRequired: Boolean) {
            writeStatus("start_unavailable", mapOf("rootRequired" to rootRequired.toString()))
        }

        override fun onPackagingStarted() {
            writeStatus("packaging")
        }

        override fun onPackageReady(diagnosticPackage: ExportBuilder.DiagnosticPackage) {
            writeIdentityStatus("package_ready", diagnosticPackage)
            stopTargetAfterCapture()
            finishAutomation()
        }

        override fun onPackagingFailed() {
            writeStatus("packaging_failed", mapOf("note" to "see DPIS log / lsposed module log"))
            stopTargetAfterCapture()
            finishAutomation()
        }

        override fun onAutoFinished() {
            writeStatus("auto_finished")
        }

        override fun onDiagnosticCancelled() {
            writeStatus("cancelled")
        }
    }

    private class Admission(
        val request: Coordinator.Request,
        val experimentLabel: String,
        val durationSeconds: Int,
        val perfettoEnabled: Boolean,
    )

    companion object {
        private const val TAG = "DpisDiagnosticAutomation"
        const val ACTION_RUN = "io.github.kwensiu.dpis.action.AUTOMATION_DIAGNOSTIC"
        const val ACTION_STOP = "io.github.kwensiu.dpis.action.AUTOMATION_DIAGNOSTIC_STOP"
        const val EXTRA_TARGET_PACKAGE = "targetPackage"
        const val EXTRA_DURATION_MS = "durationMs"
        const val EXTRA_PERFETTO_ENABLED = "perfettoEnabled"
        const val EXTRA_EXPERIMENT_LABEL = "experimentLabel"
        const val EXTRA_SESSION_ID = "automationSessionId"
        const val EXTRA_TOKEN = "automationToken"
        private const val AUTOMATION_TOKEN = "dpis-debug-automation"
        private const val DEFAULT_TARGET_PACKAGE = "com.tencent.mobileqq"
        private const val DEFAULT_DURATION_MS = 30_000
        private const val MIN_DURATION_SECONDS = 5
        private const val MAX_DURATION_SECONDS = 300
        private const val SCREEN_WAKE_LOCK_GRACE_MS = 60_000L
        private const val STATUS_FILE_NAME = "diagnostic-automation-status.txt"

        private fun sha256Of(file: File): String = runCatching {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("unavailable")
    }
}
