package io.github.kwensiu.dpis.applist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs
import kotlin.math.roundToInt

private val ThumbHeight = 36.dp
private val ThumbTouchWidth = 24.dp

@Composable
internal fun AppCatalogScrollbar(
    listState: LazyListState,
    itemCount: Int,
    onIconLoadingDeferredChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (itemCount <= 0) return

    val density = LocalDensity.current
    val thumbHeightPx = with(density) { ThumbHeight.roundToPx() }
    val minRowHeightPx = with(density) { AppCatalogRowMinHeight.toPx() }
    val slowDragThresholdPx = with(density) { 1.dp.toPx() }
    val onIconLoadingDeferred by rememberUpdatedState(onIconLoadingDeferredChanged)
    var trackHeightPx by remember { mutableIntStateOf(0) }
    val thumbRangePx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0).toFloat()
    var pressed by remember(listState) { mutableStateOf(false) }
    var dragThumbTopPx by remember(listState) { mutableFloatStateOf(0f) }
    val hasScrollableContent = remember(listState) {
        derivedStateOf { listState.canScrollBackward || listState.canScrollForward }
    }
    val fractions = remember(listState, itemCount) { Channel<Float>(Channel.CONFLATED) }

    LaunchedEffect(fractions, minRowHeightPx) {
        for (firstFraction in fractions) {
            // Resolve the latest drag position against one measured list layout per frame.
            withFrameNanos { }
            val fraction = fractions.tryReceive().getOrNull() ?: firstFraction
            when (fraction) {
                0f -> {
                    if (listState.canScrollBackward) listState.requestScrollToItem(0)
                }
                1f -> listState.scrollToEnd(itemCount - 1)
                else -> {
                    val layout = listState.layoutInfo
                    val rowHeight = layout.averageRowHeight(minRowHeightPx)
                    val scrollPx = fraction * layout.estimatedScrollRange(rowHeight)
                    val index = (scrollPx / rowHeight).toInt().coerceAtMost(itemCount - 1)
                    val offset = (scrollPx - index * rowHeight).roundToInt().coerceAtLeast(0)
                    if (index != listState.firstVisibleItemIndex ||
                        offset != listState.firstVisibleItemScrollOffset
                    ) {
                        listState.requestScrollToItem(index, offset)
                    }
                }
            }
        }
    }

    Box(modifier.fillMaxHeight().width(ThumbTouchWidth).onSizeChanged { trackHeightPx = it.height }) {
        if (thumbRangePx > 0f && hasScrollableContent.value) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset {
                        val top = if (pressed) dragThumbTopPx
                        else listState.thumbTop(thumbRangePx, minRowHeightPx)
                        IntOffset(0, top.roundToInt())
                    }
                    .width(ThumbTouchWidth)
                    .height(ThumbHeight)
                    .pointerInput(fractions, thumbRangePx, minRowHeightPx, slowDragThresholdPx) {
                        var iconsDeferred = false
                        fun deferIcons(defer: Boolean) {
                            if (iconsDeferred != defer) {
                                iconsDeferred = defer
                                onIconLoadingDeferred(defer)
                            }
                        }
                        fun finishDrag() {
                            pressed = false
                            deferIcons(false)
                        }
                        fun moveThumbBy(deltaY: Float) {
                            val top = (dragThumbTopPx + deltaY).coerceIn(0f, thumbRangePx)
                            if (top != dragThumbTopPx) {
                                dragThumbTopPx = top
                                fractions.trySend(top / thumbRangePx)
                            }
                        }

                        try {
                            detectDragGestures(
                                orientationLock = Orientation.Vertical,
                                onDragStart = { down, trigger, overSlop ->
                                    // The first onDrag receives only the motion beyond touch slop.
                                    val slop = trigger.position.y - down.position.y - overSlop.y
                                    dragThumbTopPx = listState.thumbTop(thumbRangePx, minRowHeightPx) + slop
                                    pressed = true
                                    deferIcons(true)
                                },
                                onDragEnd = { up ->
                                    // The release can carry a newer position than the last move.
                                    moveThumbBy(up.position.y - up.previousPosition.y)
                                    finishDrag()
                                },
                                onDragCancel = ::finishDrag,
                                onDrag = { _, amount ->
                                    moveThumbBy(amount.y)
                                    deferIcons(abs(amount.y) > slowDragThresholdPx)
                                },
                            )
                        } finally {
                            finishDrag()
                        }
                    },
            ) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .width(if (pressed) 8.dp else 6.dp)
                        .height(ThumbHeight)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)),
                )
            }
        }
    }
}

private fun LazyListState.thumbTop(rangePx: Float, minRowHeightPx: Float): Float {
    if (!canScrollBackward) return 0f
    if (!canScrollForward) return rangePx

    val layout = layoutInfo
    val rowHeight = layout.averageRowHeight(minRowHeightPx)
    val offset = firstVisibleItemIndex * rowHeight + firstVisibleItemScrollOffset
    return (offset / layout.estimatedScrollRange(rowHeight)).coerceIn(0f, 1f) * rangePx
}

private fun LazyListLayoutInfo.averageRowHeight(minimum: Float): Float {
    val rows = visibleItemsInfo
    if (rows.isEmpty()) return minimum
    var height = 0
    for (index in rows.indices) height += rows[index].size
    return (height.toFloat() / rows.size).coerceAtLeast(minimum)
}

private fun LazyListLayoutInfo.estimatedScrollRange(rowHeight: Float): Float =
    (totalItemsCount * rowHeight + beforeContentPadding + afterContentPadding - viewportSize.height)
        .coerceAtLeast(1f)

private suspend fun LazyListState.scrollToEnd(lastIndex: Int) {
    if (!canScrollForward) return
    scrollToItem(lastIndex)
    if (!canScrollForward) return

    // A short viewport can still scroll after aligning the last row to the start.
    val layout = layoutInfo
    val lastRow = layout.visibleItemsInfo.last()
    val offset = lastRow.size + layout.afterContentPadding - layout.viewportEndOffset
    if (offset > 0) scrollToItem(lastIndex, offset)
}
