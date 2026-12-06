package com.dpis.module.settings.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpis.module.DpisApplication
import com.dpis.module.R
import com.dpis.module.ui.WatchUiMode
import com.dpis.module.ui.presentation.workspace.SecondaryPageScaffold
import com.dpis.module.ui.presentation.wear.WearExperimentalSettingsContent
import com.dpis.module.ui.presentation.design.setFeatureContent

/** Standalone page for experimental adapter settings. */
@Composable
fun ExperimentalSettingsContent(
    onBack: () -> Unit,
    debugAdapterEnabled: Boolean,
    mcpAdapterEnabled: Boolean,
    onDebugAdapterChanged: (Boolean) -> Boolean,
    onMcpAdapterChanged: (Boolean) -> Boolean,
    modifier: Modifier = Modifier,
) {
    var debugEnabled by rememberSaveable { mutableStateOf(debugAdapterEnabled) }
    var mcpEnabled by rememberSaveable { mutableStateOf(mcpAdapterEnabled) }
    SecondaryPageScaffold(
        titleRes = R.string.settings_experimental_title,
        onBack = onBack,
        modifier = modifier,
    ) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
@Composable
private fun AdapterToggle(
    title: Int,
    summary: Int,
    checked: Boolean,
    onChanged: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onChanged(!checked) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChanged)
    }
}


fun ComponentActivity.installExperimentalSettings() {
    val configStore = DpisApplication.getConfigStore()
    setFeatureContent {
        if (WatchUiMode.shouldUseCompactUi(this@installExperimentalSettings)) {
            WearExperimentalSettingsContent(
                debugAdapterEnabled = configStore.isDebugAgentAdapterEnabled,
                mcpAdapterEnabled = configStore.isMcpAgentAdapterEnabled,
                onDebugAdapterChanged = configStore::setDebugAgentAdapterEnabled,
                onMcpAdapterChanged = configStore::setMcpAgentAdapterEnabled,
            )
        } else {
            ExperimentalSettingsContent(
                onBack = ::finish,
                debugAdapterEnabled = configStore.isDebugAgentAdapterEnabled,
                mcpAdapterEnabled = configStore.isMcpAgentAdapterEnabled,
                onDebugAdapterChanged = configStore::setDebugAgentAdapterEnabled,
                onMcpAdapterChanged = configStore::setMcpAgentAdapterEnabled,
            )
        }
    }
}
