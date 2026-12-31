package io.github.kwensiu.dpis.applist.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.design.ComposeMotionTokens
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.dialog.ConfirmDialogUiTokens
import io.github.kwensiu.dpis.ui.dialog.DialogColumn
import io.github.kwensiu.dpis.ui.dialog.DialogTitle
import io.github.kwensiu.dpis.ui.dialog.ModalDialog

@Composable
internal fun RestoreScopePrompt(
    visible: Boolean,
    actions: AppListPresentation.Actions,
    modifier: Modifier = Modifier,
) {
    var showDialog by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (!visible) showDialog = false
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(ComposeMotionTokens.CONTENT_TRANSITION_DURATION_MILLIS)) + scaleIn(
            initialScale = 0.8f,
            transformOrigin = TransformOrigin(1f, 1f),
        ),
        exit = fadeOut(tween(ComposeMotionTokens.CONTENT_EXIT_DURATION_MILLIS)) + scaleOut(
            targetScale = 0.8f,
            transformOrigin = TransformOrigin(1f, 1f),
        ),
        modifier = modifier,
    ) {
        FloatingActionButton(onClick = rememberClickAction { showDialog = true }) {
            Icon(painterResource(R.drawable.ic_sparkles_24), stringResource(R.string.restore_scope_prompt_fab))
        }
    }
    if (visible && showDialog) {
        RestoreScopePromptDialog(
            onRequest = {
                showDialog = false
                actions.requestRestoreScope()
            },
            onDismissPrompt = {
                showDialog = false
                actions.dismissRestoreScopePrompt()
            },
            onDismissDialog = { showDialog = false },
        )
    }
}

@Composable
private fun RestoreScopePromptDialog(
    onRequest: () -> Unit,
    onDismissPrompt: () -> Unit,
    onDismissDialog: () -> Unit,
) {
    val spacing = LocalSpacing.current
    ModalDialog(onDismissRequest = onDismissDialog) {
        DialogColumn(
            title = { DialogTitle(stringResource(R.string.restore_scope_prompt_title)) },
            actions = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    OutlinedButton(
                        onClick = rememberClickAction(onDismissPrompt),
                        modifier = Modifier.weight(1f).height(ConfirmDialogUiTokens.ActionHeight),
                        shape = ConfirmDialogUiTokens.ActionShape,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) { Text(stringResource(R.string.restore_scope_prompt_dismiss)) }
                    Button(
                        onClick = rememberClickAction(onRequest),
                        modifier = Modifier.weight(1f).height(ConfirmDialogUiTokens.ActionHeight),
                        shape = ConfirmDialogUiTokens.ActionShape,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) { Text(stringResource(R.string.restore_scope_prompt_request)) }
                }
            },
        ) {
            Text(
                text = stringResource(R.string.restore_scope_prompt_body),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
