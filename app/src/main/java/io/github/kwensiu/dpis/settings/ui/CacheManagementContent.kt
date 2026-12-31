package io.github.kwensiu.dpis.settings.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageGroup
import io.github.kwensiu.dpis.diagnostics.groupDiagnosticPackages
import io.github.kwensiu.dpis.ui.appicon.rememberInstalledAppIconBitmap
import io.github.kwensiu.dpis.ui.design.ChoiceMenu
import io.github.kwensiu.dpis.ui.design.ChoiceOption
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.editor.EditorBottomSheet
import io.github.kwensiu.dpis.ui.workspace.PageSectionLabel
import io.github.kwensiu.dpis.ui.workspace.SecondaryPageScaffold
import io.github.kwensiu.dpis.ui.workspace.dpisSegmentedShapes
import io.github.kwensiu.dpis.ui.workspace.segmentedRowColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun CacheManagementContent(
    state: CacheManagementState,
    onRetentionDaysChanged: (Int) -> Unit,
    onClear: () -> Unit,
    onSave: (DiagnosticPackageCache.Entry) -> Unit,
    onShare: (DiagnosticPackageCache.Entry) -> Unit,
    onDelete: (DiagnosticPackageCache.Entry) -> Unit,
    onBack: () -> Unit,
    compactUi: Boolean = false,
) {
    val spacing = LocalSpacing.current
    val (entries, appLabels, usage) = state.snapshot
    val groups = remember(entries) { groupDiagnosticPackages(entries) }
    var selectedPackageName by rememberSaveable { mutableStateOf<String?>(null) }
    val packagesLoaded = !state.loading && !state.loadFailed
    val selectedGroup = if (selectedPackageName != null && packagesLoaded) {
        groups.firstOrNull { it.packageName == selectedPackageName }
    } else {
        null
    }
    if (selectedGroup == null && selectedPackageName != null && packagesLoaded) {
        LaunchedEffect(selectedPackageName) { selectedPackageName = null }
    }

    SecondaryPageScaffold(
        titleRes = R.string.cache_management_title,
        onBack = onBack,
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "cache_usage") {
            CacheManagementSection(
                title = stringResource(R.string.cache_management_usage),
            ) {
                CacheUsageCard(
                    usage = usage,
                    loading = state.loading,
                    cleaning = state.cleaning,
                    enabled = state.fileActionsEnabled,
                    compactUi = compactUi,
                    onClear = onClear,
                )
            }
        }
        item(key = "retention") {
            Column(modifier = Modifier.padding(top = spacing.sm)) {
                RetentionCard(
                    retentionDays = state.retentionDays ?: DiagnosticPackageCache.DEFAULT_RETENTION_DAYS,
                    enabled = state.retentionDays != null,
                    onRetentionDaysChanged = onRetentionDaysChanged,
                )
            }
        }
        item(key = "diagnostic_packages") {
            CacheManagementSection(stringResource(R.string.cache_management_packages)) {
                if (state.loading) return@CacheManagementSection
                val status = when {
                    state.loadFailed -> R.string.cache_management_load_failed
                    entries.isEmpty() -> R.string.cache_management_empty
                    else -> null
                }
                if (status != null) {
                    Text(
                        stringResource(status),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    groups.forEach { group ->
                        DiagnosticPackageGroupRow(
                            group = group,
                            label = appLabels[group.packageName] ?: group.packageName,
                            onClick = { selectedPackageName = group.packageName },
                        )
                    }
                }
            }
        }
    }

    // A hidden modal sheet retains its dialog window until it leaves composition.
    selectedGroup?.let { group ->
        val context = LocalContext.current
        val configuration = LocalConfiguration.current
        val locale = configuration.locales[0]
        val dateFormatter = remember(context, configuration) {
            val pattern = DateFormat.getDateFormatOrder(context).joinToString("/") { field ->
                when (field) {
                    'y' -> "yyyy"
                    'M' -> "MM"
                    'd' -> "dd"
                    else -> field.toString()
                }
            }
            SimpleDateFormat(pattern, locale)
        }
        EditorBottomSheet(
            visible = true,
            onDismissRequest = { selectedPackageName = null },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = spacing.md,
                    end = spacing.md,
                    bottom = spacing.md,
                ),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                item {
                    Text(
                        appLabels[group.packageName] ?: group.packageName,
                        modifier = Modifier.fillMaxWidth().semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                items(group.entries, key = { it.file.name }) { entry ->
                    PackageRow(
                        entry = entry,
                        dateFormatter = dateFormatter,
                        locale = locale,
                        enabled = state.fileActionsEnabled,
                        onSave = { onSave(entry) },
                        onShare = { onShare(entry) },
                        onDelete = { onDelete(entry) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CacheManagementSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        PageSectionLabel(title)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            content = content,
        )
    }
}

@Composable
private fun CacheUsageCard(
    usage: String,
    loading: Boolean,
    cleaning: Boolean,
    enabled: Boolean,
    compactUi: Boolean,
    onClear: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val unitStyle = MaterialTheme.typography.titleMedium.toSpanStyle()
    val metric = remember(usage, unitStyle) {
        buildAnnotatedString {
            append(usage.substringBeforeLast(' '))
            if (' ' in usage) {
                append(' ')
                withStyle(unitStyle) { append(usage.substringAfterLast(' ')) }
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = spacing.md,
                vertical = if (compactUi) spacing.sm else spacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    loading -> Text(
                        stringResource(R.string.cache_management_loading),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    usage.isBlank() -> Text(
                        stringResource(R.string.cache_management_usage_unavailable),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    else -> Text(
                        metric,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    enabled = enabled,
                    onClick = onClear,
                    modifier = Modifier.defaultMinSize(minHeight = ButtonDefaults.ExtraSmallContainerHeight),
                    contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.xs),
                ) {
                    Text(
                        stringResource(
                            if (cleaning) R.string.settings_clear_cache_cleaning else R.string.cache_management_clear,
                        ),
                    )
                }
            }
            Text(
                stringResource(R.string.cache_management_usage_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val cacheRetentionOptions = listOf(
    3 to R.string.cache_management_days_3,
    7 to R.string.cache_management_days_7,
    30 to R.string.cache_management_days_30,
    DiagnosticPackageCache.FOREVER to R.string.cache_management_days_forever,
)

@Composable
private fun RetentionCard(
    retentionDays: Int,
    enabled: Boolean,
    onRetentionDaysChanged: (Int) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val options = cacheRetentionOptions.map { (days, labelRes) ->
        ChoiceOption(days.toString(), stringResource(labelRes))
    }
    val selected = retentionDays.toString()
    val label = options.firstOrNull { it.value == selected }?.label
        ?: stringResource(R.string.cache_management_days_7)

    ChoiceMenu(
        expanded = expanded && enabled,
        options = options,
        selected = selected,
        onDismiss = { expanded = false },
        onSelected = { value ->
            expanded = false
            onRetentionDaysChanged(value.toInt())
        },
    ) {
        SettingsChoiceRow(
            iconRes = R.drawable.ic_history_24,
            title = R.string.cache_management_retention,
            value = label,
            enabled = enabled,
            index = 0,
            total = 1,
            supportingText = R.string.cache_management_retention_hint,
            onClick = { expanded = true },
        )
    }
}

@Composable
private fun DiagnosticPackageGroupRow(
    group: DiagnosticPackageGroup,
    label: String,
    onClick: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val size = remember(group.totalSizeBytes) { formatBytesForUi(group.totalSizeBytes) }
    val iconSize = 32.dp
    val iconSizePx = with(LocalDensity.current) { iconSize.roundToPx() }
    val icon = rememberInstalledAppIconBitmap(group.packageName, initialIcon = null, sizePx = iconSizePx)

    SegmentedListItem(
        onClick = rememberClickAction(onClick),
        enabled = true,
        shapes = dpisSegmentedShapes(index = 0, count = 1),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                )
            } else {
                Icon(
                    painterResource(R.drawable.ic_apps_24),
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        content = {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    size,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    painterResource(R.drawable.ic_chevron_right_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun PackageRow(
    entry: DiagnosticPackageCache.Entry,
    dateFormatter: SimpleDateFormat,
    locale: Locale,
    enabled: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val size = remember(entry.sizeBytes, locale) { formatBytesForUi(entry.sizeBytes, locale) }
    val recordingDetails = remember(entry.recordingDate, entry.durationSeconds, dateFormatter) {
        val date = entry.recordingDate?.let { dateFormatter.format(Date(it)) }
        val duration = entry.durationSeconds?.let(::formatCachedRecordingDuration)
        if (date != null && duration != null) "$date · $duration" else date ?: duration ?: "—"
    }
    val actionSize = Modifier.defaultMinSize(minHeight = ButtonDefaults.ExtraSmallContainerHeight)
    val actionShape = ButtonDefaults.shape
    val actionPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.xs)
    val deleteColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
    )
    val saveClick = rememberClickAction(onSave)
    val shareClick = rememberClickAction(onShare)
    val deleteClick = rememberClickAction(onDelete)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceBright,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = entry.file.name,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Text(
                    text = recordingDetails,
                    modifier = Modifier.weight(1f).alignByBaseline(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = size,
                    modifier = Modifier.alignByBaseline(),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.End,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Button(
                    enabled = enabled,
                    onClick = deleteClick,
                    modifier = actionSize.width(48.dp),
                    shape = actionShape,
                    colors = deleteColors,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_delete_24),
                        contentDescription = stringResource(R.string.cache_management_delete),
                    )
                }
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        enabled = enabled,
                        onClick = saveClick,
                        modifier = actionSize,
                        shape = actionShape,
                        contentPadding = actionPadding,
                    ) {
                        Text(stringResource(R.string.cache_management_save))
                    }
                    FilledTonalButton(
                        enabled = enabled,
                        onClick = shareClick,
                        modifier = actionSize,
                        shape = actionShape,
                        contentPadding = actionPadding,
                    ) {
                        Text(stringResource(R.string.cache_management_share))
                    }
                }
            }
        }
    }
}

private fun formatBytesForUi(bytes: Long, locale: Locale = Locale.US): String = when {
    bytes < 1024 * 1024 -> String.format(locale, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(locale, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(locale, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
}

internal fun formatCachedRecordingDuration(durationSeconds: Long): String {
    val seconds = durationSeconds.coerceAtLeast(0L)
    return when {
        seconds < 60L -> "${seconds}s"
        seconds < 3_600L -> "${seconds / 60L}m"
        else -> "${seconds / 3_600L}h"
    }
}
