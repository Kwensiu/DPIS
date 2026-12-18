package io.github.kwensiu.dpis.runtime.ui

import android.app.Activity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.dialog.ComposeOverlay
import io.github.kwensiu.dpis.ui.dialog.DialogChrome
import io.github.kwensiu.dpis.ui.dialog.ModalDialog
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.design.rememberClickAction

object ModuleRuntimeReloadComposeDialog {
    fun show(activity: Activity, onDismissed: Runnable): ComposeOverlay {
        val overlay = ComposeOverlay.show(activity) { dismiss ->
            ModalDialog(onDismissRequest = dismiss) {
                RuntimeReloadNoticeContent(dismiss)
            }
        }
        overlay.setOnDismissListener(onDismissed)
        return overlay
    }
}

@Composable
internal fun RuntimeReloadNoticeContent(onAcknowledge: () -> Unit) {
    val spacing = LocalSpacing.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = DialogChrome.HorizontalPadding,
                vertical = DialogChrome.TopPadding
            ),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) {
            Icon(painterResource(R.drawable.ic_error_outline_24), null,
                Modifier
                    .padding(spacing.sm)
                    .size(32.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(spacing.md))
        Text(stringResource(R.string.module_runtime_reload_title),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(spacing.md))
        Text(stringResource(R.string.module_runtime_reload_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(spacing.lg))
        Button(
            onClick = rememberClickAction(onAcknowledge),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("runtime-reload-notice-ack"),
        ) {
            Text(stringResource(R.string.module_runtime_reload_ack_button))
        }
    }
}