package io.github.kwensiu.dpis.ui

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorPersister
import io.github.kwensiu.dpis.appconfig.editor.ComposeAppEditorController
import io.github.kwensiu.dpis.appconfig.editor.ComposeAppEditorSaveWorkflow
import io.github.kwensiu.dpis.appconfig.editor.ComposeEditorScopeRequestCoordinator
import io.github.kwensiu.dpis.appconfig.ui.ComposeAppEditorActivityGateway
import io.github.kwensiu.dpis.appconfig.ui.MainWorkspaceEditorPostSaveEffects
import io.github.kwensiu.dpis.applist.AppListBatchConfigOperations
import io.github.kwensiu.dpis.applist.AppListFilterState
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.applist.AppListPage
import io.github.kwensiu.dpis.applist.AppListScopeTarget
import io.github.kwensiu.dpis.applist.AppListSelectionController
import io.github.kwensiu.dpis.applist.RestoreScopePromptPolicy
import io.github.kwensiu.dpis.applist.RestoreScopePromptStore
import io.github.kwensiu.dpis.applist.ui.AppListBatchActionCoordinator
import io.github.kwensiu.dpis.applist.ui.AppListPresentation
import io.github.kwensiu.dpis.settings.ui.SettingsWorkspaceSession
import io.github.kwensiu.dpis.templates.BatchScopeRequestCoordinator
import io.github.kwensiu.dpis.tools.ui.ToolsWorkspace
import io.github.kwensiu.dpis.ui.MainUiAction
import io.github.kwensiu.dpis.ui.MainViewModel

/**
 * Owns onCreate host construction for the Compose editor, catalogue, tools,
 * and settings workspaces.
 */
class MainHostWiringSession(
    private val activity: MainActivity,
    private val secondaryNavigation: SecondaryNavigation,
) {
    var composeAppEditorController: ComposeAppEditorController? = null
        private set
    var composeAppEditorSaveWorkflow: ComposeAppEditorSaveWorkflow? = null
        private set
    var toolsWorkspace: ToolsWorkspace? = null
        private set
    var appListActions: AppListPresentation.Actions? = null
        private set
    val appListSelectionController = AppListSelectionController()
    var settingsWorkspaceSession: SettingsWorkspaceSession? = null
        private set
    val restoreScopePromptStore by lazy { RestoreScopePromptStore(activity) }

    fun wire(viewModel: MainViewModel) {
        val scopeCoordinator = ComposeEditorScopeRequestCoordinator(
            viewModel,
            ComposeEditorScopeRequestCoordinator.ScopeRequester { item, onApproved ->
                activity.systemScopeCoordinator.requestScope(
                    item.packageName,
                    item.label,
                    onApproved,
                    null,
                    false,
                )
            },
            { activity.mainWorkspaceSession.refreshApps() },
            { activity.showToast(R.string.save_scope_request_notice) },
        )
        val gateway = ComposeAppEditorActivityGateway(
            activity,
            activity.wechatHelp::show,
        )
        val saveWorkflow = ComposeAppEditorSaveWorkflow(
            AppConfigEditorPersister(
                activity.saveHandler,
                gateway::systemHooksEnabled,
                DpisApplication::isXposedConfigReady,
                activity::hookConfigStore,
            ),
            MainWorkspaceEditorPostSaveEffects(activity, scopeCoordinator),
        )
        composeAppEditorSaveWorkflow = saveWorkflow
        composeAppEditorController = ComposeAppEditorController(viewModel, gateway, saveWorkflow)

        settingsWorkspaceSession = SettingsWorkspaceSession.create(
            activity,
            { activity.mainWorkspaceSession.refreshSettings() },
            secondaryNavigation,
        )
        toolsWorkspace = ToolsWorkspace(
            activity,
            { activity.mainWorkspaceSession.refreshTools() },
            { activity.showToast(R.string.system_settings_save_failed) },
        )
        val batchActions = AppListBatchActionCoordinator(
            object : AppListBatchActionCoordinator.Host {
                override fun configStore() = activity.hookConfigStore

                override fun showToast(messageResId: Int, vararg formatArgs: Any?) {
                    activity.showToast(messageResId, *formatArgs)
                }

                override fun showPluralToast(messageResId: Int, quantity: Int, vararg formatArgs: Any?) {
                    activity.showPluralToast(messageResId, quantity, *formatArgs)
                }

                override fun refreshApps() {
                    activity.startupSession.requestAppsLoad()
                    activity.mainWorkspaceSession.refreshApps()
                }

                override fun publishSelection() {
                    activity.mainWorkspaceSession.refreshApps()
                }

                override fun publishDpisEnabled(
                    packageNames: Collection<String>,
                    enabled: Boolean
                ) {
                    activity.startupSession.publishDpisEnabled(packageNames, enabled)
                }

                override fun runOnUiThread(action: Runnable) {
                    activity.runOnUiThread(action)
                }

                override fun runInBackground(action: Runnable) {
                    // Preference commits and property cleanup can grow with the selected set.
                    Thread(action, "dpis-app-list-reset").start()
                }
            },
            appListSelectionController,
            DpisApplication::isXposedConfigReady,
            AppListBatchConfigOperations(),
        )
        appListActions = object : AppListPresentation.Actions,
            AppListPresentation.SelectionActions {
            override fun changeQuery(query: String) {
                activity.startupSession.dispatch(MainUiAction.queryChanged(query))
            }

            override fun changePage(page: AppListPage) {
                if (appListSelectionController.isBatchOperationRunning()) return
                appListSelectionController.exit()
                activity.startupSession.setCurrentAppListPage(page, true)
                activity.mainWorkspaceSession.refreshApps()
            }

            override fun changeFilters(filterState: AppListFilterState) {
                activity.startupSession.filterStore?.save(filterState)
                activity.startupSession.dispatch(MainUiAction.filterChanged(filterState))
            }

            override fun refresh(page: AppListPage) {
                activity.startupSession.onPageRefreshRequested(page)
            }

            override fun openApp(item: AppListItem) {
                composeAppEditorController?.open(item)
            }

            override fun beginSelection(page: AppListPage, item: AppListItem) {
                appListSelectionController.begin(page, item.packageName)
                activity.mainWorkspaceSession.refreshApps()
            }

            override fun toggleSelection(page: AppListPage, item: AppListItem) {
                appListSelectionController.toggle(page, item.packageName)
                activity.mainWorkspaceSession.refreshApps()
            }

            override fun exitSelection() {
                appListSelectionController.exit()
                activity.mainWorkspaceSession.refreshApps()
            }

            override fun selectAll(page: AppListPage, items: List<AppListItem>) {
                appListSelectionController.selectAll(page, items.map { it.packageName })
                activity.mainWorkspaceSession.refreshApps()
            }

            override fun invertSelection(page: AppListPage, items: List<AppListItem>) {
                appListSelectionController.invert(page, items.map { it.packageName })
                activity.mainWorkspaceSession.refreshApps()
            }

            override fun changeSelectedScope(target: AppListScopeTarget, items: List<AppListItem>) {
                batchActions.changeScope(target, items)
            }

            override fun setSelectedConfigsEnabled(enabled: Boolean, items: List<AppListItem>) {
                batchActions.setConfigsEnabled(enabled, items)
            }

            override fun resetSelectedConfigs(items: List<AppListItem>) {
                batchActions.reset(items)
            }

            override fun updateScrollPosition(
                page: AppListPage,
                index: Int,
                scrollOffset: Int,
            ) {
                activity.scrollStateStore.update(page, index, scrollOffset)
            }

            override fun dismissRestoreScopePrompt() {
                restoreScopePromptStore.clear()
                activity.mainWorkspaceSession.refreshApps()
            }

            override fun requestRestoreScope() {
                val snapshot = activity.startupSession.requireUiState().appsSnapshot()
                val packages = RestoreScopePromptPolicy.candidatePackages(
                    snapshot,
                    restoreScopePromptStore.scopePackages(),
                )
                if (packages.isEmpty()) {
                    restoreScopePromptStore.clear()
                    activity.mainWorkspaceSession.refreshApps()
                    return
                }
                val result = BatchScopeRequestCoordinator(
                    object : BatchScopeRequestCoordinator.Host {
                        override fun showToast(messageResId: Int, vararg formatArgs: Any?) {
                            activity.showToast(messageResId, *formatArgs)
                        }

                        override fun showPluralToast(messageResId: Int, quantity: Int, vararg formatArgs: Any?) {
                            activity.showPluralToast(messageResId, quantity, *formatArgs)
                        }

                        override fun requestAppsLoad() {
                            activity.startupSession.onPageRefreshRequested(
                                AppListPage.CONFIGURED_APPS,
                            )
                        }

                        override fun runOnUiThread(runnable: Runnable) {
                            activity.runOnUiThread(runnable)
                        }
                    },
                ).requestMissingScope(
                    packages,
                    BatchScopeRequestCoordinator.RESTORE_BACKUP_SCOPE_SOURCE,
                )
                if (RestoreScopePromptPolicy.shouldClearAfterRequest(
                        result.requestStarted,
                        result.manualRequired,
                        result.affectedPackageCount,
                    )
                ) {
                    restoreScopePromptStore.clear()
                }
                activity.mainWorkspaceSession.refreshApps()
            }
        }
    }
}
