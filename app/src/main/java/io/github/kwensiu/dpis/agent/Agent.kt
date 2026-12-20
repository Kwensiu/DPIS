package io.github.kwensiu.dpis.agent

import io.github.kwensiu.dpis.config.PackageIdentity
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import java.io.File

object AgentOperations {
    const val GET_CAPABILITIES = "get_capabilities"
    const val READ_PACKAGE_CONFIG = "read_package_config"
    const val MUTATE_PACKAGE_CONFIG = "mutate_package_config"
    const val READ_RUNTIME_STATE = "read_runtime_state"
    const val READ_DIAGNOSTICS = "read_diagnostics"
    const val START_DIAGNOSTIC = "start_diagnostic"
    const val DIAGNOSTIC_STATUS = "diagnostic_status"
    const val STOP_DIAGNOSTIC = "stop_diagnostic"
    const val EXPORT_DIAGNOSTIC = "export_diagnostic"
    const val READ_DIAGNOSTIC_EXPORT = "read_diagnostic_export"

    val operationList = listOf(
        GET_CAPABILITIES,
        READ_PACKAGE_CONFIG,
        MUTATE_PACKAGE_CONFIG,
        READ_RUNTIME_STATE,
        READ_DIAGNOSTICS,
        START_DIAGNOSTIC,
        DIAGNOSTIC_STATUS,
        STOP_DIAGNOSTIC,
        EXPORT_DIAGNOSTIC,
    )
    val allowedMethods = operationList.toSet() + READ_DIAGNOSTIC_EXPORT

    val debugLabGatedMethods = setOf(
        MUTATE_PACKAGE_CONFIG,
        START_DIAGNOSTIC,
        STOP_DIAGNOSTIC,
        EXPORT_DIAGNOSTIC,
        READ_DIAGNOSTIC_EXPORT,
    )

    val mutationKinds = listOf(
        "viewport",
        "font",
        "typeface",
        "dpis_enabled",
        "wechat_dpi",
    )
}

enum class AgentViewportTargetType(val wireValue: String) {
    OFF("off"),
    ABSOLUTE_DP("absolute_dp"),
    RELATIVE_SCALE("relative_scale"),
}

enum class AgentViewportApplyMode(val wireValue: String) {
    OFF("off"),
    AUTO("auto"),
    SYSTEM("system"),
    COMPAT("compat"),
}

enum class AgentFontApplyMode(val wireValue: String) {
    OFF("off"),
    SYSTEM_EMULATION("system_emulation"),
    FIELD_REWRITE("field_rewrite"),
}

sealed interface DpisConfigMutation {
    data class SetViewport(
        val targetType: AgentViewportTargetType,
        val widthDp: Int?,
        val scaleMilliPercent: Int?,
        val applyMode: AgentViewportApplyMode,
    ) : DpisConfigMutation {
        init {
            when (targetType) {
                AgentViewportTargetType.OFF -> require(widthDp == null && scaleMilliPercent == null)
                AgentViewportTargetType.ABSOLUTE_DP ->
                    require(widthDp != null && widthDp > 0 && scaleMilliPercent == null)
                AgentViewportTargetType.RELATIVE_SCALE ->
                    require(
                        widthDp == null && scaleMilliPercent != null &&
                            scaleMilliPercent in ViewportTargetSpec.MIN_SCALE_MILLI_PERCENT..
                            ViewportTargetSpec.MAX_SCALE_MILLI_PERCENT,
                    )
            }
        }
    }

    data class SetFont(
        val scalePercent: Int?,
        val applyMode: AgentFontApplyMode,
    ) : DpisConfigMutation {
        init {
            require(scalePercent == null || scalePercent in 50..300)
            require(applyMode != AgentFontApplyMode.OFF || scalePercent == null) {
                "off_font_mode_requires_null_scale"
            }
            require(applyMode != AgentFontApplyMode.SYSTEM_EMULATION || scalePercent != null) {
                "system_emulation_requires_scale"
            }
        }
    }

    data class SetTypeface(val typefaceId: String?) : DpisConfigMutation {
        init {
            require(typefaceId == null || typefaceId.isNotBlank())
        }
    }

    data class SetDpisEnabled(val enabled: Boolean) : DpisConfigMutation

    data class SetWechatDpi(val dpi: Int?) : DpisConfigMutation
}

data class AgentCapabilities(
    val apiVersion: Int,
    val supportedApiVersion: Int,
    val apiCompatible: Boolean,
    val appVersion: String,
    val buildId: String,
    val buildVariant: String,
    val debugOnly: Boolean,
    val debugAdapterEnabled: Boolean,
    val mcpAdapterEnabled: Boolean,
    val operations: List<String>,
    val mutations: List<String>,
)

data class AgentStoredPackageConfig(
    val viewportType: String,
    val viewportWidthDp: Int?,
    val viewportScaleMilliPercent: Int?,
    val viewportApplyMode: String,
    val fontScalePercent: Int?,
    val fontApplyMode: String,
    val typefaceId: String?,
    val fontHookDomainsRaw: String?,
    val dpisEnabled: Boolean?,
    val wechatDpi: Int?,
)

data class AgentEffectivePackageConfig(
    val systemHooksEnabled: Boolean,
    val viewportMode: String,
    val fontMode: String,
)

data class AgentPackageConfig(
    val identity: PackageIdentity,
    val stored: AgentStoredPackageConfig,
    val effective: AgentEffectivePackageConfig,
)

data class AgentMutationReceipt(
    val persisted: Boolean,
    val projectionStatus: String,
    val configuration: AgentPackageConfig?,
)

data class AgentProjectedPackageConfig(
    val viewportType: String?,
    val viewportWidthDp: Int?,
    val viewportScaleMilliPercent: Int?,
    val viewportApplyMode: String?,
    val fontScalePercent: Int?,
    val fontApplyMode: String?,
    val typefaceId: String?,
)

data class AgentRuntimeState(
    val identity: PackageIdentity,
    val projected: AgentProjectedPackageConfig,
    val diagnosticCaptureAdvertised: Boolean,
    val diagnosticCaptureDiscovery: String,
)

data class AgentDiagnosticLogEntry(
    val timestampMillis: Long,
    val timestamp: String,
    val level: String,
    val source: String,
    val process: String,
    val packageName: String,
    val tag: String,
    val message: String,
)

data class AgentDiagnostics(
    val captureAdvertised: Boolean,
    val captureDiscovery: String,
    val recentLogs: List<AgentDiagnosticLogEntry>,
)

data class AgentDiagnosticSessionStatus(
    val sessionId: String?,
    val phase: String,
    val targetIdentity: PackageIdentity?,
    val durationSeconds: Int?,
    val targetRestartRequested: Boolean,
    val targetRestarted: Boolean,
    val targetStopAfterCapture: Boolean,
    val targetStopped: Boolean,
)

data class AgentDiagnosticExport(
    val sessionId: String,
    val contentSizeBytes: Long,
    val sha256: String,
)

interface DiagnosticSessionOwner {
    fun start(
        identity: PackageIdentity,
        durationSeconds: Int,
        versionName: String,
    ): AgentDiagnosticSessionStatus

    fun status(): AgentDiagnosticSessionStatus
    fun stop(sessionId: String): AgentDiagnosticSessionStatus
    fun export(sessionId: String): AgentDiagnosticExport
    fun openExportFile(sessionId: String): File
}

interface Agent {
    fun getCapabilities(): AgentCapabilities
    fun readPackageConfig(identity: PackageIdentity): AgentPackageConfig
    fun mutatePackageConfig(identity: PackageIdentity, mutation: DpisConfigMutation): AgentMutationReceipt
    fun readRuntimeState(identity: PackageIdentity): AgentRuntimeState
    fun readDiagnostics(limit: Int): AgentDiagnostics
    fun startDiagnostic(
        identity: PackageIdentity,
        durationSeconds: Int,
        confirmRootRestartAndPostCaptureStop: Boolean?,
    ): AgentDiagnosticSessionStatus
    fun diagnosticStatus(): AgentDiagnosticSessionStatus
    fun stopDiagnostic(sessionId: String, confirmStopActiveDiagnostic: Boolean?): AgentDiagnosticSessionStatus
    fun exportDiagnostic(sessionId: String, confirmSensitiveExport: Boolean?): AgentDiagnosticExport
    fun openDiagnosticExport(sessionId: String): File
}
