package io.github.kwensiu.dpis.home.ui

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.applist.AppListPage
import io.github.kwensiu.dpis.applist.InstalledAppCatalogPolicy
import io.github.kwensiu.dpis.applist.ScopeState
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.fonts.library.store.LibraryStoreFactory
import io.github.kwensiu.dpis.home.HomeActivationStateResolver
import io.github.kwensiu.dpis.home.HomeUpdateUiState
import io.github.kwensiu.dpis.home.HomeWorkspaceActions
import io.github.kwensiu.dpis.home.HomeWorkspaceLayout
import io.github.kwensiu.dpis.home.HomeWorkspaceLayoutStore
import io.github.kwensiu.dpis.home.HomeWorkspaceState
import io.github.kwensiu.dpis.process.ui.RestartActionDialogs
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.settings.PageSettingsStore
import io.github.kwensiu.dpis.settings.ui.isHomeActivationDetectionEnabled
import io.github.kwensiu.dpis.settings.ui.isHomeEditButtonVisible
import io.github.kwensiu.dpis.ui.MainUiAction
import io.github.kwensiu.dpis.ui.MainUiState
import io.github.kwensiu.dpis.ui.SecondaryDestination
import io.github.kwensiu.dpis.ui.SecondaryNavigation

/**
 * Owns Home workspace snapshots and navigation actions.
 */
class HomeWorkspaceSession(
    private val activity: MainActivity,
    private val loadScopeState: () -> ScopeState,
    private val quickItemCount: () -> Int,
    private val homeUpdateUiState: () -> HomeUpdateUiState,
    private val checkForUpdatesNow: () -> Unit,
    private val setCurrentAppListPage: (AppListPage, Boolean) -> Unit,
    private val dispatch: (MainUiAction) -> Unit,
    private val bindHomeWorkspace: () -> Unit,
    private val secondaryNavigation: SecondaryNavigation,
) {
    private val restartDialogs = RestartActionDialogs(activity)

    fun createState(): HomeWorkspaceState {
        val configStore = activity.hookConfigStore
        val visibleConfiguredAppCount =
            InstalledAppCatalogPolicy.countUserVisibleConfiguredPackages(
                configStore,
                loadScopeState(),
            )
        return HomeWorkspaceState(
            isActivatedForHome(),
            visibleConfiguredAppCount,
            LibraryStoreFactory.createLocalFontLibraryStore(activity).listFonts().size,
            quickItemCount(),
            RootAccessProbe.cachedResult(),
            homeUpdateUiState(),
            HomeWorkspaceLayoutStore(activity).load(),
            createActions(),
            PageSettingsStore.isHomeEditButtonVisible(activity),
        )
    }

    private fun isActivatedForHome(): Boolean {
        val detectionEnabled = PageSettingsStore.isHomeActivationDetectionEnabled(activity)
        val libXposedService = HomeActivationStateResolver.hasModernLibXposedService(
            DpisApplication.xposedService?.let { service -> { service.apiVersion } },
        )
        val selfLoaded = DpisApplication.isXposedSelfLoaded()
        val activated = HomeActivationStateResolver.isActivatedForHome(
            detectionEnabled,
            libXposedService,
            selfLoaded,
        )
        DpisLog.i(
            "home activation resolved: detectionEnabled=" + detectionEnabled
                + ", libxposedService=" + libXposedService
                + ", selfLoaded=" + selfLoaded
                + ", activated=" + activated,
        )
        return activated
    }

    private fun createActions(): HomeWorkspaceActions {
        return object : HomeWorkspaceActions {
            override fun checkForUpdates() {
                checkForUpdatesNow()
            }

            override fun openConfiguredAppsWorkspace() {
                setCurrentAppListPage(AppListPage.CONFIGURED_APPS, false)
                dispatch(
                    MainUiAction.workspaceModeChanged(MainUiState.WorkspaceMode.APP),
                )
            }

            override fun openFontLibrary() {
                secondaryNavigation.open(SecondaryDestination.FontLibrary)
            }

            override fun openTemplateWorkspace() {
                dispatch(
                    MainUiAction.workspaceModeChanged(MainUiState.WorkspaceMode.TEMPLATE),
                )
            }

            override fun openModeHelp() {
                secondaryNavigation.open(SecondaryDestination.ModeHelp)
            }

            override fun openDonate() {
                secondaryNavigation.open(SecondaryDestination.Donate)
            }

            override fun refreshRootAccess() {
                RootAccessProbe.refreshAsync(null)
            }

            override fun saveHomeWorkspaceLayout(layout: HomeWorkspaceLayout) {
                HomeWorkspaceLayoutStore(activity).save(layout)
                bindHomeWorkspace()
            }

            override fun rebootDevice() = restartDialogs.rebootDevice()

            override fun reloadHook() = restartDialogs.reloadHook()

            override fun stopScope() = restartDialogs.stopScope()

        }
    }
}
