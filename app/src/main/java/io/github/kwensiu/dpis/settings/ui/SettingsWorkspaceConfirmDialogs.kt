package io.github.kwensiu.dpis.settings.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.dialog.ConfirmAlertDialog

/** Shared phone/Wear confirms for launcher visibility. */
@Composable
internal fun SettingsWorkspaceConfirmDialogs(
    hideLauncherVisible: Boolean,
    onDismissHideLauncher: () -> Unit,
    onConfirmHideLauncher: () -> Unit,
) {
    SettingsDangerConfirm(
        visible = hideLauncherVisible,
        title = R.string.settings_hide_launcher_icon_confirm_title,
        message = R.string.settings_hide_launcher_icon_confirm_message,
        onDismiss = onDismissHideLauncher,
        onConfirm = onConfirmHideLauncher,
    )
}

@Composable
private fun SettingsDangerConfirm(
    visible: Boolean,
    @StringRes title: Int,
    @StringRes message: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    if (!visible) return
    ConfirmAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(title),
        message = stringResource(message),
        cancelLabel = stringResource(R.string.dialog_process_action_confirm_negative),
        confirmLabel = stringResource(R.string.dialog_process_action_confirm_positive),
        onConfirm = onConfirm,
    )
}
