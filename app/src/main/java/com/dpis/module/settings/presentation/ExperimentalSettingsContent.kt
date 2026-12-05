package com.dpis.module.settings.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.activity.ComponentActivity
import com.dpis.module.R
import com.dpis.module.ui.WatchUiMode
import com.dpis.module.ui.presentation.workspace.SecondaryPageScaffold
import com.dpis.module.ui.presentation.wear.WearExperimentalSettingsContent
import com.dpis.module.ui.presentation.design.setFeatureContent

/**
 * Standalone empty-state page kept separate from SettingsWorkspaceContent.
 */
@Composable
fun ExperimentalSettingsContent(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SecondaryPageScaffold(
        titleRes = R.string.settings_experimental_title,
        onBack = onBack,
        modifier = modifier,
    ) {
        item {
            Box(
                modifier = Modifier.fillParentMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                AdapterToggle(
                    title = R.string.settings_debug_agent_adapter_label,
                    summary = R.string.settings_debug_agent_adapter_summary,
                    checked = debugEnabled,
                    onChanged = { enabled ->
                        if (onDebugAdapterChanged(enabled)) debugEnabled = enabled
                    },
                )
                AdapterToggle(
                    title = R.string.settings_mcp_agent_adapter_label,
                    summary = R.string.settings_mcp_agent_adapter_summary,
                    checked = mcpEnabled,
                    onChanged = { enabled ->
                        if (onMcpAdapterChanged(enabled)) mcpEnabled = enabled
                    },
                )
            }
        }
    }
}

fun ComponentActivity.installExperimentalSettings() {
    setFeatureContent {
        if (WatchUiMode.shouldUseCompactUi(this@installExperimentalSettings)) {
            WearExperimentalSettingsContent()
        } else {
            ExperimentalSettingsContent(onBack = ::finish)
        }
    }
}
