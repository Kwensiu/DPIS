package io.github.kwensiu.dpis.ui.dialog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.kwensiu.dpis.ui.editor.TextInputFocusBoundary
import io.github.kwensiu.dpis.ui.editor.imeWindowPan

/** Standard container for dialogs whose visibility is owned by Compose state. */
@Composable
internal fun ModalDialog(
    onDismissRequest: () -> Unit,
    // Let the content express the responsive Material width instead of inheriting the platform's
    // narrow alert-dialog width, which is too small for long localized labels.
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    imeFocusBoundary: TextInputFocusBoundary? = null,
    content: @Composable () -> Unit,
) {
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        if (imeFocusBoundary == null) {
            DialogSurface(content)
        } else {
            // An edge-to-edge input dialog retains its normal center position until the focused
            // field would cross the IME. The shared pan modifier then moves it only by overlap.
            Box(
                modifier = Modifier.fillMaxSize().imeWindowPan(imeFocusBoundary),
                contentAlignment = Alignment.Center,
            ) {
                DialogSurface(content)
            }
        }
    }
}

@Composable
private fun DialogSurface(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.dialogSurfaceModifier(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 6.dp,
        content = content,
    )
}

/**
 * Standard phone/tablet dialog layout. The title and actions remain available while the body
 * scrolls, so short-height and landscape windows do not strand a required action off-screen.
 */
@Composable
internal fun StructuredModalDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
    actions: @Composable () -> Unit,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
) {
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        Surface(
            modifier = Modifier.dialogSurfaceModifier(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 6.dp,
        ) {
            Column {
                Box(Modifier.fillMaxWidth()) { title() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    content = body,
                )
                Box(Modifier.fillMaxWidth()) { actions() }
            }
        }
    }
}

@Composable
private fun Modifier.dialogSurfaceModifier(): Modifier {
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val maxHeight = (windowHeight * 0.88f).coerceAtLeast(240.dp)
    return fillMaxWidth()
        .widthIn(max = 560.dp)
        // Leave visible context around the dialog and reserve space for the system UI.
        .heightIn(max = maxHeight)
        .padding(horizontal = 24.dp, vertical = 24.dp)
}
