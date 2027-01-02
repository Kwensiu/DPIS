package io.github.kwensiu.dpis.settings.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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
import io.github.kwensiu.dpis.ui.workspace.PageSectionLabel
import io.github.kwensiu.dpis.ui.workspace.LazySecondaryPageScaffold
import io.github.kwensiu.dpis.ui.workspace.dpisSegmentedShapes
import io.github.kwensiu.dpis.ui.workspace.segmentedRowColors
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
    val (entries, appLabels, usageBytes) = state.snapshot
    val locale = LocalConfiguration.current.locales[0]
    val usage = remember(usageBytes, locale) {
        usageBytes?.let { formatBytesForUi(it, locale) }.orEmpty()
    }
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

    LazySecondaryPageScaffold(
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
                when {
                    state.loadFailed -> Text(
                        stringResource(R.string.cache_management_load_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    entries.isEmpty() -> EmptyDiagnosticPackagesCard()
                    else -> groups.forEach { group ->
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
        CachedRecordingSheet(
            group = group,
            label = appLabels[group.packageName] ?: group.packageName,
            enabled = state.fileActionsEnabled,
            onDismiss = { selectedPackageName = null },
            onSave = onSave,
            onShare = onShare,
            onDelete = onDelete,
        )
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
private fun EmptyDiagnosticPackagesCard() {
    val spacing = LocalSpacing.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large)
            .padding(spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.cache_management_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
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
    val locale = LocalConfiguration.current.locales[0]
    val size = remember(group.totalSizeBytes, locale) { formatBytesForUi(group.totalSizeBytes, locale) }

    SegmentedListItem(
        onClick = rememberClickAction(onClick),
        enabled = true,
        shapes = dpisSegmentedShapes(index = 0, count = 1),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { CachedAppIcon(group.packageName, 32.dp) },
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
internal fun CachedAppIcon(packageName: String, size: Dp) {
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    val icon = rememberInstalledAppIconBitmap(packageName, initialIcon = null, sizePx = sizePx)
    if (icon != null) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Icon(
            painterResource(R.drawable.ic_apps_24),
            contentDescription = null,
            modifier = Modifier.size(size),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun formatBytesForUi(bytes: Long, locale: Locale): String = when {
    bytes < 1024 -> String.format(locale, "%d B", bytes)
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
