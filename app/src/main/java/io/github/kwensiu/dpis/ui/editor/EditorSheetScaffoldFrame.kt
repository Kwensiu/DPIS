package io.github.kwensiu.dpis.ui.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.kwensiu.dpis.ui.design.ComposeMotionTokens
import io.github.kwensiu.dpis.ui.workspace.pageHorizontalSafeInsets

/** BottomSheetScaffold centers the capped sheet, leaving any odd pixel at the end. */
internal fun Density.editorSheetMargins(windowWidthPx: Int, sheetMaxWidth: Dp): PaddingValues {
    val outside = (windowWidthPx - sheetMaxWidth.roundToPx()).coerceAtLeast(0)
    val start = outside / 2
    return PaddingValues(start = start.toDp(), end = (outside - start).toDp())
}

/**
 * Stable interaction frame shared by app and template editor sheets.
 *
 * The feature owners provide only their measured anchors and page content. This frame owns the
 * behavior that must stay identical: modal scrim dismissal, outside-gesture consumption while
 * an input is focused, and sheet swipe gating. IME movement is owned by the Compose root.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun EditorSheetScaffoldFrame(
    scaffoldState: BottomSheetScaffoldState,
    bottomSheetState: SheetState,
    scrimInteractionSource: MutableInteractionSource,
    sheetPeekHeight: Dp,
    sheetViewportHeight: Dp,
    sheetSwipeEnabled: Boolean,
    focusManager: androidx.compose.ui.focus.FocusManager,
    inputFocusBoundary: TextInputFocusBoundary,
    topChrome: @Composable () -> Unit,
    content: @Composable ColumnScope.((Dp) -> Unit, Boolean, () -> Unit) -> Unit,
    overlayContent: @Composable BoxScope.() -> Unit,
    onDismiss: () -> Unit,
    onContentBottomMeasured: (Dp) -> Unit,
    onReturnToMain: () -> Unit,
) {
    val scrimAlpha by animateFloatAsState(
        targetValue = if (bottomSheetState.targetValue == SheetValue.Hidden) 0f else 0.32f,
        animationSpec = tween(durationMillis = ComposeMotionTokens.SHEET_SETTLE_DURATION_MILLIS),
        label = "editor-sheet-scrim",
    )
    Box(
        Modifier
            .fillMaxSize()
            .clearTextInputFocusOutside(focusManager, inputFocusBoundary),
    ) {
        EditorSheetScaffoldContent(
            scaffoldState = scaffoldState,
            bottomSheetState = bottomSheetState,
            scrimInteractionSource = scrimInteractionSource,
            scrimAlpha = scrimAlpha,
            sheetPeekHeight = sheetPeekHeight,
            sheetViewportHeight = sheetViewportHeight,
            sheetSwipeEnabled = sheetSwipeEnabled,
            topChrome = topChrome,
            content = content,
            overlayContent = overlayContent,
            onDismiss = onDismiss,
            onContentBottomMeasured = onContentBottomMeasured,
            onReturnToMain = onReturnToMain,
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun EditorSheetScaffoldContent(
    scaffoldState: BottomSheetScaffoldState,
    bottomSheetState: SheetState,
    scrimInteractionSource: MutableInteractionSource,
    scrimAlpha: Float,
    sheetPeekHeight: Dp,
    sheetViewportHeight: Dp,
    sheetSwipeEnabled: Boolean,
    topChrome: @Composable () -> Unit,
    content: @Composable ColumnScope.((Dp) -> Unit, Boolean, () -> Unit) -> Unit,
    overlayContent: @Composable BoxScope.() -> Unit,
    onDismiss: () -> Unit,
    onContentBottomMeasured: (Dp) -> Unit,
    onReturnToMain: () -> Unit,
) {
    val sheetExpanded = bottomSheetState.currentValue == SheetValue.Expanded &&
            bottomSheetState.targetValue == SheetValue.Expanded

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetMargins = with(LocalDensity.current) {
            editorSheetMargins(constraints.maxWidth, BottomSheetDefaults.SheetMaxWidth)
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = scrimInteractionSource,
                    indication = null,
                    onClick = onDismiss,
                )
        )
        BottomSheetScaffold(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f),
            scaffoldState = scaffoldState,
            containerColor = Color.Transparent,
            sheetSwipeEnabled = sheetSwipeEnabled,
            sheetPeekHeight = sheetPeekHeight,
            sheetContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            sheetContentColor = MaterialTheme.colorScheme.onSurface,
            sheetTonalElevation = 0.dp,
            sheetDragHandle = null,
            sheetContent = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = sheetViewportHeight)
                        .consumeWindowInsets(sheetMargins)
                        .windowInsetsPadding(pageHorizontalSafeInsets())
                ) {
                    Column {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(EditorUiTokens.TopChromeHeight)
                        ) {
                            topChrome()
                        }
                        content(
                            onContentBottomMeasured,
                            sheetExpanded,
                            onReturnToMain,
                        )
                    }
                    overlayContent()
                }
            },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = scrimInteractionSource,
                        indication = null,
                        onClick = onDismiss,
                    )
            )
        }
    }
}
