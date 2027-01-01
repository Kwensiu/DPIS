package io.github.kwensiu.dpis.settings.ui

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonGroupScope
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache.Entry
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageGroup
import io.github.kwensiu.dpis.diagnostics.recordingsByDay
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.editor.EditorBottomSheet
import io.github.kwensiu.dpis.ui.workspace.dpisSegmentedShapes
import io.github.kwensiu.dpis.ui.workspace.rememberSegmentedPressedShape
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun CachedRecordingSheet(
    group: DiagnosticPackageGroup,
    label: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (Entry) -> Unit,
    onShare: (Entry) -> Unit,
    onDelete: (Entry) -> Unit,
) {
    val spacing = LocalSpacing.current
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val dateFormat = remember(context, locale) {
        val pattern = DateFormat.getDateFormatOrder(context).joinToString("/") { field ->
            when (field) {
                'y' -> "yyyy"
                'M' -> "MM"
                else -> "dd"
            }
        }
        DateTimeFormatter.ofPattern(pattern, locale)
    }
    val timeFormat = remember(locale) { DateTimeFormatter.ofPattern("HH:mm:ss", locale) }
    var bySize by rememberSaveable(group.packageName) { mutableStateOf(false) }
    var expandedFile by rememberSaveable(group.packageName) { mutableStateOf<String?>(null) }
    val sections: Map<LocalDate?, List<Entry>> = remember(group, bySize, zone) {
        if (bySize) mapOf(null to group.entries) else group.recordingsByDay(zone)
    }

    EditorBottomSheet(visible = true, onDismissRequest = onDismiss) {
        key(bySize) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = spacing.md,
                    end = spacing.md,
                    bottom = spacing.md,
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                item {
                    RecordingHeader(group, label, locale, bySize, onSort = { bySize = !bySize })
                }
                sections.forEach { (day, entries) ->
                    if (!bySize) {
                        item {
                            RecordingDayLabel(day, today, dateFormat)
                        }
                    }
                    itemsIndexed(entries, key = { _, entry -> entry.file.name }) { index, entry ->
                        val recorded = entry.recordingDate?.let { Instant.ofEpochMilli(it).atZone(zone) }
                        val details = listOfNotNull(
                            entry.durationSeconds?.let(::formatCachedRecordingDuration),
                            formatBytesForUi(entry.sizeBytes, locale),
                        ).joinToString(" · ")
                        val expanded = expandedFile == entry.file.name
                        RecordingRow(
                            entry = entry,
                            time = recorded?.format(timeFormat),
                            date = if (bySize) recorded?.format(dateFormat) else null,
                            details = details,
                            index = index,
                            count = entries.size,
                            expanded = expanded,
                            onToggle = { expandedFile = if (expanded) null else entry.file.name },
                        ) {
                            RecordingActions(
                                enabled = enabled,
                                onSave = { onSave(entry) },
                                onShare = { onShare(entry) },
                                onDelete = { onDelete(entry) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingHeader(
    group: DiagnosticPackageGroup,
    label: String,
    locale: Locale,
    bySize: Boolean,
    onSort: () -> Unit,
) {
    val spacing = LocalSpacing.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = spacing.sm, bottom = spacing.sm)) {
        val compact = maxWidth < 280.dp
        val sortLabel = stringResource(if (bySize) R.string.cache_management_by_size else R.string.cache_management_by_time)
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compact) CachedAppIcon(group.packageName, 44.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pluralStringResource(
                        R.plurals.cache_management_package_summary,
                        group.entries.size,
                        group.entries.size,
                        formatBytesForUi(group.totalSizeBytes, locale),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = rememberClickAction(onSort)) {
                Icon(
                    painterResource(R.drawable.ic_sort_24),
                    contentDescription = if (compact) sortLabel else null,
                    modifier = Modifier.size(18.dp),
                )
                if (!compact) Text(sortLabel, modifier = Modifier.padding(start = spacing.xs))
            }
        }
    }
}

@Composable
private fun RecordingDayLabel(day: LocalDate?, today: LocalDate, dateFormat: DateTimeFormatter) {
    val spacing = LocalSpacing.current
    val label = when (day) {
        null -> stringResource(R.string.cache_management_unknown_time)
        today -> stringResource(R.string.cache_management_today)
        today.minusDays(1) -> stringResource(R.string.cache_management_yesterday)
        else -> null
    }
    FlowRow(
        modifier = Modifier
            .padding(start = spacing.sm, top = spacing.sm, bottom = spacing.xs)
            .semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        if (day != null) {
            Text(
                day.format(dateFormat),
                style = MaterialTheme.typography.labelLarge,
                color = if (label == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecordingRow(
    entry: Entry,
    time: String?,
    date: String?,
    details: String,
    index: Int,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val spacing = LocalSpacing.current
    val interaction = remember { MutableInteractionSource() }
    val toggleLabel = stringResource(
        if (expanded) R.string.cache_management_hide_filename else R.string.cache_management_show_filename,
    )
    Surface(
        onClick = rememberClickAction(onToggle),
        modifier = Modifier.fillMaxWidth().semantics { onClick(label = toggleLabel, action = null) },
        interactionSource = interaction,
        shape = rememberSegmentedPressedShape(dpisSegmentedShapes(index, count), interaction),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(Modifier.padding(horizontal = spacing.lg, vertical = spacing.md)) {
            FlowRow(
                // Match the inset inside the ZIP drawable on the opposite edge.
                modifier = Modifier.fillMaxWidth().padding(end = spacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                RecordingInfo(entry, time, date, details, expanded)
                actions()
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    entry.file.name,
                    modifier = Modifier.padding(top = spacing.sm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RecordingInfo(
    entry: Entry,
    time: String?,
    date: String?,
    details: String,
    expanded: Boolean,
) {
    val spacing = LocalSpacing.current
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_zip_36),
            contentDescription = null,
            modifier = Modifier.size(36.dp),
            tint = colors.primary,
        )
        Column {
            if (date != null) {
                Text(date, style = typography.labelMedium, color = colors.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    time ?: entry.file.name,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    style = typography.titleMedium,
                    fontSize = if (time != null) 20.sp else typography.titleMedium.fontSize,
                    fontWeight = if (time != null) FontWeight.Bold else FontWeight.SemiBold,
                )
                Icon(
                    painterResource(R.drawable.ic_chevron_right_24),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(if (expanded) -90f else 90f),
                    tint = colors.onSurfaceVariant,
                )
            }
            Text(details, style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecordingActions(
    enabled: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val leadingShape = ButtonGroupDefaults.connectedLeadingButtonShape
    val trailingShape = ButtonGroupDefaults.connectedTrailingButtonShape
    ButtonGroup(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it, enabled = enabled) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        recordingAction(
            R.drawable.ic_delete_24, R.string.cache_management_delete, enabled, onDelete,
            shape = leadingShape,
            iconColor = colors.error,
        )
        recordingAction(
            R.drawable.ic_save_24, R.string.cache_management_save, enabled, onSave,
            shape = ShapeDefaults.Small,
            iconColor = colors.onSurfaceVariant,
        )
        recordingAction(
            R.drawable.ic_share_24, R.string.cache_management_share, enabled, onShare,
            shape = trailingShape,
            iconColor = colors.secondary,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private fun ButtonGroupScope.recordingAction(
    @DrawableRes icon: Int,
    @StringRes description: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    shape: Shape,
    iconColor: Color,
) {
    customItem(
        buttonGroupContent = {
            val label = stringResource(description)
            val interaction = remember { MutableInteractionSource() }
            // ButtonGroup reads animateWidth from its direct child. TooltipBox modifies an inner anchor.
            Box(Modifier.animateWidth(interaction).width(40.dp)) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                    tooltip = { PlainTooltip { Text(label) } },
                    state = rememberTooltipState(),
                ) {
                    FilledTonalIconButton(
                        modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().height(36.dp),
                        enabled = enabled,
                        onClick = rememberClickAction(onClick),
                        shapes = IconButtonDefaults.shapes(shape = shape),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = iconColor,
                        ),
                        interactionSource = interaction,
                    ) {
                        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(20.dp))
                    }
                }
            }
        },
        menuContent = { menu ->
            DropdownMenuItem(
                text = { Text(stringResource(description)) },
                leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
                enabled = enabled,
                onClick = rememberClickAction {
                    menu.dismiss()
                    onClick()
                },
            )
        },
    )
}
