package com.dpis.module.diagnostics.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpis.module.R
import com.dpis.module.ui.presentation.workspace.SecondaryPageScaffold

@Composable
internal fun DiagnosticViewportConfigContent(
    onBack: () -> Unit,
    onGet: (String) -> String,
    onSet: (String, Int?) -> String,
) {
    var packageName by rememberSaveable { mutableStateOf("com.tencent.mobileqq") }
    var scalePercent by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf<String?>(null) }

    SecondaryPageScaffold(
        titleRes = R.string.diagnostic_viewport_config_title_debug_only,
        onBack = onBack,
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(stringResource(R.string.diagnostic_viewport_config_package_debug_only))
                    },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = scalePercent,
                    onValueChange = { scalePercent = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(stringResource(R.string.diagnostic_viewport_config_scale_debug_only))
                    },
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { result = onGet(packageName) }) {
                        Text(stringResource(R.string.diagnostic_viewport_config_get_debug_only))
                    }
                    Button(onClick = {
                        result = onSet(packageName, scalePercent.toIntOrNull())
                    }) {
                        Text(stringResource(R.string.diagnostic_viewport_config_set_debug_only))
                    }
                }
                result?.let { Text(it) }
            }
        }
    }
}
