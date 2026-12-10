package com.dpis.module.applist.ui

import com.dpis.module.applist.AppListFilterState
import com.dpis.module.applist.AppListItem
import com.dpis.module.applist.AppListPage
import com.dpis.module.applist.AppListSelectionController
import com.dpis.module.fonts.runtime.FontApplyMode
import com.dpis.module.ui.MainUiState
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppListPresentationTest {
    @Test
    fun createUsesMainUiStateVisiblePageWithoutOwningAnotherQuery() {
        val allOnly = app("All", "com.example.all", false)
        val configured = app("Configured", "com.example.configured", true)
        val mainState = MainUiState.initial(
            "configured",
            AppListFilterState.noAdditionalConstraints(),
            listOf(allOnly, configured),
            emptySet(),
        )
        val actions = Actions()
        val scrollStateStore = AppListScrollStateStore().apply {
            update(AppListPage.ALL_APPS, 8, 12)
            update(AppListPage.CONFIGURED_APPS, 3, 24)
        }

        val state = AppListPresentation.create(
            mainState,
            AppListPage.CONFIGURED_APPS,
            true,
            scrollStateStore,
            actions,
        )

        assertEquals("configured", state.query)
        assertEquals(AppListPage.CONFIGURED_APPS, state.selectedPage)
        assertEquals(1, state.itemsFor(AppListPage.ALL_APPS).size)
        assertEquals(1, state.itemsFor(AppListPage.CONFIGURED_APPS).size)
        assertEquals("com.example.configured", state.itemsFor(AppListPage.ALL_APPS)[0].packageName)
        assertEquals(1, state.visibleItems.size)
        assertEquals("com.example.configured", state.visibleItems[0].packageName)
        assertFalse(state.refreshing)
        assertFalse(state.isRefreshing(AppListPage.ALL_APPS))
        assertFalse(state.isRefreshing(AppListPage.CONFIGURED_APPS))
        assertTrue(state.systemScopeSelected)
        assertEquals(8, state.allAppsScrollPosition.index)
        assertEquals(12, state.allAppsScrollPosition.scrollOffset)
        assertEquals(3, state.configuredAppsScrollPosition.index)
        assertEquals(24, state.configuredAppsScrollPosition.scrollOffset)
        assertSame(actions, state.actions)
    }

    @Test
    fun createCarriesBothIndependentPageListsForHorizontalSwipe() {
        val allOnly = app("All", "com.example.all", false)
        val configured = app("Configured", "com.example.configured", true)
        val mainState = MainUiState.initial(
            "",
            AppListFilterState.noAdditionalConstraints(),
            listOf(allOnly, configured),
            emptySet(),
        )

        val state = AppListPresentation.create(
            mainState,
            AppListPage.ALL_APPS,
            false,
            AppListScrollStateStore(),
            Actions(),
        )

        assertEquals(2, state.itemsFor(AppListPage.ALL_APPS).size)
        assertEquals(1, state.itemsFor(AppListPage.CONFIGURED_APPS).size)
        assertEquals("com.example.configured", state.itemsFor(AppListPage.CONFIGURED_APPS)[0].packageName)
    }

    @Test
    fun createKeepsSelectionWhenQueryHidesTheSelectedPackage() {
        val selected = app("All", "com.example.all", false)
        val matching = app("Configured", "com.example.configured", true)
        val mainState = MainUiState.initial(
            "configured",
            AppListFilterState.noAdditionalConstraints(),
            listOf(selected, matching),
            emptySet(),
        )
        val selection = AppListSelectionController().apply {
            begin(AppListPage.ALL_APPS, selected.packageName)
        }

        val state = AppListPresentation.create(
            mainState,
            AppListPage.ALL_APPS,
            false,
            AppListScrollStateStore(),
            selection,
            Actions(),
            false,
            false,
        )

        assertEquals(1, state.itemsFor(AppListPage.ALL_APPS).size)
        assertTrue(state.selection.active)
        assertEquals(setOf(selected.packageName), state.selection.packageNames)
    }

    @Test
    fun createReconcilesAgainstFullDirectoryWhenQueryHidesSelectedPackage() {
        val selected = app("All", "com.example.all", false)
        val matching = app("Configured", "com.example.configured", true)
        val mainState = MainUiState.initial(
            "configured",
            AppListFilterState.noAdditionalConstraints(),
            listOf(selected, matching),
            emptySet(),
        )
        val selection = AppListSelectionController().apply {
            begin(AppListPage.ALL_APPS, selected.packageName)
        }

        AppListPresentation.create(
            mainState,
            AppListPage.ALL_APPS,
            false,
            AppListScrollStateStore(),
            selection,
            Actions(),
            false,
            false,
        )

        assertEquals(
            setOf(selected.packageName),
            selection.snapshotFor(AppListPage.ALL_APPS).packageNames,
        )
    }

    private fun app(label: String, packageName: String, configured: Boolean) = AppListItem(
        label,
        packageName,
        true,
        true,
        null,
        null,
        ViewportApplyMode.OFF,
        null,
        ViewportTargetSpec.off(),
        null,
        FontApplyMode.OFF,
        null,
        configured,
        null,
        true,
        configured,
        true,
        false,
        false,
        null,
    )

    private class Actions : AppListPresentation.Actions {
        override fun changeQuery(query: String) = Unit
        override fun changePage(page: AppListPage) = Unit
        override fun changeFilters(filterState: AppListFilterState) = Unit
        override fun refresh(page: AppListPage) = Unit
        override fun openApp(item: AppListItem) = Unit
        override fun updateScrollPosition(page: AppListPage, index: Int, scrollOffset: Int) = Unit
        override fun dismissRestoreScopePrompt() = Unit
        override fun requestRestoreScope() = Unit
    }
}
