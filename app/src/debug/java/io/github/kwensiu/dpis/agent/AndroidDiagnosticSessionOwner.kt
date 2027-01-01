package io.github.kwensiu.dpis.agent

import android.content.Context
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.applist.InstalledAppCatalogPolicy
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageIdentity
import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.diagnostics.DiagnosticAutomationSessionRegistry
import io.github.kwensiu.dpis.diagnostics.DiagnosticHookPlanResolver
import io.github.kwensiu.dpis.diagnostics.ExportBuilder
import io.github.kwensiu.dpis.diagnostics.Session
import io.github.kwensiu.dpis.root.RootAppProcessLauncher
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.diagnostics.device.TargetAppLauncher
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import java.io.File
import java.security.MessageDigest
import java.util.UUID

internal class AndroidDiagnosticSessionOwner(
    context: Context,
    private val storeProvider: () -> DpisConfigStore?,
) : DiagnosticSessionOwner {
    private val appContext = context.applicationContext
    private val session = Session(appContext)
    private val targetLauncher = TargetAppLauncher(appContext)
    private val processLauncher = RootAppProcessLauncher(appContext)
    private val stateLock = Any()
    private var configStore: DpisConfigStore? = null
    private var hookPlanDiagnostics: Coordinator.Host.HookPlanDiagnostics? = null
    private var exportConfirmedSessionId: String? = null
    private var status = AgentDiagnosticSessionStatus(
        sessionId = null,
        phase = "idle",
        targetIdentity = null,
        durationSeconds = null,
        targetRestartRequested = false,
        targetRestarted = false,
        targetStopAfterCapture = false,
        targetStopped = false,
    )

    private val host = object : Session.Host {
        override fun restartTargetAppForDiagnostic(packageName: String): Boolean {
            val current = synchronized(stateLock) { status }
            if (current.targetIdentity?.packageName != packageName) return false
            val restarted = targetLauncher.restartForDiagnostic(packageName)
            synchronized(stateLock) {
                if (status.sessionId == current.sessionId) {
                    status = status.copy(targetRestarted = restarted)
                }
            }
            return restarted
        }

        override fun launchTargetAppForDiagnostic(packageName: String): Boolean {
            val current = synchronized(stateLock) { status }
            if (current.targetIdentity?.packageName != packageName) return false
            return targetLauncher.launchForDiagnostic(packageName)
        }

        override fun systemHooksEnabled(): Boolean =
            configStore?.isSystemServerHooksEnabled() ?: true

        override fun probeHooksEnabled(): Boolean = HookRuntimePolicy.fromStore(configStore).probeHooksEnabled

        override fun notificationPermissionGranted(): Boolean = true

        override fun hookPlanDiagnostics(packageName: String?): Coordinator.Host.HookPlanDiagnostics? =
            hookPlanDiagnostics

        override fun onRecordingStarted(startedAtElapsedMillis: Long) {
            updatePhase("capturing")
        }

        override fun onStartUnavailable(rootRequired: Boolean) {
            updatePhase("failed")
            clearRegistrySession()
        }

        override fun onPackagingStarted() {
            updatePhase("packaging")
            stopTargetAfterCapture()
        }

        override fun onPackageReady(diagnosticPackage: ExportBuilder.DiagnosticPackage) {
            stopTargetAfterCapture()
            updatePhase("ready")
            clearRegistrySession()
        }

        override fun onPackagingFailed() {
            stopTargetAfterCapture()
            updatePhase("failed")
            clearRegistrySession()
        }

        override fun onDiagnosticCancelled() {
            stopTargetAfterCapture()
            updatePhase("cancelled")
            clearRegistrySession()
        }

        override fun onAutoFinished() {
            stopTargetAfterCapture()
        }
    }

    override fun start(
        identity: PackageIdentity,
        durationSeconds: Int,
        versionName: String,
    ): AgentDiagnosticSessionStatus = synchronized(stateLock) {
        require(status.phase !in ACTIVE_PHASES) { "diagnostic_session_already_active" }
        require(!RuntimeTransport.isCaptureActive) { "diagnostic_session_already_active" }
        val store = storeProvider() ?: throw IllegalStateException("config_store_unavailable")
        val request = buildRequest(store, identity, versionName)
        require(request.packageName == identity.packageName) { "diagnostic_package_mismatch" }
        require(request.targetUserId == identity.userId) { "diagnostic_user_mismatch" }
        val sessionId = UUID.randomUUID().toString()
        check(DiagnosticAutomationSessionRegistry.install(session, sessionId, AGENT_SESSION_LABEL)) {
            "diagnostic_session_already_active"
        }
        configStore = store
        hookPlanDiagnostics = resolveHookPlanDiagnostics(store, identity.packageName)
        exportConfirmedSessionId = null
        status = AgentDiagnosticSessionStatus(
            sessionId = sessionId,
            phase = "preparing",
            targetIdentity = identity,
            durationSeconds = durationSeconds,
            targetRestartRequested = true,
            targetRestarted = false,
            targetStopAfterCapture = true,
            targetStopped = false,
        )
        session.attachHost(host)
        if (!session.start(
                request = request,
                durationEnabled = true,
                durationSeconds = durationSeconds,
                perfettoEnabled = true,
            )
        ) {
            DiagnosticAutomationSessionRegistry.clear(session)
            status = status.copy(phase = "failed")
            throw IllegalStateException("diagnostic_start_unavailable")
        }
        status
    }

    override fun status(): AgentDiagnosticSessionStatus = synchronized(stateLock) { status }

    override fun stop(sessionId: String): AgentDiagnosticSessionStatus = synchronized(stateLock) {
        require(status.sessionId == sessionId) { "diagnostic_session_id_mismatch" }
        require(status.phase in STOPPABLE_PHASES) { "diagnostic_session_not_active" }
        check(DiagnosticAutomationSessionRegistry.finish(sessionId)) {
            "diagnostic_session_not_active"
        }
        status
    }

    override fun export(sessionId: String): AgentDiagnosticExport = synchronized(stateLock) {
        require(status.sessionId == sessionId) { "diagnostic_session_id_mismatch" }
        require(status.phase == "ready" && status.targetStopped) { "diagnostic_export_not_ready" }
        val file = completedPackageFile()
        exportConfirmedSessionId = sessionId
        AgentDiagnosticExport(
            sessionId = sessionId,
            contentSizeBytes = file.length(),
            sha256 = sha256(file),
        )
    }

    override fun openExportFile(sessionId: String): File = synchronized(stateLock) {
        require(exportConfirmedSessionId == sessionId) { "sensitive_export_confirmation_required" }
        require(status.sessionId == sessionId && status.phase == "ready" && status.targetStopped) {
            "diagnostic_export_not_ready"
        }
        completedPackageFile()
    }

    private fun buildRequest(
        store: DpisConfigStore,
        identity: PackageIdentity,
        versionName: String,
    ): Coordinator.Request {
        val scopePackages = runCatching {
            DpisApplication.xposedService?.scope?.let(::HashSet)
        }.getOrNull().orEmpty()
        val label = runCatching {
            val appInfo = appContext.packageManager.getApplicationInfo(identity.packageName, 0)
            appContext.packageManager.getApplicationLabel(appInfo).toString()
        }.getOrDefault(identity.packageName)
        val item: AppListItem = InstalledAppCatalogPolicy.createAppListItem(
            store,
            scopePackages,
            DpisApplication.xposedService != null,
            label,
            identity.packageName,
            false,
            false,
            true,
            null,
        )
        return Coordinator.Request.fromPersisted(item, null, versionName, store).also {
            require(it.isValid()) { "diagnostic_request_invalid" }
        }
    }

    private fun resolveHookPlanDiagnostics(
        store: DpisConfigStore,
        packageName: String,
    ): Coordinator.Host.HookPlanDiagnostics? {
        val plan = DiagnosticHookPlanResolver.resolve(store, packageName) ?: return null
        return Coordinator.Host.HookPlanDiagnostics(
            viewportHandlingEnabled = plan.viewportEnabled,
            fontHandlingEnabled = plan.fontMode != io.github.kwensiu.dpis.hooks.FontMode.OFF,
            resourcesImplRouteEnabled = plan.resourcesImplHookEnabled,
            resourcesReadRouteEnabled = plan.resourcesReadHooksEnabled,
            resolvedViewportMode = plan.resolvedViewportMode,
        )
    }

    private fun completedPackageFile(): File {
        val file = session.diagnosticPackage()?.zipFile
            ?: throw IllegalStateException("diagnostic_export_not_ready")
        require(file.isFile) { "diagnostic_export_not_ready" }
        return file
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun stopTargetAfterCapture() {
        val current = synchronized(stateLock) { status }
        val packageName = current.targetIdentity?.packageName ?: return
        if (current.targetStopped) return
        val stopped = runCatching { processLauncher.forceStop(packageName).code() == 0 }
            .getOrDefault(false)
        synchronized(stateLock) {
            if (status.sessionId == current.sessionId) {
                status = status.copy(targetStopped = stopped)
            }
        }
    }

    private fun updatePhase(phase: String) {
        synchronized(stateLock) {
            status = status.copy(phase = phase)
        }
    }

    private fun clearRegistrySession() {
        synchronized(stateLock) {
            if (status.sessionId != null) {
                DiagnosticAutomationSessionRegistry.clear(session)
            }
        }
    }

    private companion object {
        const val AGENT_SESSION_LABEL = "agent_mcp"
        val ACTIVE_PHASES = setOf("preparing", "capturing", "packaging")
        val STOPPABLE_PHASES = setOf("preparing", "capturing")
    }
}
