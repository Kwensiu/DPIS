package io.github.kwensiu.dpis.applist

import java.util.Collections

/** App rows and page sections prepared together by the catalog loader. */
class AppListLoadResult private constructor(
    @JvmField val apps: List<AppListItem>,
    private val query: String,
    private val filterState: AppListFilterState,
    private val visibleSections: Map<AppListPage, List<AppListItem>>,
) {
    fun visibleSectionsFor(
        query: String,
        filterState: AppListFilterState,
    ): Map<AppListPage, List<AppListItem>>? =
        visibleSections.takeIf { this.query == query.trim() && this.filterState === filterState }

    companion object {
        fun from(
            apps: List<AppListItem>,
            query: String,
            filterState: AppListFilterState,
        ): AppListLoadResult {
            val snapshot = Collections.unmodifiableList(ArrayList(apps))
            val normalizedQuery = query.trim()
            return AppListLoadResult(
                snapshot,
                normalizedQuery,
                filterState,
                AppListVisibleSections.buildPages(snapshot, normalizedQuery, filterState),
            )
        }
    }
}
