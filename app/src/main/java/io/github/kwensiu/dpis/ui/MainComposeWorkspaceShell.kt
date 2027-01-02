package io.github.kwensiu.dpis.ui

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import io.github.kwensiu.dpis.settings.PageSettingsStore
import io.github.kwensiu.dpis.ui.workspace.WorkspaceDestination
import io.github.kwensiu.dpis.ui.workspace.WorkspaceShell

/**
 * Main-state-aware Compose entry point. The Activity supplies dispatch so
 * requests still pass through its existing loading and rendering coordination.
 */
@Composable
internal fun MainComposeWorkspaceShell(
    mode: MainUiState.WorkspaceMode,
    isCompactUi: Boolean,
    dispatch: (MainUiAction) -> Unit,
    modifier: Modifier = Modifier,
    showCompactNavigation: Boolean = true,
    overlay: (@Composable (contentWidth: Dp) -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit
) {
    val (destinations, homeDestination) = rememberWorkspaceNavigation()
    val selectedDestination = MainComposeWorkspaceAdapter.destinationFor(mode)
    BackHandler(enabled = homeDestination != null && selectedDestination != homeDestination) {
        val destination = homeDestination ?: return@BackHandler
        dispatch(
            MainUiAction.workspaceModeChanged(
                MainComposeWorkspaceAdapter.workspaceModeFor(destination),
            ),
        )
    }
    WorkspaceShell(
        selectedDestination = selectedDestination,
        onDestinationSelected = { destination ->
            dispatch(
                MainUiAction.workspaceModeChanged(
                    MainComposeWorkspaceAdapter.workspaceModeFor(destination)
                )
            )
        },
        isCompactUi = isCompactUi,
        showCompactNavigation = showCompactNavigation,
        destinations = destinations,
        modifier = modifier,
        overlay = overlay,
        content = content
    )
}

private data class WorkspaceNavigation(
    val destinations: List<WorkspaceDestination>,
    val homeDestination: WorkspaceDestination?,
)

@Composable
private fun rememberWorkspaceNavigation(): WorkspaceNavigation {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(PageSettingsStore.PREFS_NAME, 0) }
    var navigation by remember(prefs) { mutableStateOf(readWorkspaceNavigation(prefs)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, _ ->
            navigation = readWorkspaceNavigation(changedPrefs)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        navigation = readWorkspaceNavigation(prefs)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return navigation
}

private fun readWorkspaceNavigation(prefs: SharedPreferences): WorkspaceNavigation {
    val hidden = PageSettingsStore.getHiddenWorkspaces(prefs)
    val destinations = PageSettingsStore.getWorkspaceOrder(prefs).mapNotNull { name ->
        WorkspaceDestination.entries.firstOrNull { it.name == name && it.name !in hidden }
    }
    return WorkspaceNavigation(
        destinations,
        workspaceHomeDestination(PageSettingsStore.getDefaultStartupPage(prefs), destinations),
    )
}

/** Visible tab that back should restore before the system can leave the task. */
internal fun workspaceHomeDestination(
    defaultPageName: String,
    visible: List<WorkspaceDestination>,
): WorkspaceDestination? {
    if (visible.isEmpty()) {
        return null
    }
    val preferred = visible.firstOrNull { it.name == defaultPageName }
    if (preferred != null) {
        return preferred
    }
    return visible.firstOrNull { it == WorkspaceDestination.HOME } ?: visible.first()
}
