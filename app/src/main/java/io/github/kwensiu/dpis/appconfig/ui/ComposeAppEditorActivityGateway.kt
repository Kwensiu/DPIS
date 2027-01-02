package io.github.kwensiu.dpis.appconfig.ui

import android.content.Context
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigPrefillPreview
import io.github.kwensiu.dpis.appconfig.AppConfigProcessAction
import io.github.kwensiu.dpis.appconfig.EditorSessionResolver
import io.github.kwensiu.dpis.appconfig.editor.ComposeAppEditorController
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageConfigRepository
import io.github.kwensiu.dpis.fonts.hookdomain.Presentation
import io.github.kwensiu.dpis.fonts.hookdomain.Registry
import io.github.kwensiu.dpis.fonts.TypefaceSelectorLabels
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.hooks.HookDomainOverrideStore
import io.github.kwensiu.dpis.templates.GlobalPrefillStore
import io.github.kwensiu.dpis.templates.TemplateConfigValue

/**
 * Compose editor capabilities for the primary workspace.
 */
class ComposeAppEditorActivityGateway(
    private val activity: MainActivity,
    private val showWechatDpiHelpAction: () -> Unit,
) : ComposeAppEditorController.Host {

    override fun resolveEditorItem(packageName: String): AppListItem? {
        var item = EditorSessionResolver.findItem(
            activity.startupSession.requireUiState().appsSnapshot(),
            packageName,
        ) ?: return null
        val store = activity.hookConfigStore
        if (store != null) item = item.withPersistedConfig(store)
        return AppConfigPrefillPreview.resolveForEditor(activity, item, store)
    }

    override fun hasSavedPackageConfig(packageName: String): Boolean {
        val repository = PackageConfigRepository(activity.hookConfigStore)
        return repository.hasRealPackageConfig(packageName) ||
            repository.hasConfiguredPackage(packageName)
    }

    override fun resolveGlobalPrefill(): TemplateConfigValue = GlobalPrefillStore(
        activity.getSharedPreferences(DpisConfigStore.GROUP, Context.MODE_PRIVATE),
    ).read()

    override fun resolvePackageVersionName(packageName: String): String =
        activity.resolvePackageVersionName(packageName)

    override fun typefaceSelectorText(typefaceId: String?): String =
        TypefaceSelectorLabels.selectorText(activity, typefaceId)

    override fun hookChainText(
        item: AppListItem,
        draft: EditorDraft,
    ): String = Presentation.forOverride(
        resolveFontHookDomainsForDraft(item, draft),
        Registry.automaticCustomizableDomains(),
    ).buttonText(activity)

    override fun systemHooksEnabled(): Boolean =
        activity.startupSession.isSystemHookEnabledFromStore

    override fun automaticFontHookDomains(): Set<String> =
        Registry.automaticCustomizableDomains()

    override fun restoreClosedDraft(item: AppListItem, draft: EditorDraft?): EditorDraft? {
        val store = activity.hookConfigStore
        return if (draft != null && store != null) {
            draft.withDpisEnabled(store.isTargetDpisEnabled(item.packageName))
        } else {
            draft
        }
    }

    override fun refreshEditor() = activity.mainWorkspaceSession.refreshApps()
    override fun requestAppsLoad() = activity.startupSession.requestAppsLoad()
    override fun showWechatDpiHelp() = showWechatDpiHelpAction()

    override fun toggleScope(
        item: AppListItem,
        currentlySelected: Boolean,
        onSelected: Runnable,
        onDeselected: Runnable,
    ) {
        activity.systemScopeCoordinator.toggleScope(
            item.packageName,
            item.label,
            currentlySelected,
            onSelected,
            onDeselected,
        )
    }

    override fun setDpisEnabled(packageName: String, enabled: Boolean): Boolean {
        if (!activity.runtimeLaunchSession.setDpisEnabled(packageName, enabled)) return false
        activity.startupSession.requestAppsLoad()
        return true
    }

    override fun executeProcessAction(
        item: AppListItem,
        action: AppConfigProcessAction,
    ) = activity.runtimeLaunchSession.executeDialogProcessAction(item, action)

    override fun startFeedbackDiagnostic(item: AppListItem, draft: EditorDraft) {
        activity.startupSession.feedbackDiagnostic?.showPreparation(item, draft)
    }

    override fun showUnsavedDiagnosticFeedback() {
        activity.showToast(R.string.feedback_diagnostic_save_config_first)
    }

    override fun postDelayed(delayMillis: Long, action: Runnable) {
        activity.window.decorView.postDelayed(action, delayMillis)
    }

    private fun resolveFontHookDomainsForDraft(
        item: AppListItem?,
        draft: EditorDraft?,
    ): HookDomainOverride {
        if (draft != null && draft.fontHookDomainsResetRequested) {
            return HookDomainOverride.automatic()
        }
        val automaticKnownDomains = Registry.automaticCustomizableDomains()
        if (draft != null &&
            (item?.previewFromGlobalPrefill == true || draft.draftFontHookDomainsRaw != null)
        ) {
            return HookDomainOverrideStore.automaticIfSelectionMatchesAutomatic(
                HookDomainOverrideStore.fromRaw(draft.draftFontHookDomainsRaw),
                automaticKnownDomains,
            )
        }
        return HookDomainOverrideStore.automaticIfSelectionMatchesAutomatic(
            HookDomainOverrideStore(activity.hookConfigStore).read(item?.packageName),
            automaticKnownDomains,
        )
    }
}
