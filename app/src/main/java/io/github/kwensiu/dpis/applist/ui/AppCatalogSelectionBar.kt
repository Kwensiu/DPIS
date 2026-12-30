package io.github.kwensiu.dpis.applist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.applist.AppListScopeTarget
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.dialog.ConfirmDialogUiTokens
import io.github.kwensiu.dpis.ui.dialog.DialogColumn
import io.github.kwensiu.dpis.ui.dialog.DialogTitle
import io.github.kwensiu.dpis.ui.dialog.ModalDialog
import io.github.kwensiu.dpis.ui.workspace.ToolbarOverflowMenu
import io.github.kwensiu.dpis.ui.workspace.ToolbarOverflowMenuGroup
import io.github.kwensiu.dpis.ui.workspace.ToolbarOverflowMenuItem

private enum class BatchConfirmation(val titleRes: Int, val messageRes: Int, val actionRes: Int) {
    RemoveScope(
        R.string.app_list_batch_remove_scope_title,
        R.plurals.app_list_batch_remove_scope_message,
        R.string.scope_remove_button,
    ),
    ResetConfigs(
        R.string.app_list_batch_reset_title,
        R.plurals.app_list_batch_reset_message,
        R.string.dialog_disable_button,
    ),
}

@Composable
internal fun AppCatalogSelectionBar(
    state: AppListPresentation.State,
    actions: AppListPresentation.SelectionActions,
) {
    val page = state.selection.page ?: state.selectedPage
    val keys = state.selection.packageNames
    val visible = state.itemsFor(page)
    val selectable = state.selectionItemsFor(page)
    val selected = remember(selectable, keys) { selectable.filter { it.packageName in keys } }
    val idle = !state.selection.batchOperationRunning
    var confirm by remember(page) { mutableStateOf<BatchConfirmation?>(null) }
    var menuOpen by remember(page) { mutableStateOf(false) }
    BackHandler(enabled = idle, onBack = actions::exitSelection)
    Column(Modifier.fillMaxWidth().height(AppCatalogTabHeight)) {
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CatalogSelectionButton(R.drawable.ic_close_24, R.string.app_list_selection_close, idle, actions::exitSelection)
            Text(
                text = pluralStringResource(R.plurals.app_list_selection_count, selected.size, selected.size),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            CatalogSelectionButton(
                R.drawable.ic_select_all_24,
                R.string.app_list_select_all,
                idle && visible.any { it.packageName !in keys },
            ) { actions.selectAll(page, visible) }
            CatalogSelectionButton(R.drawable.ic_flip_24, R.string.app_list_invert_selection, idle && visible.isNotEmpty()) {
                actions.invertSelection(page, visible)
            }
            Box {
                CatalogSelectionButton(R.drawable.ic_more_vert_24, R.string.app_list_batch_actions, idle) { menuOpen = true }
                if (menuOpen && idle) {
                    val scopeReadable = selected.isNotEmpty() && selected.all { it.scopeKnown }
                    ToolbarOverflowMenu(expanded = true, onDismiss = { menuOpen = false }, groupCount = 3) {
                        ToolbarOverflowMenuGroup(index = 0, count = 3, spacingAfter = true) {
                            ToolbarOverflowMenuItem(R.string.app_list_menu_scope, enabled = scopeReadable, onClick = {
                                menuOpen = false
                                actions.changeSelectedScope(AppListScopeTarget.IN_SCOPE, selected)
                            })
                            ToolbarOverflowMenuItem(R.string.app_list_menu_remove, enabled = scopeReadable, onClick = {
                                menuOpen = false
                                confirm = BatchConfirmation.RemoveScope
                            })
                        }
                        ToolbarOverflowMenuGroup(index = 1, count = 3, spacingAfter = true) {
                            ToolbarOverflowMenuItem(
                                R.string.app_list_menu_enable,
                                enabled = selected.any { it.hasDpisPackageConfig() && !it.dpisEnabled },
                                onClick = {
                                    menuOpen = false
                                    actions.setSelectedConfigsEnabled(true, selected)
                                },
                            )
                            ToolbarOverflowMenuItem(R.string.app_list_menu_disable, enabled = selected.any { it.dpisEnabled }, onClick = {
                                menuOpen = false
                                actions.setSelectedConfigsEnabled(false, selected)
                            })
                        }
                        ToolbarOverflowMenuGroup(index = 2, count = 3) {
                            ToolbarOverflowMenuItem(
                                R.string.app_list_menu_reset,
                                enabled = selected.any { it.hasDpisPackageConfig() },
                                onClick = {
                                    menuOpen = false
                                    confirm = BatchConfirmation.ResetConfigs
                                },
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
    confirm?.takeIf { idle && selected.isNotEmpty() }?.let { operation ->
        BatchConfirmationDialog(
            operation = operation,
            selectedCount = selected.size,
            onDismiss = { confirm = null },
            onConfirm = {
                confirm = null
                when (operation) {
                    BatchConfirmation.RemoveScope -> actions.changeSelectedScope(AppListScopeTarget.OUT_OF_SCOPE, selected)
                    BatchConfirmation.ResetConfigs -> actions.resetSelectedConfigs(selected)
                }
            },
        )
    }
}

@Composable
private fun CatalogSelectionButton(icon: Int, label: Int, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = rememberClickAction(onClick), enabled = enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

@Composable
private fun BatchConfirmationDialog(
    operation: BatchConfirmation,
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val spacing = LocalSpacing.current
    ModalDialog(onDismissRequest = onDismiss) {
        DialogColumn(
            title = { DialogTitle(stringResource(operation.titleRes)) },
            actions = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    OutlinedButton(
                        onClick = rememberClickAction(onDismiss),
                        modifier = Modifier.weight(1f).height(ConfirmDialogUiTokens.ActionHeight),
                        shape = ConfirmDialogUiTokens.ActionShape,
                    ) { Text(stringResource(R.string.dialog_cancel_button)) }
                    Button(
                        onClick = rememberClickAction(onConfirm),
                        modifier = Modifier.weight(1f).height(ConfirmDialogUiTokens.ActionHeight),
                        shape = ConfirmDialogUiTokens.ActionShape,
                    ) { Text(stringResource(operation.actionRes)) }
                }
            },
        ) {
            Text(
                text = pluralStringResource(operation.messageRes, selectedCount, selectedCount),
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
