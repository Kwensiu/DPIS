package io.github.kwensiu.dpis.config

import android.content.SharedPreferences
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache.Companion.DEFAULT_RETENTION_DAYS
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache.Companion.FOREVER
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsStore
import io.github.kwensiu.dpis.settings.AppUiScaleManager

/**
 * Owns persisted application-wide settings. Package-scoped display state stays
 * outside this class so global settings cannot accidentally join package backup
 * or migration workflows.
 */
internal class GlobalConfigStore(
    private val containsPrimary: (String) -> Boolean,
    private val getInt: (String, Int) -> Int,
    private val getBoolean: (String, Boolean) -> Boolean,
    private val getLocalOnlyInt: (String, Int) -> Int,
    private val getLocalOnlyBoolean: (String, Boolean) -> Boolean,
    private val commitPrimary: (SharedPreferences.Editor.() -> Unit) -> Boolean,
    private val commitLocalOnly: (SharedPreferences.Editor.() -> Unit) -> Boolean
) {
    fun systemServerHooksEnabled(): Boolean =
        !BuildConfig.DEBUG || getBoolean(ConfigPreferenceKeys.SYSTEM_SERVER_HOOKS_ENABLED, true)

    fun hasSystemServerHooksEnabled(): Boolean = containsPrimary(ConfigPreferenceKeys.SYSTEM_SERVER_HOOKS_ENABLED)
    fun systemServerSafeModeEnabled(): Boolean = getBoolean(ConfigPreferenceKeys.SYSTEM_SERVER_SAFE_MODE_ENABLED, true)
    fun hasSystemServerSafeModeEnabled(): Boolean = containsPrimary(ConfigPreferenceKeys.SYSTEM_SERVER_SAFE_MODE_ENABLED)
    fun globalLogEnabled(): Boolean = getBoolean(ConfigPreferenceKeys.GLOBAL_LOG_ENABLED, false)
    fun hasGlobalLogEnabled(): Boolean = containsPrimary(ConfigPreferenceKeys.GLOBAL_LOG_ENABLED)

    fun notificationsEnabled(): Boolean = getBoolean(ConfigPreferenceKeys.NOTIFICATIONS_ENABLED, true)
    fun scopeStopNotificationsEnabled(): Boolean =
        getBoolean(ConfigPreferenceKeys.SCOPE_STOP_NOTIFICATIONS_ENABLED, true)
    fun hookReloadNotificationsEnabled(): Boolean =
        getBoolean(ConfigPreferenceKeys.HOOK_RELOAD_NOTIFICATIONS_ENABLED, true)
    fun diagnosticForegroundNotificationEnabled(): Boolean =
        getBoolean(ConfigPreferenceKeys.DIAGNOSTIC_FOREGROUND_NOTIFICATION_ENABLED, true)

    fun diagnosticRestartAppEnabled(): Boolean =
        getBoolean(ConfigPreferenceKeys.DIAGNOSTIC_RESTART_APP_ENABLED, true)
    fun setDiagnosticRestartAppEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.DIAGNOSTIC_RESTART_APP_ENABLED, enabled)
    }
    fun diagnosticBackToStopEnabled(): Boolean =
        getBoolean(ConfigPreferenceKeys.DIAGNOSTIC_BACK_TO_STOP_ENABLED, true)
    fun setDiagnosticBackToStopEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.DIAGNOSTIC_BACK_TO_STOP_ENABLED, enabled)
    }
    fun diagnosticDurationEnabled(): Boolean =
        getBoolean(ConfigPreferenceKeys.DIAGNOSTIC_DURATION_ENABLED, false)
    fun setDiagnosticDurationEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.DIAGNOSTIC_DURATION_ENABLED, enabled)
    }
    fun diagnosticDurationSeconds(): Int =
        getInt(ConfigPreferenceKeys.DIAGNOSTIC_DURATION_SECONDS, 30).coerceIn(1, 86_400)
    fun setDiagnosticDurationSeconds(seconds: Int) = commitPrimary {
        putInt(ConfigPreferenceKeys.DIAGNOSTIC_DURATION_SECONDS, seconds.coerceIn(1, 86_400))
    }
    fun diagnosticCacheRetentionDays(): Int {
        val days = getInt(ConfigPreferenceKeys.DIAGNOSTIC_CACHE_RETENTION_DAYS, DEFAULT_RETENTION_DAYS)
        return days.takeIf { it in DIAGNOSTIC_CACHE_RETENTION_OPTIONS } ?: DEFAULT_RETENTION_DAYS
    }

    fun setDiagnosticCacheRetentionDays(days: Int): Boolean {
        if (days !in DIAGNOSTIC_CACHE_RETENTION_OPTIONS) return false
        val key = ConfigPreferenceKeys.DIAGNOSTIC_CACHE_RETENTION_DAYS
        val previous = if (containsPrimary(key)) getInt(key, DEFAULT_RETENTION_DAYS) else null
        var saved = false
        try {
            saved = commitPrimary { putInt(key, days) }
            return saved
        } finally {
            // SharedPreferences updates memory before disk. Restore absence too, so fallback still wins.
            if (!saved && containsPrimary(key) && getInt(key, -1) == days) {
                commitPrimary {
                    if (previous == null) remove(key) else putInt(key, previous)
                }
            }
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.NOTIFICATIONS_ENABLED, enabled)
    }
    fun setScopeStopNotificationsEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.SCOPE_STOP_NOTIFICATIONS_ENABLED, enabled)
    }
    fun setHookReloadNotificationsEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.HOOK_RELOAD_NOTIFICATIONS_ENABLED, enabled)
    }
    fun setDiagnosticForegroundNotificationEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.DIAGNOSTIC_FOREGROUND_NOTIFICATION_ENABLED, enabled)
    }

    fun setSystemServerHooksEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.SYSTEM_SERVER_HOOKS_ENABLED, enabled)
    }

    fun setSystemServerSafeModeEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.SYSTEM_SERVER_SAFE_MODE_ENABLED, enabled)
    }

    fun setGlobalLogEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.GLOBAL_LOG_ENABLED, enabled)
    }

    fun debugAgentAdapterEnabled(): Boolean =
        getBoolean(ConfigPreferenceKeys.DEBUG_AGENT_ADAPTER_ENABLED, false)

    fun setDebugAgentAdapterEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.DEBUG_AGENT_ADAPTER_ENABLED, enabled)
    }

    fun mcpAgentAdapterEnabled(): Boolean =
        getBoolean(ConfigPreferenceKeys.MCP_AGENT_ADAPTER_ENABLED, false)

    fun setMcpAgentAdapterEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.MCP_AGENT_ADAPTER_ENABLED, enabled)
    }

    fun interfaceScalePercent(): Int = AppUiScaleManager.normalizeScalePercent(
        getLocalOnlyInt(KEY_INTERFACE_SCALE_PERCENT, AppUiScaleManager.DEFAULT_SCALE_PERCENT)
    )

    fun setInterfaceScalePercent(percent: Int) = commitLocalOnly {
        putInt(KEY_INTERFACE_SCALE_PERCENT, AppUiScaleManager.normalizeScalePercent(percent))
    }

    fun startupDisclaimerAccepted(): Boolean = getLocalOnlyBoolean(KEY_STARTUP_DISCLAIMER_ACCEPTED, false)

    fun setStartupDisclaimerAccepted(accepted: Boolean) = commitLocalOnly {
        putBoolean(KEY_STARTUP_DISCLAIMER_ACCEPTED, accepted)
    }

    fun fontDebugOverlayEnabled(): Boolean = getBoolean(ConfigPreferenceKeys.FONT_DEBUG_OVERLAY_ENABLED, false)
    fun setFontDebugOverlayEnabled(enabled: Boolean) = commitPrimary {
        putBoolean(ConfigPreferenceKeys.FONT_DEBUG_OVERLAY_ENABLED, enabled)
    }

    fun fontDebugSelectedMode(): Int = getInt(KEY_FONT_DEBUG_SELECTED_MODE, DebugStatsStore.MODE_CHAIN)
    fun setFontDebugSelectedMode(mode: Int) = commitPrimary { putInt(KEY_FONT_DEBUG_SELECTED_MODE, mode) }
    fun fontDebugSelectedWindow(): Int = getInt(KEY_FONT_DEBUG_SELECTED_WINDOW, DebugStatsStore.WINDOW_ALL)
    fun setFontDebugSelectedWindow(window: Int) = commitPrimary { putInt(KEY_FONT_DEBUG_SELECTED_WINDOW, window) }

    fun hyperOsFlutterFontHookEnabled(): Boolean = getBoolean(KEY_HYPEROS_FLUTTER_FONT_HOOK_ENABLED, false)
    fun flutterFontHookEnabled(): Boolean = getBoolean(KEY_FLUTTER_FONT_HOOK_ENABLED, false)
    fun flutterSettingsFontHookEnabled(): Boolean = getBoolean(KEY_FLUTTER_SETTINGS_FONT_HOOK_ENABLED, false)
    fun hasFlutterSettingsFontHookEnabled(): Boolean = containsPrimary(KEY_FLUTTER_SETTINGS_FONT_HOOK_ENABLED)
    fun hasFlutterFontHookEnabled(): Boolean = containsPrimary(KEY_FLUTTER_FONT_HOOK_ENABLED)
    fun hasHyperOsFlutterFontHookEnabled(): Boolean = containsPrimary(KEY_HYPEROS_FLUTTER_FONT_HOOK_ENABLED)
    fun setFlutterSettingsFontHookEnabled(enabled: Boolean) = commitPrimary { putBoolean(KEY_FLUTTER_SETTINGS_FONT_HOOK_ENABLED, enabled) }
    fun setFlutterFontHookEnabled(enabled: Boolean) = commitPrimary { putBoolean(KEY_FLUTTER_FONT_HOOK_ENABLED, enabled) }
    fun setHyperOsFlutterFontHookEnabled(enabled: Boolean) = commitPrimary { putBoolean(KEY_HYPEROS_FLUTTER_FONT_HOOK_ENABLED, enabled) }

    fun getDebugInt(key: String?, defaultValue: Int): Int = if (key == null) defaultValue else getInt(key, defaultValue)
    fun setDebugInt(key: String?, value: Int): Boolean = key != null && commitPrimary { putInt(key, value) }

    companion object {
        private val DIAGNOSTIC_CACHE_RETENTION_OPTIONS = setOf(FOREVER, 3, DEFAULT_RETENTION_DAYS, 30)

        const val KEY_INTERFACE_SCALE_PERCENT = "ui.interface_scale_percent"
        const val KEY_STARTUP_DISCLAIMER_ACCEPTED = "ui.startup_disclaimer_accepted"
        const val KEY_FONT_DEBUG_SELECTED_MODE = "font.debug.selected_mode"
        const val KEY_FONT_DEBUG_SELECTED_WINDOW = "font.debug.selected_window"
        const val KEY_FLUTTER_FONT_HOOK_ENABLED = "font.flutter_hook_enabled"
        const val KEY_FLUTTER_SETTINGS_FONT_HOOK_ENABLED = "font.flutter_settings_hook_enabled"
        const val KEY_HYPEROS_FLUTTER_FONT_HOOK_ENABLED = "font.hyperos_flutter_hook_enabled"
    }
}
