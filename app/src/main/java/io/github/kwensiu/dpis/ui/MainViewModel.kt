package io.github.kwensiu.dpis.ui

import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorSession
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListFilterState
import io.github.kwensiu.dpis.applist.AppListLoadResult
import io.github.kwensiu.dpis.applist.AppListPage
import io.github.kwensiu.dpis.applist.AppLoadCoordinator

/**
 * Stateful reducer for the main Compose shell and its active app-editor session.
 *
 * Android work stays outside this class: callers execute the returned load effects and dispatch
 * their results back here. The editor fields deliberately remain alongside shell state because
 * editor presentation must survive asynchronous catalog refreshes without making Activity own it.
 */
class MainViewModel(initialState: MainUiState?) {
    class AppsLoadRequest(
        @JvmField val requestId: Int,
        @JvmField val forceInstalledAppCatalogReload: Boolean,
        @JvmField val appQuery: String,
        @JvmField val filterState: AppListFilterState,
    )

    private val loadCoordinator = AppLoadCoordinator()
    private var forceInstalledAppCatalogReloadRequested: Boolean

    var state: MainUiState = initialState ?: MainUiState.initial(
        "",
        AppListFilterState.defaultState(),
        emptyList(),
        emptySet(),
    )
        private set

    var editingPackageName: String? = null
    var editorSession: AppConfigEditorSession? = null
    var editingDraft: EditorDraft?
        get() = editorSession?.draft
        set(value) {
            val current = editorSession
            editorSession = when {
                value == null -> null
                current != null -> current.withDraft(value)
                else -> AppConfigEditorSession(value, null, value, false)
            }
        }
    var savedEditingDraft: EditorDraft?
        get() = editorSession?.persistedBaseline
        set(value) {
            val current = editorSession
            val draft = current?.draft ?: value ?: return
            editorSession = AppConfigEditorSession(
                value ?: draft,
                current?.prefillSnapshot,
                draft,
                current?.prefillInvalidated == true,
            )
        }

    // Keep the last committed editor snapshot while catalog refresh is asynchronous. Reopening the
    // same package restores the committed mode, while clearEditingDraft() still discards edits.
    private var lastClosedEditingPackageName: String? = null
    private var lastClosedEditingDraft: EditorDraft? = null

    var editingDestination: ConfigEditorDestination = ConfigEditorDestination.MAIN
    var isEditingSaveFeedback: Boolean = false

    init {
        forceInstalledAppCatalogReloadRequested = state.appsSnapshot().isEmpty()
    }

    fun clearEditingPackageName() {
        editingPackageName = null
    }

    /** Applies scope approval to the active Compose editor without replacing its unsaved fields. */
    fun markEditingScopeSelected(packageName: String?): Boolean {
        val current = editorSession
        val draft = current?.draft
        if (packageName == null
            || current == null
            || draft == null
            || packageName != draft.packageName
            || draft.scopeSelected
        ) {
            return false
        }
        editorSession = current.withScopeSelected(true)
        return true
    }

    fun clearEditingDraft() {
        val current = editorSession
        if (editingPackageName != null && current != null && current.prefillSnapshot == null) {
            lastClosedEditingPackageName = editingPackageName
            lastClosedEditingDraft = current.persistedBaseline
        }
        editorSession = null
        editingDestination = ConfigEditorDestination.MAIN
        isEditingSaveFeedback = false
    }

    fun getLastClosedEditingDraft(packageName: String?): EditorDraft? =
        if (packageName != null && packageName == lastClosedEditingPackageName) {
            lastClosedEditingDraft
        } else {
            null
        }

    @JvmOverloads
    fun restoreEditingSession(
        packageName: String?,
        draft: EditorDraft?,
        savedDraft: EditorDraft?,
        destination: ConfigEditorDestination?,
        prefillSnapshot: EditorDraft? = null,
        prefillInvalidated: Boolean = false,
    ) {
        editingPackageName = packageName
        editorSession = if (draft == null) {
            null
        } else {
            AppConfigEditorSession(
                savedDraft ?: draft,
                prefillSnapshot,
                draft,
                prefillInvalidated,
            )
        }
        editingDestination = destination ?: ConfigEditorDestination.MAIN
        isEditingSaveFeedback = false
    }

    fun dispatch(action: MainUiAction?): List<AppsLoadRequest> = when (action) {
        null -> emptyList()
        is MainUiAction.QueryChanged -> {
            state = state.withQuery(action.query)
            emptyList()
        }
        is MainUiAction.FilterChanged -> {
            state = state.withFilterState(action.filterState)
            emptyList()
        }
        is MainUiAction.MarkPageRefreshing -> {
            state = state.withRefreshingPage(action.page, true)
            emptyList()
        }
        is MainUiAction.DpisEnabledChanged -> {
            state = state.withDpisEnabled(action.packageNames, action.enabled)
            emptyList()
        }
        is MainUiAction.WorkspaceModeChanged -> {
            state = state.withWorkspaceMode(action.workspaceMode)
            emptyList()
        }
        is MainUiAction.RequestAppsLoad -> requestAppsLoad(action.forceInstalledAppCatalogReload)
        is MainUiAction.AppsLoadFinished -> {
            if (!action.settled) {
                applyInFlightSnapshot(action.requestId, action.loadedResult)
                emptyList()
            } else {
                onAppsLoadFinished(action.requestId, action.loadedResult)
            }
        }
    }

    private fun requestAppsLoad(forceInstalledAppCatalogReload: Boolean): List<AppsLoadRequest> {
        if (forceInstalledAppCatalogReload) forceInstalledAppCatalogReloadRequested = true
        val requestId = loadCoordinator.onLoadRequested()
        if (requestId == AppLoadCoordinator.NO_REQUEST) return emptyList()

        // An empty snapshot is not a settled empty state while the initial catalog request runs.
        // Explicit refreshes already mark their selected page and must not flash the other page.
        if (state.appsSnapshot().isEmpty()) {
            state = state.withRefreshingPage(AppListPage.ALL_APPS, true)
                .withRefreshingPage(AppListPage.CONFIGURED_APPS, true)
        }
        return listOf(createAppsLoadRequest(requestId))
    }

    private fun applyInFlightSnapshot(
        requestId: Int,
        loadedResult: AppListLoadResult?,
    ) {
        if (!loadCoordinator.shouldApplyInFlightResult(requestId) || loadedResult == null) {
            return
        }
        state = state.withLoadedApps(loadedResult).clearRefreshingPages()
    }

    private fun onAppsLoadFinished(
        requestId: Int,
        loadedResult: AppListLoadResult?,
    ): List<AppsLoadRequest> {
        val completion = loadCoordinator.onLoadFinished(requestId)
        if (completion.shouldApplyResult && loadedResult != null) {
            state = state.withLoadedApps(loadedResult)
            val lastClosedPackageName = lastClosedEditingPackageName
            if (lastClosedPackageName != null && loadedResult.apps.any {
                    it.packageName == lastClosedPackageName
                }) {
                lastClosedEditingPackageName = null
                lastClosedEditingDraft = null
            }
        }
        if (completion.nextRequestId != AppLoadCoordinator.NO_REQUEST) {
            return listOf(createAppsLoadRequest(completion.nextRequestId))
        }
        state = state.clearRefreshingPages()
        return emptyList()
    }

    private fun createAppsLoadRequest(requestId: Int) = AppsLoadRequest(
        requestId,
        consumeForceInstalledAppCatalogReloadRequested(),
        state.appQuery,
        state.filterState,
    )

    private fun consumeForceInstalledAppCatalogReloadRequested(): Boolean =
        forceInstalledAppCatalogReloadRequested.also {
            forceInstalledAppCatalogReloadRequested = false
        }
}
