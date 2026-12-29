package io.github.kwensiu.dpis.applist.ui

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.ui.appicon.rememberInstalledAppIconBitmap
import io.github.kwensiu.dpis.ui.design.dpisCombinedClickable

internal val AppCatalogIconSize = 50.dp
internal val AppCatalogRowMinHeight = 72.dp
private val AppCatalogIconShape = RoundedCornerShape(12.dp)
private val AppCatalogSelectionShape = RoundedCornerShape(8.dp)

@Composable
internal fun AppCatalogRow(
    item: AppListItem,
    labels: StatusFormatter.Labels,
    systemScopeSelected: Boolean,
    selected: Boolean,
    selecting: Boolean,
    iconSizePx: Int,
    loadIcons: () -> Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    iconDrawModifier: Modifier = Modifier,
) {
    val statusInput = remember(item) {
        StatusFormatter.StatusInput(
            item.inScope,
            item.scopeKnown,
            item.installed,
            item.viewportTargetSpec,
            item.viewportMode,
            item.fontScalePercent,
            item.fontMode,
            item.typefaceId,
            item.dpisEnabled,
            item.hasAppSpecificConfig(),
            item.wechatDpi,
        )
    }
    val statusText = remember(statusInput, labels) {
        StatusFormatter.formatCompact(labels, statusInput)
    }
    val warn = remember(item, systemScopeSelected) {
        item.scopeKnown && (
            StatusFormatter.shouldWarnViewportEmulation(
                item.viewportTargetSpec, item.viewportMode, systemScopeSelected, item.dpisEnabled,
            ) || StatusFormatter.shouldWarnFontEmulation(
                item.fontScalePercent, item.fontMode, systemScopeSelected, item.dpisEnabled,
            )
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AppCatalogRowMinHeight)
            .padding(vertical = 2.dp)
            .then(
                if (selected) Modifier.background(
                    MaterialTheme.colorScheme.secondaryContainer,
                    AppCatalogSelectionShape,
                ) else Modifier
            )
            .dpisCombinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("app-list-row")
            .semantics { this.selected = selected }
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppCatalogRowIcon(
            packageName = item.packageName,
            initialIcon = item.icon,
            sizePx = iconSizePx,
            loadIcons = loadIcons,
            drawModifier = iconDrawModifier,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = item.label,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.packageName,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (warn) MaterialTheme.colorScheme.error
                else if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selecting) {
            Icon(
                painter = painterResource(
                    if (selected) R.drawable.ic_check_circle_24
                    else R.drawable.ic_radio_button_unchecked_24,
                ),
                contentDescription = stringResource(
                    if (selected) R.string.app_list_selection_selected
                    else R.string.app_list_selection_unselected,
                ),
                tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AppCatalogRowIcon(
    packageName: String,
    initialIcon: Drawable?,
    sizePx: Int,
    loadIcons: () -> Boolean,
    drawModifier: Modifier,
) {
    // Only the icon leaf observes the drag-time loading policy.
    val icon = rememberInstalledAppIconBitmap(
        packageName = packageName,
        initialIcon = initialIcon,
        sizePx = sizePx,
        load = loadIcons(),
    )
    if (icon == null) {
        Box(
            Modifier.size(AppCatalogIconSize)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, AppCatalogIconShape),
        )
    } else {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = Modifier.size(AppCatalogIconSize).clip(AppCatalogIconShape).then(drawModifier),
            contentScale = ContentScale.Fit,
        )
    }
}
