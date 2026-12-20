package io.github.kwensiu.dpis.agent

import android.content.Context
import android.content.pm.PackageManager
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageConfigValue
import io.github.kwensiu.dpis.config.PackageIdentity
import io.github.kwensiu.dpis.config.RuntimePropertyConfigPreferences
import io.github.kwensiu.dpis.diagnostics.DpisAppLogStore
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.viewport.EffectiveModeResolver
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec

internal class AgentService(
    private val storeProvider: () -> DpisConfigStore?,
    private val runtimeStateReader: (PackageIdentity) -> AgentRuntimeState,
    private val diagnosticsReader: (Int) -> AgentDiagnostics,
    private val projectAfterMutation: () -> Unit,
    private val diagnosticSessionOwner: DiagnosticSessionOwner,
    private val installedTargetVersionReader: (PackageIdentity) -> String?,
    private val appVersion: String = BuildConfig.VERSION_NAME,
    private val buildId: String = BuildConfig.DPIS_BUILD_ID,
    private val buildVariant: String = BuildConfig.DPIS_BUILD_VARIANT,
) : Agent {
    private val packageConfigMutationLock = Any()
    private val diagnosticSessionLock = Any()
    private var confirmedDiagnosticExportSessionId: String? = null
    override fun getCapabilities(): AgentCapabilities {
        val store = storeProvider()
        return AgentCapabilities(
            apiVersion = API_VERSION,
            supportedApiVersion = SUPPORTED_API_VERSION,
            apiCompatible = API_VERSION == SUPPORTED_API_VERSION,
            appVersion = appVersion,
            buildId = buildId,
            buildVariant = buildVariant,
            debugOnly = true,
            debugAdapterEnabled = store?.isDebugAgentAdapterEnabled ?: false,
            mcpAdapterEnabled = store?.isMcpAgentAdapterEnabled ?: false,
            operations = AgentOperations.operationList,
            mutations = AgentOperations.mutationKinds,
        )
    }

    override fun readPackageConfig(identity: PackageIdentity): AgentPackageConfig {
        val store = storeFor(identity)
        return packageConfig(store, identity)
    }

    override fun mutatePackageConfig(
        identity: PackageIdentity,
        mutation: DpisConfigMutation,
    ): AgentMutationReceipt {
        val store = storeFor(identity)
        val persisted = synchronized(packageConfigMutationLock) {
            val current = store.readPackageConfig(identity)
            val replacement = replacementFor(identity, current, mutation)
            store.writePackageConfig(identity, replacement)
        }
        if (!persisted) return AgentMutationReceipt(false, "not_requested", null)
        val projectionStatus = try {
            projectAfterMutation()
            "requested"
        } catch (_: RuntimeException) {
            "request_failed"
        }
        return AgentMutationReceipt(
            persisted = true,
            projectionStatus = projectionStatus,
            configuration = packageConfig(store, identity),
        )
    }

    override fun readRuntimeState(identity: PackageIdentity): AgentRuntimeState {
        storeFor(identity)
        return runtimeStateReader(identity)
    }

    override fun readDiagnostics(limit: Int): AgentDiagnostics {
        require(limit in 1..MAX_DIAGNOSTIC_LOG_ENTRIES) { "limit must be in 1..$MAX_DIAGNOSTIC_LOG_ENTRIES" }
        return diagnosticsReader(limit)
    }

    override fun startDiagnostic(
        identity: PackageIdentity,
        durationSeconds: Int,
        confirmRootRestartAndPostCaptureStop: Boolean?,
    ): AgentDiagnosticSessionStatus = synchronized(diagnosticSessionLock) {
        require(identity.userId >= 0) { "invalid_user_id" }
        require(identity.packageName.length <= 255 && PACKAGE_NAME_PATTERN.matches(identity.packageName)) {
            "invalid_package_name"
        }
        require(confirmRootRestartAndPostCaptureStop == true) {
            "root_restart_confirmation_required"
        }
        require(durationSeconds in MIN_DIAGNOSTIC_DURATION_SECONDS..MAX_DIAGNOSTIC_DURATION_SECONDS) {
            "duration_seconds_out_of_range"
        }
        storeFor(identity)
        val versionName = installedTargetVersionReader(identity)
            ?: throw IllegalArgumentException("target_not_installed_for_user")
        require(diagnosticSessionOwner.status().phase !in ACTIVE_DIAGNOSTIC_PHASES) {
            "diagnostic_session_already_active"
        }
        confirmedDiagnosticExportSessionId = null
        diagnosticSessionOwner.start(identity, durationSeconds, versionName)
    }

    override fun diagnosticStatus(): AgentDiagnosticSessionStatus =
        synchronized(diagnosticSessionLock) { diagnosticSessionOwner.status() }

    override fun stopDiagnostic(
        sessionId: String,
        confirmStopActiveDiagnostic: Boolean?,
    ): AgentDiagnosticSessionStatus = synchronized(diagnosticSessionLock) {
        require(confirmStopActiveDiagnostic == true) {
            "diagnostic_stop_confirmation_required"
        }
        require(sessionId.isNotBlank()) { "session_id_required" }
        val current = diagnosticSessionOwner.status()
        require(current.sessionId == sessionId) { "diagnostic_session_id_mismatch" }
        require(current.phase in STOPPABLE_DIAGNOSTIC_PHASES) {
            "diagnostic_session_not_active"
        }
        confirmedDiagnosticExportSessionId = null
        diagnosticSessionOwner.stop(sessionId)
    }

    override fun exportDiagnostic(
        sessionId: String,
        confirmSensitiveExport: Boolean?,
    ): AgentDiagnosticExport = synchronized(diagnosticSessionLock) {
        require(confirmSensitiveExport == true) { "sensitive_export_confirmation_required" }
        val current = diagnosticSessionOwner.status()
        require(current.sessionId == sessionId) { "diagnostic_session_id_mismatch" }
        require(current.phase == "ready" && current.targetStopped) {
            "diagnostic_export_not_ready"
        }
        diagnosticSessionOwner.export(sessionId).also {
            confirmedDiagnosticExportSessionId = sessionId
        }
    }

    override fun openDiagnosticExport(sessionId: String): java.io.File =
        synchronized(diagnosticSessionLock) {
            require(confirmedDiagnosticExportSessionId == sessionId) {
                "sensitive_export_confirmation_required"
            }
            diagnosticSessionOwner.openExportFile(sessionId)
        }


    private fun storeFor(identity: PackageIdentity): DpisConfigStore {
        val store = storeProvider() ?: throw IllegalStateException("config_store_unavailable")
        require(identity.userId == store.packageConfigOwnerUserId()) {
            "identity_owner_mismatch"
        }
        return store
    }

    private fun packageConfig(store: DpisConfigStore, identity: PackageIdentity): AgentPackageConfig {
        val value = store.readPackageConfig(identity)
        val spec = value.viewportTargetSpec()
        val systemHooksEnabled = store.isSystemServerHooksEnabled()
        val fontApplyMode = store.getTargetFontApplyMode(identity.packageName) ?: value.fontApplyMode()
        return AgentPackageConfig(
            identity = identity,
            stored = AgentStoredPackageConfig(
                viewportType = value.viewportTargetType(),
                viewportWidthDp = spec.absoluteWidthDp().takeIf { spec.isAbsoluteDp() },
                viewportScaleMilliPercent = spec.scaleMilliPercent().takeIf { spec.isRelativeScale() },
                viewportApplyMode = value.viewportApplyMode(),
                fontScalePercent = value.fontScalePercent(),
                fontApplyMode = fontApplyMode,
                typefaceId = value.typefaceId(),
                fontHookDomainsRaw = value.fontHookDomainsRaw(),
                dpisEnabled = value.dpisEnabled(),
                wechatDpi = value.wechatDpi(),
            ),
            effective = AgentEffectivePackageConfig(
                systemHooksEnabled = systemHooksEnabled,
                viewportMode = EffectiveModeResolver.resolveViewportMode(
                    value.viewportApplyMode(),
                    systemHooksEnabled,
                ),
                fontMode = EffectiveModeResolver.resolveFontMode(
                    fontApplyMode,
                    systemHooksEnabled,
                ),
            ),
        )
    }

    private fun replacementFor(
        identity: PackageIdentity,
        current: PackageConfigValue,
        mutation: DpisConfigMutation,
    ): PackageConfigValue = when (mutation) {
        is DpisConfigMutation.SetViewport -> {
            val spec = when (mutation.targetType) {
                AgentViewportTargetType.OFF -> ViewportTargetSpec.off()
                AgentViewportTargetType.ABSOLUTE_DP ->
                    ViewportTargetSpec.absoluteDp(requireNotNull(mutation.widthDp))
                AgentViewportTargetType.RELATIVE_SCALE ->
                    ViewportTargetSpec.relativeScale(requireNotNull(mutation.scaleMilliPercent))
            }
            PackageConfigValue(
                spec,
                spec.type(),
                mutation.applyMode.wireValue,
                current.fontScalePercent(),
                current.fontApplyMode(),
                current.typefaceId(),
                current.fontHookDomainsRaw(),
                current.dpisEnabled(),
                current.wechatDpi(),
            )
        }
        is DpisConfigMutation.SetFont -> PackageConfigValue(
            current.viewportTargetSpec(),
            current.viewportTargetType(),
            current.viewportApplyMode(),
            mutation.scalePercent,
            mutation.applyMode.wireValue,
            current.typefaceId(),
            current.fontHookDomainsRaw(),
            current.dpisEnabled(),
            current.wechatDpi(),
        )
        is DpisConfigMutation.SetTypeface -> PackageConfigValue(
            current.viewportTargetSpec(),
            current.viewportTargetType(),
            current.viewportApplyMode(),
            current.fontScalePercent(),
            current.fontApplyMode(),
            mutation.typefaceId,
            current.fontHookDomainsRaw(),
            current.dpisEnabled(),
            current.wechatDpi(),
        )
        is DpisConfigMutation.SetDpisEnabled -> PackageConfigValue(
            current.viewportTargetSpec(),
            current.viewportTargetType(),
            current.viewportApplyMode(),
            current.fontScalePercent(),
            current.fontApplyMode(),
            current.typefaceId(),
            current.fontHookDomainsRaw(),
            if (mutation.enabled) null else false,
            current.wechatDpi(),
        )
        is DpisConfigMutation.SetWechatDpi -> {
            require(WechatDpiConfig.appliesTo(identity.packageName)) { "wechat_dpi_not_supported_for_package" }
            if (mutation.dpi != null) {
                require(WechatDpiConfig.normalize(mutation.dpi) != null) { "invalid_wechat_dpi" }
            }
            PackageConfigValue(
                current.viewportTargetSpec(),
                current.viewportTargetType(),
                current.viewportApplyMode(),
                current.fontScalePercent(),
                current.fontApplyMode(),
                current.typefaceId(),
                current.fontHookDomainsRaw(),
                current.dpisEnabled(),
                mutation.dpi,
            )
        }
    }

    companion object {
        const val MAX_DIAGNOSTIC_LOG_ENTRIES = 100
        const val MIN_DIAGNOSTIC_DURATION_SECONDS = 5
        const val MAX_DIAGNOSTIC_DURATION_SECONDS = 300
        private const val API_VERSION = 2
        private const val SUPPORTED_API_VERSION = 2
        private val ACTIVE_DIAGNOSTIC_PHASES = setOf("preparing", "capturing", "packaging")
        private val STOPPABLE_DIAGNOSTIC_PHASES = setOf("preparing", "capturing")
    }
}

private val PACKAGE_NAME_PATTERN = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")

internal fun createAndroidAgent(context: Context): Agent {
    val storeProvider = { DpisApplication.getActiveHookConfigStore(context) }
    return AgentService(
        storeProvider = storeProvider,
        runtimeStateReader = { identity -> readRuntimeState(identity) },
        diagnosticsReader = { limit -> readDiagnostics(context, limit) },
        projectAfterMutation = RuntimeConfigDelivery::publishLocalSnapshotAfterSave,
        diagnosticSessionOwner = AndroidDiagnosticSessionOwner(context, storeProvider),
        installedTargetVersionReader = { identity ->
            try {
                context.packageManager.getPackageInfo(identity.packageName, 0).versionName ?: "unknown"
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        },
    )
}

private fun readRuntimeState(identity: PackageIdentity): AgentRuntimeState {
    val values = RuntimePropertyConfigPreferences(
        identity.packageName,
        userId = identity.userId,
    ).all
    val packageName = identity.packageName
    return AgentRuntimeState(
        identity = identity,
        projected = AgentProjectedPackageConfig(
            viewportType = values["viewport.$packageName.target_type"] as? String,
            viewportWidthDp = values["viewport.$packageName.width_dp"] as? Int,
            viewportScaleMilliPercent = values["viewport.$packageName.scale_milli_percent"] as? Int,
            viewportApplyMode = values["viewport.$packageName.mode"] as? String,
            fontScalePercent = values["font.$packageName.scale_percent"] as? Int,
            fontApplyMode = values["font.$packageName.mode"] as? String,
            typefaceId = values["font.$packageName.typeface_id"] as? String,
        ),
        diagnosticCaptureAdvertised = RuntimeTransport.isCaptureAdvertised(),
        diagnosticCaptureDiscovery = RuntimeTransport.activeSessionDiscoveryDetail(),
    )
}

private fun readDiagnostics(context: Context, limit: Int): AgentDiagnostics = AgentDiagnostics(
    captureAdvertised = RuntimeTransport.isCaptureAdvertised(),
    captureDiscovery = RuntimeTransport.activeSessionDiscoveryDetail(),
    recentLogs = DpisAppLogStore(context)
        .readRecentEntries(limit)
        .orEmpty()
        .filterNotNull()
        .map { entry ->
            AgentDiagnosticLogEntry(
                timestampMillis = entry.timestampMillis,
                timestamp = entry.timestamp,
                level = entry.level,
                source = entry.source,
                process = entry.process,
                packageName = entry.modulePackage,
                tag = entry.tag,
                message = entry.message.take(MAX_DIAGNOSTIC_MESSAGE_CHARS),
            )
        },
)

private const val MAX_DIAGNOSTIC_MESSAGE_CHARS = 2_048
