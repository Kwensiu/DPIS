package io.github.kwensiu.dpis.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import io.github.kwensiu.dpis.ui.workspace.PageChromeTokens
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.workspace.SecondaryPageScaffold
import io.github.kwensiu.dpis.ui.wear.WearNotificationSettingsContent

@Composable
fun NotificationSettingsActivityContent(
    notificationsEnabled: Boolean,
    scopeStopEnabled: Boolean,
    hookReloadEnabled: Boolean,
    diagnosticForegroundNotificationEnabled: Boolean,
    onNotificationsChanged: (Boolean) -> Boolean,
    onScopeStopChanged: (Boolean) -> Boolean,
    onHookReloadChanged: (Boolean) -> Boolean,
    onDiagnosticForegroundNotificationChanged: (Boolean) -> Boolean,
    onBack: () -> Unit,
    compactUi: Boolean,
) {
    if (compactUi) {
        WearNotificationSettingsContent(
            notificationsEnabled = notificationsEnabled,
            scopeStopEnabled = scopeStopEnabled,
            hookReloadEnabled = hookReloadEnabled,
            diagnosticForegroundNotificationEnabled = diagnosticForegroundNotificationEnabled,
            onNotificationsChanged = onNotificationsChanged,
            onScopeStopChanged = onScopeStopChanged,
            onHookReloadChanged = onHookReloadChanged,
            onDiagnosticForegroundNotificationChanged = onDiagnosticForegroundNotificationChanged,
        )
        return
    }
    var notifications by remember { mutableStateOf(notificationsEnabled) }
    var scopeStop by remember { mutableStateOf(scopeStopEnabled) }
    var hookReload by remember { mutableStateOf(hookReloadEnabled) }
    var diagnosticForegroundNotification by remember { mutableStateOf(diagnosticForegroundNotificationEnabled) }
    SecondaryPageScaffold(
        titleRes = R.string.settings_notifications_title,
        onBack = onBack,
    ) {
        item {
            SettingsGroup(R.string.settings_notifications_options) {
                SettingsSwitchRow(
                    null,
                    R.string.settings_notifications_enabled,
                    null,
                    notifications,
                    true,
                    index = 0,
                    total = 1,
                    onChanged = { enabled ->
                        if (onNotificationsChanged(enabled)) notifications = enabled
                    },
                )
                Spacer(Modifier.height(PageChromeTokens.SectionBlockGap))
                SettingsSwitchRow(
                    null,
                    R.string.settings_scope_stop_notifications,
                    null,
                    scopeStop,
                    notifications,
                    index = 0,
                    total = 3,
                    onChanged = { enabled ->
                        if (onScopeStopChanged(enabled)) scopeStop = enabled
                    },
                )
                SettingsSwitchRow(
                    null,
                    R.string.settings_hook_reload_notifications,
                    null,
                    hookReload,
                    notifications,
                    index = 1,
                    total = 3,
                    onChanged = { enabled ->
                        if (onHookReloadChanged(enabled)) hookReload = enabled
                    },
                )
                SettingsSwitchRow(
                    null,
                    R.string.settings_diagnostic_foreground_notification,
                    R.string.settings_diagnostic_foreground_notification_hint,

                    diagnosticForegroundNotification,
                    true,
                    index = 2,
                    total = 3,
                    onChanged = { enabled ->
                        if (onDiagnosticForegroundNotificationChanged(enabled)) {
                            diagnosticForegroundNotification = enabled
                        }
                    },
                )
            }
        }
    }
}
