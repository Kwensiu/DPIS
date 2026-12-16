package io.github.kwensiu.dpis.config

object ConfigPreferenceKeys {
    @JvmField val TARGET_PACKAGES = "target_packages"
    @JvmField val SYSTEM_SERVER_HOOKS_ENABLED = "system_server.hooks_enabled"
    @JvmField val SYSTEM_SERVER_SAFE_MODE_ENABLED = "system_server.safe_mode_enabled"
    @JvmField val GLOBAL_LOG_ENABLED = "global.log_enabled"
    @JvmField val FONT_DEBUG_OVERLAY_ENABLED = "font.debug.overlay_enabled"

    @JvmField val DEBUG_AGENT_ADAPTER_ENABLED = "agent.debug_adapter_enabled"
    @JvmField val MCP_AGENT_ADAPTER_ENABLED = "agent.mcp_adapter_enabled"
}
