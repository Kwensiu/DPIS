package io.github.kwensiu.dpis.applist.ui

import android.os.Build
import android.os.Trace
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.applist.AppListFilterState
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.applist.AppListPage
import io.github.kwensiu.dpis.applist.AppListSelectionController
import io.github.kwensiu.dpis.applist.markAppListTrace
import io.github.kwensiu.dpis.applist.traceAppList
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.editor.EdgeOcclusionFadeTokens
import io.github.kwensiu.dpis.ui.editor.clearTextInputFocusOnPointerDown
import io.github.kwensiu.dpis.ui.workspace.PageChromeTokens
import io.github.kwensiu.dpis.ui.workspace.WorkspaceSearchCard
import kotlin.math.abs

internal val AppCatalogTabHeight = 48.dp
private val AppCatalogInset = 12.dp

@Composable
internal fun AppCatalogScreen(
    state: AppListPresentation.State,
    topSafePadding: Dp,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val page = state.selectedPage
    val actions = state.actions
    val selection = state.selection
    val selectionActions = actions as? AppListPresentation.SelectionActions
    val allAppsList = rememberCatalogPosition(state.allAppsScrollPosition, AppListPage.ALL_APPS, actions)
    val configuredList = rememberCatalogPosition(
        state.configuredAppsScrollPosition,
        AppListPage.CONFIGURED_APPS,
        actions,
    )
    val listState = if (page == AppListPage.ALL_APPS) allAppsList else configuredList
    val inputFocusManager = LocalFocusManager.current
    var showFilters by remember { mutableStateOf(false) }
    val changePage: (AppListPage) -> Unit = { destination ->
        inputFocusManager.clearFocus()
        actions.changePage(destination)
    }
    LaunchedEffect(state.restoreScopePromptShouldConsume, actions) {
        if (state.restoreScopePromptShouldConsume) actions.dismissRestoreScopePrompt()
    }
    Column(modifier.padding(top = topSafePadding)) {
        WorkspaceSearchCard(
            query = state.query,
            onQueryChanged = actions::changeQuery,
            trailingAction = {
                IconButton(onClick = rememberClickAction {
                    inputFocusManager.clearFocus()
                    showFilters = true
                }) {
                    Icon(painterResource(R.drawable.ic_tune_24), stringResource(R.string.filter_button))
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = PageChromeTokens.SearchVerticalPadding)
                .height(PageChromeTokens.SearchCardHeight),
        )
        if (selection.active && selectionActions != null) {
            AppCatalogSelectionBar(state, selectionActions)
        } else {
            AppCatalogTabs(page, changePage)
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .catalogPageSwipe(page, enabled = !selection.active, onChangePage = changePage),
        ) {
            key(page) {
                PullToRefreshBox(
                    isRefreshing = state.isRefreshing(page),
                    onRefresh = { actions.refresh(page) },
                    modifier = Modifier.fillMaxSize().clearTextInputFocusOnPointerDown(inputFocusManager),
                ) {
                    val items = state.itemsFor(page)
                    if (items.isEmpty()) {
                        val canReset = state.query.isNotBlank() || !state.filterState.isDefaultSelection()
                        AppCatalogNotice(
                            refreshing = state.isRefreshing(page),
                            resetFilters = if (canReset) ({
                                actions.changeQuery("")
                                actions.changeFilters(AppListFilterState.defaultState())
                            }) else null,
                        )
                    } else {
                        AppCatalogList(
                            entries = items,
                            listState = listState,
                            bottomPadding = bottomPadding,
                            systemScopeSelected = state.systemScopeSelected,
                            selection = selection,
                            onOpen = actions::openApp,
                            onToggle = { item -> selectionActions?.toggleSelection(page, item) },
                            onBeginSelection = selectionActions?.let { commands ->
                                { item -> commands.beginSelection(page, item) }
                            },
                        )
                    }
                }
                RestoreScopePrompt(
                    visible = page == AppListPage.CONFIGURED_APPS && state.restoreScopePromptVisible,
                    actions = actions,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = bottomPadding + 16.dp),
                )
            }
        }
    }
    if (showFilters) {
        AppFilterSheet(
            filterState = state.filterState,
            onFilterChanged = actions::changeFilters,
            onDismissRequest = { showFilters = false },
        )
    }
}

@Composable
private fun AppCatalogTabs(page: AppListPage, changePage: (AppListPage) -> Unit) {
    PrimaryTabRow(
        modifier = Modifier.height(AppCatalogTabHeight),
        selectedTabIndex = page.position(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        AppListPage.entries.forEach { entry ->
            Tab(
                selected = page == entry,
                onClick = rememberClickAction { if (page != entry) changePage(entry) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = { Text(stringResource(entry.titleRes())) },
            )
        }
    }
}

/** A horizontal gesture changes destinations; it never mounts a second catalogue during a drag. */
@Composable
private fun Modifier.catalogPageSwipe(
    page: AppListPage,
    enabled: Boolean,
    onChangePage: (AppListPage) -> Unit,
): Modifier {
    if (!enabled) return this
    val latestChangePage by rememberUpdatedState(onChangePage)
    val direction = LocalLayoutDirection.current
    return pointerInput(page, direction) {
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onHorizontalDrag = { _, delta -> distance += delta },
            onDragEnd = {
                if (abs(distance) >= 48.dp.toPx()) {
                    val forward = (distance < 0f) == (direction == LayoutDirection.Ltr)
                    val target = page.position() + if (forward) 1 else -1
                    AppListPage.entries.getOrNull(target)?.let(latestChangePage)
                }
            },
        )
    }
}

@Composable
private fun rememberCatalogPosition(
    position: AppListPresentation.ScrollPosition,
    page: AppListPage,
    actions: AppListPresentation.Actions,
): LazyListState {
    val state = rememberLazyListState(position.index, position.scrollOffset)
    val latestActions by rememberUpdatedState(actions)
    // Mirror into the Activity's session store for its existing recreation/lifecycle path without
    // making visible index/offset composition inputs for either the tabs or the workspace shell.
    LaunchedEffect(state, page) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> latestActions.updateScrollPosition(page, index, offset) }
    }
    return state
}

@Composable
private fun AppCatalogNotice(refreshing: Boolean, resetFilters: (() -> Unit)?) {
    // This area is still scrollable for the pull-to-refresh nested scroll connection. It does not
    // attach the saved catalogue state to an empty list and discard the position on a cold load.
    Box(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 72.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(
                    if (refreshing) R.string.quick_template_targets_loading else R.string.quick_template_targets_empty,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!refreshing && resetFilters != null) {
                Button(onClick = rememberClickAction(resetFilters)) {
                    Text(stringResource(R.string.reset_filters_button))
                }
            }
        }
    }
}

@Composable
private fun AppCatalogList(
    entries: List<AppListItem>,
    listState: LazyListState,
    bottomPadding: Dp,
    systemScopeSelected: Boolean,
    selection: AppListSelectionController.State,
    onOpen: (AppListItem) -> Unit,
    onToggle: (AppListItem) -> Unit,
    onBeginSelection: ((AppListItem) -> Unit)?,
) {
    val resources = LocalResources.current
    val labels = remember(resources, LocalConfiguration.current) {
        StatusFormatter.labelsFrom(resources)
    }
    val iconSizePx = with(LocalDensity.current) { AppCatalogIconSize.roundToPx() }
    val deferIcons = remember { mutableStateOf(false) }
    // Keep package-manager and bitmap rasterization off the active scroll frames. The existing
    // scrollbar drag policy uses the same flag; finger and fling scrolling use LazyListState here.
    val loadIcons = remember(listState) {
        { !deferIcons.value && !listState.isScrollInProgress }
    }
    val trace = remember { if (Build.VERSION.SDK_INT >= 29 && Trace.isEnabled()) CatalogFirstFrame() else null }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(trace?.listModifier ?: Modifier),
            contentPadding = PaddingValues(
                start = AppCatalogInset,
                top = AppCatalogInset,
                end = AppCatalogInset,
                bottom = bottomPadding + AppCatalogInset,
            ),
        ) {
            items(entries, key = { it.packageName }, contentType = { CatalogRowType.App }) { item ->
                AppCatalogRow(
                    item = item,
                    labels = labels,
                    systemScopeSelected = systemScopeSelected,
                    selected = item.packageName in selection.packageNames,
                    selecting = selection.active,
                    iconSizePx = iconSizePx,
                    loadIcons = loadIcons,
                    onClick = { if (selection.active) onToggle(item) else onOpen(item) },
                    onLongClick = if (!selection.active && onBeginSelection != null) ({ onBeginSelection(item) }) else null,
                    modifier = trace?.iconModifier ?: Modifier,
                )
            }
        }
        CatalogTopEdge(listState, Modifier.align(Alignment.TopCenter))
        AppCatalogScrollbar(
            listState = listState,
            itemCount = entries.size,
            onIconLoadingDeferredChanged = { deferIcons.value = it },
            modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = bottomPadding),
        )
    }
}

private enum class CatalogRowType { App }

@Composable
private fun CatalogTopEdge(listState: LazyListState, modifier: Modifier) {
    val surface = MaterialTheme.colorScheme.surfaceContainer
    Box(
        modifier.fillMaxWidth().height(EdgeOcclusionFadeTokens.Height).drawWithCache {
            val fade = Brush.verticalGradient(listOf(surface, surface.copy(alpha = 0f)))
            onDrawBehind {
                if (listState.canScrollBackward) drawRect(fade)
            }
        },
    )
}

/** First-row instrumentation exists only during a system trace, not in ordinary scrolling. */
private class CatalogFirstFrame {
    private var measured = false
    private var rowsDrawn = false
    private var iconDrawn = false
    val listModifier = Modifier.layout { measurable, constraints ->
        val placeable = if (measured) {
            measurable.measure(constraints)
        } else {
            measured = true
            traceAppList("DPIS.AppList.firstRowsLayout") {
                measurable.measure(constraints)
            }
        }
        layout(placeable.width, placeable.height) {
            placeable.place(0, 0)
        }
    }.drawWithContent {
        if (rowsDrawn) drawContent() else {
            rowsDrawn = true
            traceAppList("DPIS.AppList.firstRowsDraw") { drawContent() }
        }
    }
    val iconModifier = Modifier.drawWithContent {
        if (iconDrawn) drawContent() else {
            iconDrawn = true
            traceAppList("DPIS.AppList.firstIconDraw") { drawContent() }
        }
    }
}
