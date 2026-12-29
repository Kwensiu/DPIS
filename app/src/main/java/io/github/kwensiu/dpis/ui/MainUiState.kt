package io.github.kwensiu.dpis.ui

import io.github.kwensiu.dpis.applist.AppListFilterState
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.applist.AppListLoadResult
import io.github.kwensiu.dpis.applist.AppListPage
import io.github.kwensiu.dpis.applist.AppListVisibleSections
import java.util.Collections
import java.util.EnumSet

class MainUiState private constructor(
    appQuery: String?,
    templateQuery: String?,
    filterState: AppListFilterState?,
    appsSnapshot: List<AppListItem>?,
    refreshingPages: Set<AppListPage>?,
    workspaceMode: WorkspaceMode?,
    visibleSections: Map<AppListPage, List<AppListItem>>? = null,
) {
    enum class WorkspaceMode {
        APP,
        HOME,
        TEMPLATE,
        TOOLS,
        SETTINGS;

        companion object {
            @JvmStatic
            fun fromName(name: String?): WorkspaceMode =
                name?.let { runCatching { valueOf(it) }.getOrNull() } ?: APP
        }
    }

    @JvmField
    val appQuery: String = appQuery ?: ""

    @JvmField
    val templateQuery: String = templateQuery ?: ""

    @JvmField
    val filterState: AppListFilterState = filterState ?: AppListFilterState.defaultState()

    @JvmField
    val workspaceMode: WorkspaceMode = workspaceMode ?: WorkspaceMode.APP

    private val appsSnapshot: List<AppListItem> =
        Collections.unmodifiableList(ArrayList(appsSnapshot ?: emptyList()))

    private val visibleSections: Map<AppListPage, List<AppListItem>> =
        visibleSections ?: AppListVisibleSections.buildPages(
            this.appsSnapshot,
            this.appQuery,
            this.filterState,
        )

    private val refreshingPages: EnumSet<AppListPage> =
        if (refreshingPages.isNullOrEmpty()) {
            EnumSet.noneOf(AppListPage::class.java)
        } else {
            EnumSet.copyOf(refreshingPages)
        }

    fun withQuery(query: String?): MainUiState =
        if (workspaceMode == WorkspaceMode.TEMPLATE) {
            MainUiState(
                appQuery,
                query,
                filterState,
                appsSnapshot,
                refreshingPages,
                workspaceMode,
                visibleSections,
            )
        } else {
            MainUiState(
                query,
                templateQuery,
                filterState,
                appsSnapshot,
                refreshingPages,
                workspaceMode,
            )
        }

    fun withFilterState(filterState: AppListFilterState?): MainUiState =
        MainUiState(
            appQuery,
            templateQuery,
            filterState,
            appsSnapshot,
            refreshingPages,
            workspaceMode,
        )

    fun withApps(appsSnapshot: List<AppListItem>?): MainUiState =
        MainUiState(
            appQuery,
            templateQuery,
            filterState,
            appsSnapshot,
            refreshingPages,
            workspaceMode,
        )

    /** Applies background-prepared sections when their query and filter inputs are still current. */
    internal fun withLoadedApps(loadedResult: AppListLoadResult): MainUiState =
        MainUiState(
            appQuery,
            templateQuery,
            filterState,
            loadedResult.apps,
            refreshingPages,
            workspaceMode,
            loadedResult.visibleSectionsFor(appQuery, filterState),
        )

    fun withDpisEnabled(packageNames: Set<String>?, enabled: Boolean): MainUiState {
        if (packageNames.isNullOrEmpty()) return this
        val updated = appsSnapshot.map { item ->
            if (item.packageName in packageNames) item.withDpisEnabled(enabled) else item
        }
        return withApps(updated)
    }

    fun withWorkspaceMode(workspaceMode: WorkspaceMode?): MainUiState {
        val nextMode = workspaceMode ?: WorkspaceMode.APP
        if (this.workspaceMode == nextMode) return this
        return MainUiState(
            appQuery,
            templateQuery,
            filterState,
            appsSnapshot,
            refreshingPages,
            nextMode,
            visibleSections,
        )
    }

    fun withRefreshingPage(page: AppListPage?, refreshing: Boolean): MainUiState {
        if (page == null) return this
        val next = if (refreshingPages.isEmpty()) {
            EnumSet.noneOf(AppListPage::class.java)
        } else {
            EnumSet.copyOf(refreshingPages)
        }
        if (refreshing) next.add(page) else next.remove(page)
        return MainUiState(
            appQuery,
            templateQuery,
            filterState,
            appsSnapshot,
            next,
            workspaceMode,
            visibleSections,
        )
    }

    fun clearRefreshingPages(): MainUiState {
        if (refreshingPages.isEmpty()) return this
        return MainUiState(
            appQuery,
            templateQuery,
            filterState,
            appsSnapshot,
            emptySet(),
            workspaceMode,
            visibleSections,
        )
    }

    fun appsSnapshot(): List<AppListItem> = ArrayList(appsSnapshot)

    fun visibleItems(page: AppListPage?): List<AppListItem> =
        page?.let(visibleSections::get) ?: emptyList()

    fun isRefreshing(page: AppListPage?): Boolean = page != null && page in refreshingPages

    fun refreshingPages(): Set<AppListPage> =
        if (refreshingPages.isEmpty()) emptySet() else EnumSet.copyOf(refreshingPages)

    fun currentQuery(): String =
        if (workspaceMode == WorkspaceMode.TEMPLATE) templateQuery else appQuery

    companion object {
        @JvmStatic
        fun initial(
            query: String?,
            filterState: AppListFilterState?,
            appsSnapshot: List<AppListItem>?,
            refreshingPages: Set<AppListPage>?,
        ): MainUiState =
            initial(query, filterState, appsSnapshot, refreshingPages, WorkspaceMode.APP)

        @JvmStatic
        fun initial(
            query: String?,
            filterState: AppListFilterState?,
            appsSnapshot: List<AppListItem>?,
            refreshingPages: Set<AppListPage>?,
            workspaceMode: WorkspaceMode?,
        ): MainUiState =
            MainUiState(
                query,
                "",
                filterState,
                appsSnapshot,
                refreshingPages,
                workspaceMode,
            )

        @JvmStatic
        fun initial(
            appQuery: String?,
            templateQuery: String?,
            filterState: AppListFilterState?,
            appsSnapshot: List<AppListItem>?,
            refreshingPages: Set<AppListPage>?,
            workspaceMode: WorkspaceMode?,
        ): MainUiState =
            MainUiState(
                appQuery,
                templateQuery,
                filterState,
                appsSnapshot,
                refreshingPages,
                workspaceMode,
            )
    }
}
