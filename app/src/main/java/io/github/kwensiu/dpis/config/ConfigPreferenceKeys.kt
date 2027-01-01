package io.github.kwensiu.dpis.config

object ConfigPreferenceKeys {
    @JvmField val TARGET_PACKAGES = "target_packages"
    @JvmField val SYSTEM_SERVER_HOOKS_ENABLED = "system_server.hooks_enabled"
    @JvmField val SYSTEM_SERVER_SAFE_MODE_ENABLED = "system_server.safe_mode_enabled"
    @JvmField val GLOBAL_LOG_ENABLED = "global.log_enabled"
    @JvmField val NOTIFICATIONS_ENABLED = "notifications.enabled"
    @JvmField val SCOPE_STOP_NOTIFICATIONS_ENABLED = "notifications.scope_stop_enabled"
    @JvmField val HOOK_RELOAD_NOTIFICATIONS_ENABLED = "notifications.hook_reload_enabled"
    @JvmField val DIAGNOSTIC_FOREGROUND_NOTIFICATION_ENABLED = "notifications.diagnostic_foreground_enabled"
    @JvmField val DIAGNOSTIC_RESTART_APP_ENABLED = "diagnostics.restart_app_enabled"
    @JvmField val DIAGNOSTIC_BACK_TO_STOP_ENABLED = "diagnostics.back_to_stop_enabled"
    @JvmField val DIAGNOSTIC_DURATION_ENABLED = "diagnostics.duration_enabled"
    @JvmField val DIAGNOSTIC_DURATION_SECONDS = "diagnostics.duration_seconds"
    @JvmField val DIAGNOSTIC_CACHE_RETENTION_DAYS = "diagnostics.cache_retention_days"
    @JvmField val FONT_DEBUG_OVERLAY_ENABLED = "font.debug.overlay_enabled"

    @JvmField val DEBUG_AGENT_ADAPTER_ENABLED = "agent.debug_adapter_enabled"
    @JvmField val MCP_AGENT_ADAPTER_ENABLED = "agent.mcp_adapter_enabled"
}
