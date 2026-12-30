package io.github.kwensiu.dpis.ui

import io.github.kwensiu.dpis.applist.AppListFilterState

import io.github.kwensiu.dpis.applist.AppListLoadResult
import io.github.kwensiu.dpis.applist.AppListPage

sealed class MainUiAction {
    class QueryChanged(val query: String) : MainUiAction()

    class FilterChanged(val filterState: AppListFilterState) : MainUiAction()

    class RequestAppsLoad(val forceInstalledAppCatalogReload: Boolean) : MainUiAction()

    class AppsLoadFinished(
        val requestId: Int,
        val loadedResult: AppListLoadResult?,
        val settled: Boolean,
    ) : MainUiAction()

    class MarkPageRefreshing(val page: AppListPage) : MainUiAction()

    class DpisEnabledChanged(
        val packageNames: Set<String>,
        val enabled: Boolean,
    ) : MainUiAction()

    class WorkspaceModeChanged(val workspaceMode: MainUiState.WorkspaceMode) : MainUiAction()

    companion object {
        @JvmStatic
        fun queryChanged(query: String): MainUiAction = QueryChanged(query)

        @JvmStatic
        fun filterChanged(filterState: AppListFilterState): MainUiAction = FilterChanged(filterState)

        @JvmStatic
        fun requestAppsLoad(forceInstalledAppCatalogReload: Boolean): MainUiAction =
            RequestAppsLoad(forceInstalledAppCatalogReload)

        @JvmStatic
        fun appsLoadFinished(requestId: Int, loadedResult: AppListLoadResult?): MainUiAction =
            AppsLoadFinished(requestId, loadedResult, true)

        @JvmStatic
        fun appsLoadSnapshot(requestId: Int, loadedResult: AppListLoadResult?): MainUiAction =
            AppsLoadFinished(requestId, loadedResult, false)

        @JvmStatic
        fun markPageRefreshing(page: AppListPage): MainUiAction = MarkPageRefreshing(page)

        @JvmStatic
        fun dpisEnabledChanged(packageNames: Collection<String>, enabled: Boolean): MainUiAction =
            DpisEnabledChanged(packageNames.toSet(), enabled)

        @JvmStatic
        fun workspaceModeChanged(workspaceMode: MainUiState.WorkspaceMode): MainUiAction =
            WorkspaceModeChanged(workspaceMode)
    }
}
