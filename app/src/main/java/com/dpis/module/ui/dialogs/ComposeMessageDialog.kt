package com.dpis.module.ui.dialogs

import android.app.Activity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.dpis.module.ui.dialog.ComposeOverlay
import com.dpis.module.ui.dialog.ConfirmDialogUiTokens
import com.dpis.module.ui.dialog.DialogChrome
import com.dpis.module.ui.dialog.ModalDialog
import com.dpis.module.ui.design.ComposeDesignSystem
import com.dpis.module.ui.design.LocalSpacing
import com.dpis.module.ui.design.rememberClickAction
import com.dpis.module.ui.interop.toComposeAnnotatedString

/** Compose-owned informational dialog whose body may be updated by a Java controller. */
object ComposeMessageDialog {
    // TODO: Migrate after external progress/message updates are represented as Compose state.
    @JvmStatic
    fun show(
        activity: Activity,
        title: CharSequence,
        message: CharSequence,
        closeLabel: CharSequence,
    ): Handle = showInternal(activity, title, message, closeLabel)

    @JvmStatic
    fun show(
        activity: Activity,
        title: CharSequence,
        message: CharSequence,
        closeLabel: CharSequence,
        onDismiss: () -> Unit,
    ): Handle = showInternal(activity, title, message, closeLabel, onDismiss)

    @JvmStatic
    fun showLarge(
        activity: Activity,
        title: CharSequence,
        message: CharSequence,
        closeLabel: CharSequence
    ): Handle = showInternal(activity, title, message, closeLabel)

    private fun showInternal(
        activity: Activity,
        title: CharSequence,
        message: CharSequence,
        closeLabel: CharSequence,
        onDismiss: () -> Unit = {},
    ): Handle {
        val handle = Handle(message.toComposeAnnotatedString(), onDismiss)
        handle.overlay = ComposeOverlay.show(activity) { dismiss ->
            val close = {
                dismiss()
                handle.acknowledge()
            }
            ModalDialog(onDismissRequest = close) {
                MessageDialogContent(
                    title = title.toString(),
                    message = handle.message,
                    closeLabel = closeLabel.toString(),
                    onClose = close,
                )
            }
        }
        return handle
    }

    class Handle internal constructor(
        initialMessage: AnnotatedString,
        private val onDismiss: () -> Unit,
    ) {
        internal var message by mutableStateOf(initialMessage)
        internal lateinit var overlay: ComposeOverlay
        private val dismissed = java.util.concurrent.atomic.AtomicBoolean(false)

        fun setMessage(value: CharSequence?) {
            message = (value ?: "").toComposeAnnotatedString()
        }

        fun isShowing(): Boolean = overlay.isShowing()
        fun dismiss() = overlay.dismiss()

        internal fun acknowledge() {
            if (dismissed.compareAndSet(false, true)) onDismiss()
        }
    }
}

@Composable
internal fun MessageAlertDialog(
    onDismissRequest: () -> Unit,
    title: String,
    message: String,
    closeLabel: String,
) {
    ModalDialog(onDismissRequest = onDismissRequest) {
        MessageDialogContent(
            title = title,
            message = AnnotatedString(message),
            closeLabel = closeLabel,
            onClose = onDismissRequest,
        )
    }
}

@Composable
internal fun MessageDialogContent(
    title: String,
    message: AnnotatedString,
    closeLabel: String,
    onClose: () -> Unit
) {
    val spacing = LocalSpacing.current
    val closeAction = rememberClickAction(onClose)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(DialogChrome.SurfacePadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            title,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(spacing.md))
        Text(
            message,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = DialogChrome.ScrollBodyMaxHeight)
                .verticalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(spacing.lg))
        OutlinedButton(
            onClick = closeAction,
            modifier = Modifier
                .fillMaxWidth()
                .height(ConfirmDialogUiTokens.ActionHeight),
            shape = ConfirmDialogUiTokens.ActionShape
        ) {
            Text(closeLabel)
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MessageDialogContentPreview() {
    ComposeDesignSystem(darkTheme = false, dynamicColor = false) {
        MessageDialogContent(
            title = "Release notes",
            message = AnnotatedString("Changes in this version."),
            closeLabel = "Close",
            onClose = {}
        )
    }
}
