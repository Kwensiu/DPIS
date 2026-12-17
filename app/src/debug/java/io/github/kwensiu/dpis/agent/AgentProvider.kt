package io.github.kwensiu.dpis.agent

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Base64
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.config.PackageIdentity
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets

internal object AgentAccessPolicy {
    fun isAuthorized(debugBuild: Boolean, callingUid: Int, appUid: Int, method: String): Boolean =
        debugBuild && callingUid == appUid && method in AgentOperations.allowedMethods

    fun isLabOperationEnabled(
        method: String,
        mcpAdapter: Boolean,
        debugAdapterEnabled: Boolean,
        mcpAdapterEnabled: Boolean,
    ): Boolean = method !in AgentOperations.debugLabGatedMethods ||
        if (mcpAdapter) mcpAdapterEnabled else debugAdapterEnabled

    fun isMcpAdapter(adapter: String?): Boolean = when (adapter) {
        null -> false
        "mcp" -> true
        else -> throw IllegalArgumentException("invalid_adapter")
    }
}

class AgentProvider : ContentProvider() {
    private var agent: Agent? = null

    override fun onCreate(): Boolean {
        val appContext = context?.applicationContext ?: return false
        agent = createAndroidAgent(appContext)
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!AgentAccessPolicy.isAuthorized(
                BuildConfig.DEBUG,
                Binder.getCallingUid(),
                Process.myUid(),
                method,
            )
        ) {
            throw SecurityException("agent_operation_denied")
        }
        val service = agent ?: throw IllegalStateException("agent_unavailable")
        val request = try {
            decodeRequest(arg)
        } catch (_: JSONException) {
            return response(error("invalid_request"))
        } catch (_: IllegalArgumentException) {
            return response(error("invalid_request"))
        }
        val mcpAdapter = try {
            request.mcpAdapter()
        } catch (_: JSONException) {
            return response(error("invalid_request"))
        } catch (_: IllegalArgumentException) {
            return response(error("invalid_request"))
        }
        request.remove(ADAPTER_KEY)
        val capabilities = service.getCapabilities()
        if (!AgentAccessPolicy.isLabOperationEnabled(
                method,
                mcpAdapter,
                capabilities.debugAdapterEnabled,
                capabilities.mcpAdapterEnabled,
            )
        ) {
            throw SecurityException("agent_lab_gate_closed")
        }
        return try {
            response(dispatch(service, method, request))
        } catch (exception: IllegalArgumentException) {
            response(error(exception.message ?: "invalid_request"))
        } catch (exception: IllegalStateException) {
            response(error(exception.message ?: "agent_unavailable"))
        } catch (_: JSONException) {
            response(error("invalid_request"))
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (!AgentAccessPolicy.isAuthorized(
                BuildConfig.DEBUG,
                Binder.getCallingUid(),
                Process.myUid(),
                AgentOperations.READ_DIAGNOSTIC_EXPORT,
            )
        ) {
            throw SecurityException("agent_operation_denied")
        }
        if (mode != "r" || uri.scheme != "content" || uri.authority != "${context?.packageName}.agent") {
            throw FileNotFoundException("diagnostic_export_uri_not_allowed")
        }
        val path = uri.pathSegments
        if (path.size != 2 || path[0] !in setOf("exports", "mcp-exports")) {
            throw FileNotFoundException("diagnostic_export_uri_not_allowed")
        }
        val mcpAdapter = path[0] == "mcp-exports"
        val service = agent ?: throw IllegalStateException("agent_unavailable")
        val capabilities = service.getCapabilities()
        if (!AgentAccessPolicy.isLabOperationEnabled(
                AgentOperations.READ_DIAGNOSTIC_EXPORT,
                mcpAdapter,
                capabilities.debugAdapterEnabled,
                capabilities.mcpAdapterEnabled,
            )
        ) {
            throw SecurityException("agent_lab_gate_closed")
        }
        val exportFile = try {
            service.openDiagnosticExport(path[1])
        } catch (exception: IllegalArgumentException) {
            throw FileNotFoundException(exception.message ?: "diagnostic_export_not_ready")
        } catch (exception: IllegalStateException) {
            throw FileNotFoundException(exception.message ?: "diagnostic_export_not_ready")
        }
        return ParcelFileDescriptor.open(exportFile, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun dispatch(agent: Agent, method: String, request: JSONObject): JSONObject = when (method) {
        AgentOperations.GET_CAPABILITIES -> {
            request.requireOnlyKeys()
            agent.getCapabilities().toJson()
        }
        AgentOperations.READ_PACKAGE_CONFIG -> {
            request.requireOnlyKeys("identity")
            agent.readPackageConfig(request.identity()).toJson()
        }
        AgentOperations.MUTATE_PACKAGE_CONFIG -> {
            request.requireOnlyKeys("identity", "mutation")
            agent.mutatePackageConfig(
                request.identity(),
                request.getJSONObject("mutation").mutation(),
            ).toJson()
        }
        AgentOperations.READ_RUNTIME_STATE -> {
            request.requireOnlyKeys("identity")
            agent.readRuntimeState(request.identity()).toJson()
        }
        AgentOperations.READ_DIAGNOSTICS -> {
            request.requireOnlyKeys("limit")
            agent.readDiagnostics(request.getInt("limit")).toJson()
        }
        AgentOperations.START_DIAGNOSTIC -> {
            request.requireOnlyKeys("identity", "duration_seconds", "confirm_root_restart_and_post_capture_stop")
            agent.startDiagnostic(
                request.identity(),
                request.getInt("duration_seconds"),
                request.optionalBoolean("confirm_root_restart_and_post_capture_stop"),
            ).toJson()
        }
        AgentOperations.DIAGNOSTIC_STATUS -> {
            request.requireOnlyKeys()
            agent.diagnosticStatus().toJson()
        }
        AgentOperations.STOP_DIAGNOSTIC -> {
            request.requireOnlyKeys("session_id", "confirm_stop_active_diagnostic")
            agent.stopDiagnostic(
                request.getString("session_id"),
                request.optionalBoolean("confirm_stop_active_diagnostic"),
            ).toJson()
        }
        AgentOperations.EXPORT_DIAGNOSTIC -> {
            request.requireOnlyKeys("session_id", "confirm_sensitive_export")
            agent.exportDiagnostic(
                request.getString("session_id"),
                request.optionalBoolean("confirm_sensitive_export"),
            ).toJson()
        }
        else -> throw SecurityException("agent_operation_denied")
    }

    private fun decodeRequest(arg: String?): JSONObject {
        require(!arg.isNullOrBlank()) { "request_missing" }
        val bytes = Base64.decode(arg, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        return JSONObject(String(bytes, StandardCharsets.UTF_8))
    }

    private fun response(result: JSONObject): Bundle = Bundle().apply {
        putString(RESULT_KEY, Base64.encodeToString(
            result.toString().toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        ))
    }

    private fun error(message: String): JSONObject = JSONObject().put("error", message)

    private fun JSONObject.identity(): PackageIdentity {
        val value = getJSONObject("identity")
        value.requireOnlyKeys("package_name", "user_id")
        return PackageIdentity(value.getString("package_name"), value.getInt("user_id"))
    }

    private fun JSONObject.mutation(): DpisConfigMutation {
        val kind = getString("kind")
        return when (kind) {
            "viewport" -> {
                requireOnlyKeys("kind", "target_type", "width_dp", "scale_milli_percent", "apply_mode")
                DpisConfigMutation.SetViewport(
                    targetType = enumValue<AgentViewportTargetType>(getString("target_type")) { it.wireValue },
                    widthDp = optionalInt("width_dp"),
                    scaleMilliPercent = optionalInt("scale_milli_percent"),
                    applyMode = enumValue<AgentViewportApplyMode>(getString("apply_mode")) { it.wireValue },
                )
            }
            "font" -> {
                requireOnlyKeys("kind", "scale_percent", "apply_mode")
                DpisConfigMutation.SetFont(
                    scalePercent = optionalInt("scale_percent"),
                    applyMode = enumValue<AgentFontApplyMode>(getString("apply_mode")) { it.wireValue },
                )
            }
            "typeface" -> {
                requireOnlyKeys("kind", "typeface_id")
                DpisConfigMutation.SetTypeface(optionalString("typeface_id"))
            }
            "dpis_enabled" -> {
                requireOnlyKeys("kind", "enabled")
                DpisConfigMutation.SetDpisEnabled(getBoolean("enabled"))
            }
            "wechat_dpi" -> {
                requireOnlyKeys("kind", "dpi")
                DpisConfigMutation.SetWechatDpi(optionalInt("dpi"))
            }
            else -> throw IllegalArgumentException("mutation_not_allowed")
        }
    }

    private fun JSONObject.mcpAdapter(): Boolean =
        AgentAccessPolicy.isMcpAdapter(if (has(ADAPTER_KEY)) getString(ADAPTER_KEY) else null)

    private fun JSONObject.optionalInt(key: String): Int? =
        if (!has(key) || isNull(key)) null else getInt(key)

    private fun JSONObject.optionalString(key: String): String? =
        if (!has(key) || isNull(key)) null else getString(key)
    private fun JSONObject.optionalBoolean(key: String): Boolean? =
        when (val value = opt(key)) {
            null -> null
            JSONObject.NULL -> null
            is Boolean -> value
            else -> throw IllegalArgumentException("invalid_boolean")
        }

    private fun JSONObject.requireOnlyKeys(vararg allowed: String) {
        val allowedKeys = allowed.toSet()
        val requestKeys = keys()
        while (requestKeys.hasNext()) {
            require(requestKeys.next() in allowedKeys) { "request_field_not_allowed" }
        }
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String, wireValue: (T) -> String): T =
        enumValues<T>().firstOrNull { wireValue(it) == value }
            ?: throw IllegalArgumentException("invalid_enum_value")

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri =
        throw UnsupportedOperationException("agent_provider_call_only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("agent_provider_call_only")
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("agent_provider_call_only")

    private fun AgentCapabilities.toJson(): JSONObject = JSONObject()
        .put("api_version", apiVersion)
        .put("supported_api_version", supportedApiVersion)
        .put("api_compatible", apiCompatible)
        .put("app_version", appVersion)
        .put("build_id", buildId)
        .put("build_variant", buildVariant)
        .put("debug_only", debugOnly)
        .put("debug_adapter_enabled", debugAdapterEnabled)
        .put("mcp_adapter_enabled", mcpAdapterEnabled)
        .put("operations", JSONArray(operations))
        .put("mutations", JSONArray(mutations))
    private fun AgentPackageConfig.toJson(): JSONObject = JSONObject()
        .put("identity", identity.toJson())
        .put("stored", JSONObject()
            .put("viewport_type", stored.viewportType)
            .putNullable("viewport_width_dp", stored.viewportWidthDp)
            .putNullable("viewport_scale_milli_percent", stored.viewportScaleMilliPercent)
            .put("viewport_apply_mode", stored.viewportApplyMode)
            .putNullable("font_scale_percent", stored.fontScalePercent)
            .put("font_apply_mode", stored.fontApplyMode)
            .putNullable("typeface_id", stored.typefaceId)
            .putNullable("font_hook_domains_raw", stored.fontHookDomainsRaw)
            .putNullable("dpis_enabled", stored.dpisEnabled)
            .putNullable("wechat_dpi", stored.wechatDpi))
        .put("effective", JSONObject()
            .put("system_hooks_enabled", effective.systemHooksEnabled)
            .put("viewport_mode", effective.viewportMode)
            .put("font_mode", effective.fontMode))

    private fun AgentMutationReceipt.toJson(): JSONObject = JSONObject()
        .put("persisted", persisted)
        .put("projection_status", projectionStatus)
        .putNullable("configuration", configuration?.toJson())

    private fun AgentRuntimeState.toJson(): JSONObject = JSONObject()
        .put("identity", identity.toJson())
        .put("projected", JSONObject()
            .putNullable("viewport_type", projected.viewportType)
            .putNullable("viewport_width_dp", projected.viewportWidthDp)
            .putNullable("viewport_scale_milli_percent", projected.viewportScaleMilliPercent)
            .putNullable("viewport_apply_mode", projected.viewportApplyMode)
            .putNullable("font_scale_percent", projected.fontScalePercent)
            .putNullable("font_apply_mode", projected.fontApplyMode)
            .putNullable("typeface_id", projected.typefaceId))
        .put("diagnostic_capture_advertised", diagnosticCaptureAdvertised)
        .put("diagnostic_capture_discovery", diagnosticCaptureDiscovery)

    private fun AgentDiagnosticSessionStatus.toJson(): JSONObject = JSONObject()
        .putNullable("session_id", sessionId)
        .put("phase", phase)
        .putNullable("target_identity", targetIdentity?.toJson())
        .putNullable("duration_seconds", durationSeconds)
        .put("target_restart_requested", targetRestartRequested)
        .put("target_restarted", targetRestarted)
        .put("target_stop_after_capture", targetStopAfterCapture)
        .put("target_stopped", targetStopped)

    private fun AgentDiagnosticExport.toJson(): JSONObject = JSONObject()
        .put("session_id", sessionId)
        .put("content_size_bytes", contentSizeBytes)
        .put("sha256", sha256)

    private fun AgentDiagnostics.toJson(): JSONObject {
        val logArray = JSONArray()
        recentLogs.forEach { entry ->
            logArray.put(JSONObject()
                .put("timestamp_millis", entry.timestampMillis)
                .put("timestamp", entry.timestamp)
                .put("level", entry.level)
                .put("source", entry.source)
                .put("process", entry.process)
                .put("package_name", entry.packageName)
                .put("tag", entry.tag)
                .put("message", entry.message))
        }
        return JSONObject()
            .put("capture_advertised", captureAdvertised)
            .put("capture_discovery", captureDiscovery)
            .put("recent_logs", logArray)
    }

    private fun PackageIdentity.toJson(): JSONObject = JSONObject()
        .put("package_name", packageName)
        .put("user_id", userId)

    private fun JSONObject.putNullable(key: String, value: Any?): JSONObject =
        put(key, value ?: JSONObject.NULL)

    companion object {
        private const val ADAPTER_KEY = "adapter"
        private const val RESULT_KEY = "dpis_agent_payload"
    }
}
