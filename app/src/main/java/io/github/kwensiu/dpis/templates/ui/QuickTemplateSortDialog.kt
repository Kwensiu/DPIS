package io.github.kwensiu.dpis.templates.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem
import io.github.kwensiu.dpis.ui.editor.FeedbackButton
import io.github.kwensiu.dpis.ui.design.ReorderableDragFeedback
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.dialog.DialogColumn
import io.github.kwensiu.dpis.ui.dialog.DialogTitle
import io.github.kwensiu.dpis.ui.dialog.ModalDialog
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Compose-owned sort dialog for phone, tablet, and Wear template workspaces. */
@Composable
internal fun QuickTemplateSortDialog(
    items: List<QuickTemplateSortItem>,
    onOrderChanged: (List<String>) -> Boolean,
    onDismiss: () -> Unit,
) {
    ModalDialog(onDismissRequest = onDismiss) {
        QuickTemplateSortContent(
            initialItems = items,
            onOrderChanged = onOrderChanged,
            onDone = onDismiss,
        )
    }
}

/** Immutable template row passed through the presentation snapshot while sorting is open. */
data class QuickTemplateSortItem(val id: String, val name: String)

@Composable
internal fun QuickTemplateSortContent(
    initialItems: List<QuickTemplateSortItem>,
    onOrderChanged: (List<String>) -> Boolean,
    onDone: () -> Unit
) {
    val orderedItems = remember(initialItems) { mutableStateListOf(*initialItems.toTypedArray()) }
    val done = rememberClickAction(onDone)
    DialogColumn(
        title = { DialogTitle(stringResource(R.string.quick_template_sort_title)) },
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(
                    8.dp
                )
            ) {
                FeedbackButton(
                    onClick = done,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
                ) {
                    Text(stringResource(R.string.quick_template_sort_done))
                }
            }
        }
    ) {
        val lazyListState = rememberLazyListState()
        val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
            val fromIndex = orderedItems.indexOfFirst { it.id == from.key }
            val toIndex = orderedItems.indexOfFirst { it.id == to.key }
            if (fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex) {
                val moved = orderedItems.removeAt(fromIndex)
                orderedItems.add(toIndex, moved)
                if (!onOrderChanged(orderedItems.map(QuickTemplateSortItem::id))) {
                    orderedItems.removeAt(toIndex)
                    orderedItems.add(fromIndex, moved)
                }
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
            state = lazyListState,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(orderedItems, key = QuickTemplateSortItem::id) { item ->
                ReorderableItem(reorderableState, key = item.id) { isDragging ->
                    QuickTemplateSortRow(item, isDragging, with(this) { Modifier.longPressDraggableHandle() })
                }
            }
        }
    }
}

@Composable
private fun QuickTemplateSortRow(
    item: QuickTemplateSortItem,
    isDragging: Boolean,
    dragHandleModifier: Modifier = Modifier,
) {
    ReorderableDragFeedback(isDragging)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .shadow(if (isDragging) 12.dp else 0.dp, RoundedCornerShape(8.dp)),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_drag_indicator_24),
                contentDescription = stringResource(R.string.quick_template_sort_drag_handle),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = dragHandleModifier
            )
            Text(
                text = item.name,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun QuickTemplateSortContentPreview() {
    ComposeDesignSystem(darkTheme = false, dynamicColor = false) {
        QuickTemplateSortContent(
            initialItems = listOf(
                QuickTemplateSortItem("one", "Reading"),
                QuickTemplateSortItem("two", "Compact UI")
            ),
            onOrderChanged = { true },
            onDone = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun QuickTemplateSortContentDarkPreview() {
    ComposeDesignSystem(darkTheme = true, dynamicColor = false) {
        QuickTemplateSortContent(
            initialItems = listOf(
                QuickTemplateSortItem("one", "Reading"),
                QuickTemplateSortItem("two", "Compact UI")
            ),
            onOrderChanged = { true },
            onDone = {}
        )
    }
}
