package io.github.kwensiu.dpis.diagnostics.ui

import android.app.Activity
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.ExportBuilder
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.dialog.ComposeOverlay
import io.github.kwensiu.dpis.ui.dialog.ConfirmDialogUiTokens
import io.github.kwensiu.dpis.ui.dialog.DialogChrome
import io.github.kwensiu.dpis.ui.dialog.ModalDialog
import io.github.kwensiu.dpis.ui.dialog.ModalSheet
import io.github.kwensiu.dpis.ui.design.rememberClickAction

/** Compose-owned diagnostic result sheet; package creation and file actions remain host-owned. */
class ResultSheet(
    private val activity: Activity?,
    private val host: Host?,
) {
    interface Host {
        fun shareFeedbackDiagnostic(
            diagnosticPackage: ExportBuilder.DiagnosticPackage
        )

        fun saveFeedbackDiagnostic(
            diagnosticPackage: ExportBuilder.DiagnosticPackage
        )
    }
    fun show(diagnosticPackage: ExportBuilder.DiagnosticPackage?) {
        val activity = activity ?: return
        val host = host ?: return
        val result = diagnosticPackage?.result ?: return
        ComposeOverlay.show(activity) { dismiss ->
            ModalSheet(onDismissRequest = dismiss) {
                FeedbackDiagnosticResultContent(
                    title = activity.getString(
                        R.string.feedback_diagnostic_result_title,
                        result.request.label
                    ),
                    packageLine = activity.getString(
                        R.string.feedback_diagnostic_result_package_line,
                        valueOrUnknown(result.request.packageName)
                    ),
                    versionLine = activity.getString(
                        R.string.feedback_diagnostic_result_version_line,
                        valueOrUnknown(result.request.versionName)
                    ),
                    entries = diagnosticPackage.entries.map {
                        DiagnosticEntryUi(
                            it.name,
                            if (it.hasLineCount) {
                                activity.resources.getQuantityString(
                                    R.plurals.feedback_diagnostic_result_entry_meta,
                                    it.lineCount,
                                    it.lineCount,
                                    Formatter.formatFileSize(activity, it.byteCount.toLong())
                                )
                            } else {
                                Formatter.formatFileSize(activity, it.byteCount.toLong())
                            }
                        )
                    },
                    onSave = {
                        dismiss()
                        host.saveFeedbackDiagnostic(diagnosticPackage)
                    },
                    onShare = {
                        dismiss()
                        host.shareFeedbackDiagnostic(diagnosticPackage)
                    }
                )
            }
        }
    }

    private fun valueOrUnknown(value: String?): String {
        return value?.trim()?.takeIf(String::isNotEmpty)
            ?: activity?.getString(R.string.feedback_diagnostic_result_unknown).orEmpty()
    }
}

internal data class DiagnosticEntryUi(val name: String, val metadata: String)

@Composable
internal fun FeedbackDiagnosticResultContent(
    title: String,
    packageLine: String,
    versionLine: String,
    entries: List<DiagnosticEntryUi>,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    val spacing = LocalSpacing.current
    val saveWithHaptic = rememberClickAction(onSave)
    val shareWithHaptic = rememberClickAction(onShare)
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(
            start = DialogChrome.HorizontalPadding,
            top = 14.dp,
            end = DialogChrome.HorizontalPadding,
            bottom = spacing.xl,
        )
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = packageLine,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = versionLine,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Column {
            entries.forEachIndexed { index, entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(
                            diagnosticArtifactIcon(entry.name),
                        ),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    )
                    Text(
                        text = entry.metadata,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 128.dp),
                    )
                }
                if (index < entries.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.feedback_diagnostic_result_privacy_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = saveWithHaptic,
                modifier = Modifier.weight(1f).height(ConfirmDialogUiTokens.ActionHeight),
                shape = ConfirmDialogUiTokens.ActionShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
            ) {
                Text(stringResource(R.string.feedback_diagnostic_save_action))
            }
            Button(
                onClick = shareWithHaptic,
                modifier = Modifier.weight(1f).height(ConfirmDialogUiTokens.ActionHeight),
                shape = ConfirmDialogUiTokens.ActionShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
            ) {
                Text(stringResource(R.string.feedback_diagnostic_share_action))
            }
        }
    }
}

/** Shared Compose progress dialog used while the diagnostic ZIP is being built. */
object PackagingDialog {
    fun show(activity: Activity): ComposeOverlay = ComposeOverlay.show(activity) { _ ->
        ModalDialog(
            onDismissRequest = {},
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            FeedbackDiagnosticPackagingContent()
        }
    }
}

@Composable
internal fun FeedbackDiagnosticPackagingContent() {
    val spacing = LocalSpacing.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(DialogChrome.SurfacePadding)
    ) {
        Text(
            text = stringResource(R.string.feedback_diagnostic_packaging_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(spacing.md))
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Spacer(Modifier.height(spacing.md))
        Text(
            text = stringResource(R.string.feedback_diagnostic_packaging_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun FeedbackDiagnosticResultContentPreview() {
    ComposeDesignSystem(darkTheme = false, dynamicColor = false) {
        FeedbackDiagnosticResultContent(
            title = "Diagnostic package ready: Demo",
            packageLine = "Package: example.app",
            versionLine = "Version: 1.0",
            entries = listOf(
                DiagnosticEntryUi("diagnostic.txt", "42 lines - 2048 bytes"),
                DiagnosticEntryUi("dpis-log.txt", "18 lines - 900 bytes")
            ),
            onSave = {},
            onShare = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun FeedbackDiagnosticPackagingContentDarkPreview() {
    ComposeDesignSystem(darkTheme = true, dynamicColor = false) {
        FeedbackDiagnosticPackagingContent()
    }
}
