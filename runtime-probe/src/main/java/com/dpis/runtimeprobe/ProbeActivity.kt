package com.dpis.runtimeprobe

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

class ProbeActivity : ComponentActivity() {
    private var sequence = 0L
    private var snapshotText by mutableStateOf("")
    private var snapshotCount by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sequence = probeFile().takeIf(File::exists)?.useLines { lines -> lines.count().toLong() } ?: 0L
        setContent {
            MaterialTheme {
                ProbeScreen(
                    packageName = packageName,
                    latestSnapshot = snapshotText,
                    snapshotCount = snapshotCount,
                    onRefresh = { capture("manual") },
                    onRotate = { toggleOrientation() },
                    onRecreate = { recreate() },
                    onShare = { shareEvidence() },
                )
            }
        }
        capture("launch")
    }

    override fun onResume() {
        super.onResume()
        capture("resume")
    }

    private fun capture(reason: String) {
        val json = RuntimeSnapshot.capture(this, reason, ++sequence)
        val file = probeFile()
        val previous = if (file.exists()) file.readLines().takeLast(MAX_ROWS - 1) else emptyList()
        file.writeText((previous + json).joinToString(separator = "\n", postfix = "\n"))
        snapshotText = json
        snapshotCount = previous.size.toLong() + 1
    }

    private fun toggleOrientation() {
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }

    private fun shareEvidence() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_subject, packageName))
            putExtra(Intent.EXTRA_TEXT, probeFile().takeIf(File::exists)?.readText().orEmpty())
        }
        startActivity(Intent.createChooser(send, getString(R.string.share_chooser)))
    }

    private fun probeFile() = File(filesDir, "runtime-probe.jsonl")

    private companion object {
        const val MAX_ROWS = 500
    }
}

@Composable
private fun ProbeScreen(
    packageName: String,
    latestSnapshot: String,
    snapshotCount: Long,
    onRefresh: () -> Unit,
    onRotate: () -> Unit,
    onRecreate: () -> Unit,
    onShare: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(packageName, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRefresh) { Text(stringResource(R.string.refresh)) }
            OutlinedButton(onClick = onRotate) { Text(stringResource(R.string.rotate)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRecreate) { Text(stringResource(R.string.recreate)) }
            OutlinedButton(onClick = onShare) {
                Text(stringResource(R.string.share_jsonl, snapshotCount))
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.dp_sample), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        ) {}
                        Text(stringResource(R.string.dp_box_label), style = MaterialTheme.typography.labelMedium)
                    }
                    Column {
                        Text(stringResource(R.string.dp_width_sample))
                        Surface(
                            modifier = Modifier.width(160.dp).height(12.dp),
                            color = MaterialTheme.colorScheme.tertiary,
                            shape = RoundedCornerShape(3.dp),
                        ) {}
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.sp_sample), style = MaterialTheme.typography.titleMedium)
                listOf(12, 16, 24, 40).forEach { size ->
                    Text(
                        stringResource(R.string.sp_sample_line, size),
                        fontSize = size.sp,
                        maxLines = 1,
                    )
                }
            }
        }

        Text(stringResource(R.string.snapshots_retained, snapshotCount), style = MaterialTheme.typography.labelLarge)
        Text(latestSnapshot.ifBlank { stringResource(R.string.waiting_for_snapshot) },
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.height(8.dp))
    }
}
