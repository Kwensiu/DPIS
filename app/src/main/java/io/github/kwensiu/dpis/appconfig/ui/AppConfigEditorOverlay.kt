package io.github.kwensiu.dpis.appconfig.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.ui.ConfigEditorDestination
import io.github.kwensiu.dpis.ui.design.ComposeMotionTokens
import io.github.kwensiu.dpis.ui.editor.EditorUiTokens
import io.github.kwensiu.dpis.ui.editor.EditorSheetScaffoldFrame
import io.github.kwensiu.dpis.ui.editor.LocalTextInputFocusBoundary
import io.github.kwensiu.dpis.ui.editor.TextInputFocusBoundary
import io.github.kwensiu.dpis.ui.editor.rememberTextInputFocusBoundary
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Root-level app editor sheet with a stable main peek height and draggable expansion. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppConfigEditorOverlay(
    onDismissRequest: () -> Unit,
    destination: ConfigEditorDestination,
    onReturnToMain: () -> Unit,
    topChrome: @Composable () -> Unit,
    content: @Composable ColumnScope.((Dp) -> Unit, Boolean, () -> Unit) -> Unit,
    overlayContent: @Composable BoxScope.() -> Unit = {}
) {
    @Suppress("DEPRECATION")
    val bottomSheetState = rememberStandardBottomSheetState(
        initialValue = SheetValue.Hidden,
        skipHiddenState = false
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = bottomSheetState)
    val scrimInteractionSource = remember { MutableInteractionSource() }
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val inputFocusBoundary = LocalTextInputFocusBoundary.current ?: rememberTextInputFocusBoundary()
    var advancedAnchor by remember { mutableStateOf<Dp?>(null) }
    var hasOpened by remember { mutableStateOf(false) }
    var hasExpandedOnce by remember { mutableStateOf(false) }
    var dismissalInProgress by remember { mutableStateOf(false) }
    var previousDestination by remember { mutableStateOf(destination) }
    var childPageTransitionActive by remember { mutableStateOf(false) }
    var returnToMainPending by remember { mutableStateOf(false) }
    // BottomSheetScaffold has no modal scrim. Its target changes at the same instant as the
    // standard show/hide animation begins, so use it as the shared visibility timeline.
    fun dismissWithAnimation() {
        if (dismissalInProgress) return
        dismissalInProgress = true
        coroutineScope.launch {
            try {
                bottomSheetState.hide()
            } finally {
                onDismissRequest()
            }
        }
    }

    fun returnToMainCollapsed() {
        if (!destination.isChildPage || returnToMainPending) return
        returnToMainPending = true
        hasExpandedOnce = false
        // MAIN keeps the divider after Save as its retained collapsed anchor.
        onReturnToMain()
    }

    // A downward gesture has the same meaning as dismissing the legacy BottomSheetDialog:
    // terminate the editing session instead of leaving an invisible draft in Compose state.
    LaunchedEffect(bottomSheetState) {
        snapshotFlow { bottomSheetState.currentValue }.collectLatest { value ->
            if (value == SheetValue.Expanded) {
                hasExpandedOnce = true
            }
            if (value != SheetValue.Hidden) {
                hasOpened = true
            } else if (value == SheetValue.Hidden && hasOpened && !dismissalInProgress) {
                dismissalInProgress = true
                onDismissRequest()
            }
        }
    }
    BackHandler(onBack = ::dismissWithAnimation)
    LaunchedEffect(destination) {
        val wasChild = previousDestination.isChildPage
        val isChild = destination.isChildPage
        childPageTransitionActive = wasChild && isChild
        if (isChild) {
            // Re-entering a child page cancels a pending return before its retained MAIN anchor
            // can drive another partial-expand request.
            returnToMainPending = false
        }
        if (wasChild && !isChild) {
            // The return action has already moved the sheet to the retained main anchor.
            hasExpandedOnce = false
        }
        previousDestination = destination
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val statusBarTopInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val minPeekHeight = maxHeight * 0.3f
        val maxPeekHeight = maxHeight * 0.75f
        // The standard sheet's expanded anchor is derived from its measured content height.
        // Keep a small top clearance so expanding advanced settings remains a sheet interaction,
        // rather than turning the editor into a full-screen page under the status bar.
        val sheetViewportHeight = (
            maxHeight - statusBarTopInset - EditorUiTokens.ExpandedTopClearance
        ).coerceAtLeast(maxHeight * 0.75f)
        // The divider after Save is the collapsed edge: primary actions stay visible while
        // advanced actions remain below the sheet until the user expands it.
        val targetPeekHeight = advancedAnchor?.let {
            (it + EditorUiTokens.TopChromeHeight)
                .coerceIn(minPeekHeight, maxPeekHeight)
        } ?: 0.dp
        val measuredPeekHeight by animateDpAsState(
            targetValue = targetPeekHeight,
            // The first measured anchor must be ready before opening; later changes animate.
            animationSpec = when {
                !hasOpened -> snap()
                returnToMainPending -> ComposeMotionTokens.EDITOR_SHEET_RESIZE_SPEC
                childPageTransitionActive -> snap()
                else -> ComposeMotionTokens.EDITOR_SHEET_RESIZE_SPEC
            },
            label = "app-config-sheet-peek-height"
        )
        val sheetMotionInProgress = measuredPeekHeight != targetPeekHeight ||
            returnToMainPending
        val sheetPeekHeight = if (dismissalInProgress) targetPeekHeight else measuredPeekHeight

        CompositionLocalProvider(LocalTextInputFocusBoundary provides inputFocusBoundary) {
            AppConfigSheetScaffold(
                scaffoldState = scaffoldState,
                bottomSheetState = bottomSheetState,
                scrimInteractionSource = scrimInteractionSource,
                measuredPeekHeight = sheetPeekHeight,
                sheetViewportHeight = sheetViewportHeight,
                sheetMotionInProgress = sheetMotionInProgress,
                destination = destination,
                returnToMainPending = returnToMainPending,
                focusManager = focusManager,
                inputFocusBoundary = inputFocusBoundary,
                topChrome = topChrome,
                content = content,
                overlayContent = overlayContent,
                onDismiss = ::dismissWithAnimation,
                onReturnToMainCollapsed = ::returnToMainCollapsed,
                onAdvancedAnchorMeasured = { measuredAnchor ->
                    if (measuredAnchor > 0.dp &&
                        !dismissalInProgress &&
                        (
                            (!returnToMainPending && destination.isChildPage) ||
                                (!destination.isChildPage && !hasExpandedOnce && !returnToMainPending)
                        )
                    ) {
                        advancedAnchor = measuredAnchor
                    }
                },
            )
        }

        LaunchedEffect(
            returnToMainPending,
            measuredPeekHeight,
            targetPeekHeight,
            bottomSheetState.currentValue,
            bottomSheetState.targetValue
        ) {
            if (returnToMainPending &&
                measuredPeekHeight == targetPeekHeight &&
                bottomSheetState.currentValue == SheetValue.Expanded &&
                bottomSheetState.targetValue != SheetValue.PartiallyExpanded) {
                // A partially expanded sheet already has the correct semantic state. Only an
                // actually expanded child page needs an explicit collapse request; calling
                // partialExpand() for every return makes Material rebuild its anchors and briefly
                // expose the full sheet even when the user never expanded it.
                bottomSheetState.partialExpand()
            } else if (returnToMainPending &&
                measuredPeekHeight == targetPeekHeight &&
                bottomSheetState.currentValue == SheetValue.PartiallyExpanded) {
                // Keep MAIN in its return transition until both the retained anchor and the
                // sheet state agree. Clearing this after height alone lets an Expanded sheet
                // briefly reclaim the main content and reveal advanced actions.
                returnToMainPending = false
            }
        }
        LaunchedEffect(
            advancedAnchor,
            measuredPeekHeight,
            targetPeekHeight,
            bottomSheetState.currentValue,
            bottomSheetState.targetValue,
        ) {
            if (advancedAnchor != null &&
                measuredPeekHeight == targetPeekHeight &&
                bottomSheetState.currentValue == SheetValue.Hidden &&
                bottomSheetState.targetValue == SheetValue.Hidden &&
                !dismissalInProgress
            ) {
                bottomSheetState.partialExpand()
            }
        }
    }
}

/**
 * Renders the stable app-editor sheet shell. State transitions stay in [AppConfigEditorOverlay];
 * this boundary only owns the visual stacking order and content measurement contract.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppConfigSheetScaffold(
    scaffoldState: BottomSheetScaffoldState,
    bottomSheetState: SheetState,
    scrimInteractionSource: MutableInteractionSource,
    measuredPeekHeight: Dp,
    sheetViewportHeight: Dp,
    sheetMotionInProgress: Boolean,
    destination: ConfigEditorDestination,
    returnToMainPending: Boolean,
    focusManager: FocusManager,
    inputFocusBoundary: TextInputFocusBoundary,
    topChrome: @Composable () -> Unit,
    content: @Composable ColumnScope.((Dp) -> Unit, Boolean, () -> Unit) -> Unit,
    overlayContent: @Composable BoxScope.() -> Unit,
    onDismiss: () -> Unit,
    onReturnToMainCollapsed: () -> Unit,
    onAdvancedAnchorMeasured: (Dp) -> Unit,
) {
    EditorSheetScaffoldFrame(
        scaffoldState = scaffoldState,
        bottomSheetState = bottomSheetState,
        scrimInteractionSource = scrimInteractionSource,
        sheetPeekHeight = measuredPeekHeight,
        sheetViewportHeight = sheetViewportHeight,
        sheetSwipeEnabled = !sheetMotionInProgress,
        focusManager = focusManager,
        inputFocusBoundary = inputFocusBoundary,
        topChrome = topChrome,
        content = { measureAnchor, expanded, returnFromChild ->
            content(measureAnchor, expanded && !returnToMainPending, returnFromChild)
        },
        overlayContent = overlayContent,
        onDismiss = onDismiss,
        onContentBottomMeasured = onAdvancedAnchorMeasured,
        onReturnToMain = onReturnToMainCollapsed,
    )
}
