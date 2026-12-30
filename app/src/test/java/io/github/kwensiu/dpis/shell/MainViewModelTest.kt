package io.github.kwensiu.dpis.shell

import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListFilterState
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.applist.AppListLoadResult
import io.github.kwensiu.dpis.applist.AppListPage
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.ui.ConfigEditorDestination
import io.github.kwensiu.dpis.ui.MainUiAction
import io.github.kwensiu.dpis.ui.MainUiState
import io.github.kwensiu.dpis.ui.MainViewModel
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainViewModelTest {
    @Test
    fun restoredEditorSessionRetainsDraftBaselineAndDestination() {
        val viewModel = MainViewModel(emptyState())
        val draft = editorDraft("com.example.app", "125")
        val savedDraft = editorDraft("com.example.app", "110")

        viewModel.restoreEditingSession(
            "com.example.app",
            draft,
            savedDraft,
            ConfigEditorDestination.HOOK_CHAIN_FONT,
        )

        assertEquals("com.example.app", viewModel.editingPackageName)
        assertSame(draft, viewModel.editingDraft)
        assertSame(savedDraft, viewModel.savedEditingDraft)
        assertEquals(ConfigEditorDestination.HOOK_CHAIN_FONT, viewModel.editingDestination)
    }

    @Test
    fun closingEditorSessionClearsDraftBaselineAndChildDestination() {
        val viewModel = MainViewModel(emptyState())
        val draft = editorDraft("com.example.app", "125")
        viewModel.restoreEditingSession(
            "com.example.app",
            draft,
            null,
            ConfigEditorDestination.HOOK_CHAIN_INTERFACE,
        )
        viewModel.isEditingSaveFeedback = true

        viewModel.clearEditingDraft()
        viewModel.clearEditingPackageName()

        assertNull(viewModel.editingPackageName)
        assertNull(viewModel.editingDraft)
        assertNull(viewModel.savedEditingDraft)
        assertEquals(ConfigEditorDestination.MAIN, viewModel.editingDestination)
        assertFalse(viewModel.isEditingSaveFeedback)
    }

    @Test
    fun remembersLastSavedDraftForSamePackageUntilCatalogRefreshes() {
        val viewModel = MainViewModel(emptyState())
        val saved = editorDraft("com.example.app", "125")
            .withAdvancedConfig(null, null, ViewportApplyMode.SYSTEM, false, false)
        viewModel.restoreEditingSession(
            saved.packageName,
            saved,
            saved,
            ConfigEditorDestination.HOOK_CHAIN_INTERFACE,
        )

        viewModel.clearEditingDraft()

        assertEquals(
            ViewportApplyMode.SYSTEM,
            viewModel.getLastClosedEditingDraft(saved.packageName)?.viewportApplyMode,
        )
        assertNull(viewModel.getLastClosedEditingDraft("com.other.app"))
    }

    @Test
    fun assigningDraftWithoutSessionCreatesAPersistedBaseline() {
        val viewModel = MainViewModel(emptyState())
        val draft = editorDraft("com.example.app", "125")

        viewModel.editingDraft = draft

        assertSame(draft, viewModel.editingDraft)
        assertSame(draft, viewModel.savedEditingDraft)
        assertNull(viewModel.editorSession!!.prefillSnapshot)
    }

    @Test
    fun savedDraftSetterKeepsCurrentDraftAndPrefillLatch() {
        val viewModel = MainViewModel(emptyState())
        val draft = editorDraft("com.example.app", "125")
        val saved = editorDraft("com.example.app", "110")
        val prefill = editorDraft("com.example.app", "87.5")
        viewModel.restoreEditingSession(
            draft.packageName,
            draft,
            saved,
            ConfigEditorDestination.MAIN,
            prefill,
            true,
        )

        viewModel.savedEditingDraft = editorDraft("com.example.app", "100")
        assertEquals("100", viewModel.savedEditingDraft!!.viewportInput)
        assertEquals("125", viewModel.editingDraft!!.viewportInput)
        assertTrue(viewModel.editorSession!!.prefillInvalidated)

        viewModel.savedEditingDraft = null
        assertEquals("125", viewModel.savedEditingDraft!!.viewportInput)
        assertEquals("125", viewModel.editingDraft!!.viewportInput)
    }

    @Test
    fun savedDraftSetterNoOpsWhenThereIsNoSessionOrValue() {
        val viewModel = MainViewModel(emptyState())

        viewModel.savedEditingDraft = null
        assertNull(viewModel.editorSession)

        viewModel.savedEditingDraft = editorDraft("com.example.app", "125")
        assertEquals("125", viewModel.savedEditingDraft!!.viewportInput)
        assertEquals("125", viewModel.editingDraft!!.viewportInput)
        assertNull(viewModel.editorSession!!.prefillSnapshot)
    }

    @Test
    fun restoreEditingSessionClearsWhenDraftIsMissing() {
        val viewModel = MainViewModel(emptyState())
        viewModel.restoreEditingSession(
            "com.example.app",
            editorDraft("com.example.app", "125"),
            null,
            ConfigEditorDestination.TYPEFACE,
        )

        viewModel.restoreEditingSession("com.example.app", null, null, null)

        assertEquals("com.example.app", viewModel.editingPackageName)
        assertNull(viewModel.editorSession)
        assertEquals(ConfigEditorDestination.MAIN, viewModel.editingDestination)
    }

    @Test
    fun closingAPrefillSessionDoesNotRememberAClosedDraft() {
        val viewModel = MainViewModel(emptyState())
        val draft = editorDraft("com.example.app", "125")
        viewModel.restoreEditingSession(
            draft.packageName,
            draft,
            editorDraft("com.example.app", ""),
            ConfigEditorDestination.MAIN,
            draft,
            false,
        )

        viewModel.clearEditingDraft()

        assertNull(viewModel.getLastClosedEditingDraft(draft.packageName))
    }

    @Test
    fun approvedScopeUpdatesOnlyTheMatchingEditorSession() {
        val viewModel = MainViewModel(emptyState())
        val current = editorDraft("com.example.app", "125").withScopeSelected(false)
        val saved = editorDraft("com.example.app", "110").withScopeSelected(false)
        viewModel.restoreEditingSession(current.packageName, current, saved, ConfigEditorDestination.MAIN)

        assertTrue(viewModel.markEditingScopeSelected("com.example.app"))
        assertTrue(viewModel.editingDraft!!.scopeSelected)
        assertTrue(viewModel.savedEditingDraft!!.scopeSelected)
        assertEquals("125", viewModel.editingDraft!!.viewportInput)
        assertFalse(viewModel.markEditingScopeSelected("com.example.other"))
    }

    @Test
    fun requestLoadEmitsStartEffectWithForceReload() {
        val requests = MainViewModel(emptyState()).dispatch(MainUiAction.requestAppsLoad(true))

        assertEquals(1, requests.size)
        assertEquals(1, requests[0].requestId)
        assertTrue(requests[0].forceInstalledAppCatalogReload)
    }

    @Test
    fun restoredSnapshotFirstBackgroundRefreshDoesNotForceCatalogReload() {
        val restoredState = MainUiState.initial(
            "",
            AppListFilterState.defaultState(),
            listOf(app("Restored", "com.example.restored", true, false)),
            emptySet(),
        )
        val requests = MainViewModel(restoredState).dispatch(MainUiAction.requestAppsLoad(false))

        assertEquals(1, requests.size)
        assertFalse(requests[0].forceInstalledAppCatalogReload)
    }

    @Test
    fun queuedLoadEmitsFollowUpEffectAndAppliesLatestResult() {
        val viewModel = MainViewModel(emptyState())
        val firstRequest = viewModel.dispatch(MainUiAction.requestAppsLoad(false)).single()

        assertTrue(viewModel.dispatch(MainUiAction.requestAppsLoad(true)).isEmpty())

        val followUp = viewModel.dispatch(MainUiAction.appsLoadFinished(
            firstRequest.requestId,
            prepare(firstRequest, app("Old", "com.example.old", true, false)),
        ))
        assertEquals(1, followUp.size)
        val secondRequest = followUp.single()
        assertEquals(2, secondRequest.requestId)
        assertTrue(secondRequest.forceInstalledAppCatalogReload)
        assertTrue(viewModel.state.appsSnapshot().isEmpty())

        assertTrue(viewModel.dispatch(MainUiAction.appsLoadFinished(
            secondRequest.requestId,
            prepare(secondRequest, app("Latest", "com.example.latest", true, false)),
        )).isEmpty())
        assertEquals(1, viewModel.state.appsSnapshot().size)
        assertEquals("com.example.latest", viewModel.state.appsSnapshot()[0].packageName)
    }

    @Test
    fun queryAndFilterUpdatesVisibleSections() {
        val initial = MainUiState.initial(
            "",
            AppListFilterState.noAdditionalConstraints(),
            listOf(
                app("Alpha Tool", "com.example.alpha", true, false),
                app("System Alpha", "com.example.system", true, true),
            ),
            emptySet(),
        )
        val viewModel = MainViewModel(initial)

        viewModel.dispatch(MainUiAction.queryChanged("alpha"))
        assertEquals(2, viewModel.state.visibleItems(AppListPage.ALL_APPS).size)

        viewModel.dispatch(
            MainUiAction.filterChanged(
                AppListFilterState(
                    setOf(AppListFilterState.AppType.USER),
                    emptySet(),
                    AppListFilterState.SortOrder.NAME,
                    false,
                )
            )
        )
        val filtered = viewModel.state.visibleItems(AppListPage.ALL_APPS)
        assertEquals(1, filtered.size)
        assertEquals("com.example.alpha", filtered[0].packageName)
    }


    @Test
    fun backgroundPreparedSectionsRecomputeAfterQueryChangesDuringLoad() {
        val filterState = AppListFilterState.defaultState()
        val viewModel = MainViewModel(
            MainUiState.initial("", filterState, emptyList(), emptySet())
        )
        val request = viewModel.dispatch(MainUiAction.requestAppsLoad(false)).single()
        val result = AppListLoadResult.from(
            listOf(
                app("Alpha", "com.example.alpha", true, false),
                app("Beta", "com.example.beta", true, false),
            ),
            request.appQuery,
            request.filterState,
        )

        viewModel.dispatch(MainUiAction.queryChanged("beta"))
        viewModel.dispatch(MainUiAction.appsLoadFinished(request.requestId, result))

        assertEquals(
            listOf("com.example.beta"),
            viewModel.state.visibleItems(AppListPage.ALL_APPS).map { it.packageName },
        )

    }

    @Test
    fun workspaceModeKeepsSeparateAppAndTemplateSearchQueries() {
        val initial = MainUiState.initial(
            "alpha",
            AppListFilterState(
                setOf(AppListFilterState.AppType.USER),
                setOf(AppListFilterState.ConfigurationFilter.INJECTED),
                AppListFilterState.SortOrder.NAME,
                false,
            ),
            listOf(
                app("Alpha Tool", "com.example.alpha", true, false),
                app("Beta Tool", "com.example.beta", true, false),
            ),
            emptySet(),
        )
        val viewModel = MainViewModel(initial)

        viewModel.dispatch(MainUiAction.workspaceModeChanged(MainUiState.WorkspaceMode.TEMPLATE))
        val templateState = viewModel.state
        assertEquals(MainUiState.WorkspaceMode.TEMPLATE, templateState.workspaceMode)
        assertEquals("", templateState.currentQuery())
        assertEquals("alpha", templateState.appQuery)
        assertTrue(templateState.filterState.injectedOnly())
        assertEquals(1, templateState.visibleItems(AppListPage.ALL_APPS).size)

        viewModel.dispatch(MainUiAction.queryChanged("template"))
        assertEquals("template", viewModel.state.currentQuery())
        assertEquals("alpha", viewModel.state.appQuery)
        assertEquals("template", viewModel.state.templateQuery)

        viewModel.dispatch(MainUiAction.workspaceModeChanged(MainUiState.WorkspaceMode.APP))
        val appState = viewModel.state
        assertEquals(MainUiState.WorkspaceMode.APP, appState.workspaceMode)
        assertEquals("alpha", appState.currentQuery())
        assertEquals("template", appState.templateQuery)
        assertTrue(appState.filterState.injectedOnly())
        assertEquals("com.example.alpha", appState.visibleItems(AppListPage.ALL_APPS)[0].packageName)
    }

    @Test
    fun pageRefreshSetsRefreshingStateUntilLoadSettles() {
        val viewModel = MainViewModel(emptyState())
        viewModel.dispatch(MainUiAction.markPageRefreshing(AppListPage.ALL_APPS))
        val request = viewModel.dispatch(MainUiAction.requestAppsLoad(true)).single()
        assertTrue(viewModel.state.isRefreshing(AppListPage.ALL_APPS))

        viewModel.dispatch(MainUiAction.appsLoadFinished(request.requestId, prepare(request)))
        assertFalse(viewModel.state.isRefreshing(AppListPage.ALL_APPS))
    }

    @Test
    fun snapshotPublishesRowsBeforeSettledLabels() {
        val viewModel = MainViewModel(emptyState())
        val request = viewModel.dispatch(MainUiAction.requestAppsLoad(false)).single()
        assertTrue(viewModel.state.isRefreshing(AppListPage.ALL_APPS))

        viewModel.dispatch(
            MainUiAction.appsLoadSnapshot(
                request.requestId,
                prepare(request, app("com.example.camera", "com.example.camera", true, false)),
            ),
        )
        assertEquals("com.example.camera", viewModel.state.appsSnapshot()[0].label)
        assertFalse(viewModel.state.isRefreshing(AppListPage.ALL_APPS))

        assertTrue(
            viewModel.dispatch(
                MainUiAction.appsLoadFinished(
                    request.requestId,
                    prepare(request, app("Camera", "com.example.camera", true, false)),
                ),
            ).isEmpty(),
        )
        assertEquals("Camera", viewModel.state.appsSnapshot()[0].label)
    }

    @Test
    fun snapshotIsIgnoredWhenNewerRequestIsQueued() {
        val viewModel = MainViewModel(emptyState())
        val firstRequest = viewModel.dispatch(MainUiAction.requestAppsLoad(false)).single()
        assertTrue(viewModel.dispatch(MainUiAction.requestAppsLoad(true)).isEmpty())

        viewModel.dispatch(
            MainUiAction.appsLoadSnapshot(
                firstRequest.requestId,
                prepare(firstRequest, app("Stale", "com.example.stale", true, false)),
            ),
        )
        assertTrue(viewModel.state.appsSnapshot().isEmpty())
    }

    private fun prepare(request: MainViewModel.AppsLoadRequest, vararg apps: AppListItem) =
        AppListLoadResult.from(apps.toList(), request.appQuery, request.filterState)

    private fun editorDraft(packageName: String, viewportInput: String) = EditorDraft(
        packageName, viewportInput, viewportInput, "", "relative_scale", "",
        FontApplyMode.SYSTEM_EMULATION, null, null, ViewportApplyMode.OFF, false, false, "", true, true,
    )

    private fun emptyState() = MainUiState.initial(
        "", AppListFilterState.defaultState(), emptyList(), emptySet(),
    )

    private fun app(label: String, packageName: String, inScope: Boolean, systemApp: Boolean) = AppListItem(
        label, packageName, inScope, true, null, ViewportApplyMode.OFF, null,
        FontApplyMode.OFF, true, systemApp, false, null,
    )
}
