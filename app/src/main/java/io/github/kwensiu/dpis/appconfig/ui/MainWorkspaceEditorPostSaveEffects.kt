package io.github.kwensiu.dpis.appconfig.ui

import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.appconfig.editor.ComposeAppEditorSaveWorkflow
import io.github.kwensiu.dpis.appconfig.editor.ComposeEditorScopeRequestCoordinator
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.quirks.WechatDpiEditor

/**
 * Main-workspace post-save effects: runtime sync (including WeChat), scope request,
 * HyperOS native-proxy mount, and editor refresh.
 */
class MainWorkspaceEditorPostSaveEffects(
    private val activity: MainActivity,
    private val scopeCoordinator: ComposeEditorScopeRequestCoordinator,
) : ComposeAppEditorSaveWorkflow.PostSaveEffects {
    override fun afterPersist(
        result: AppConfigSaveHandler.Result,
        item: AppListItem,
        draft: EditorDraft,
    ): AppConfigSaveHandler.Result = WechatDpiEditor.applyAfterPersist(
        result,
        draft.wechatDpiInput,
        item.packageName,
        activity.hookConfigStore,
    )

    override fun showMessage(messageResId: Int) = activity.showToast(messageResId)

    override fun showRuntimeSyncFailure(item: AppListItem) {
        activity.runOnUiThread {
            activity.showToast(R.string.runtime_property_package_sync_incomplete, item.label)
        }
    }

    override fun afterSuccessfulSave(
        item: AppListItem,
        draft: EditorDraft,
        onRuntimeSyncComplete: (Boolean) -> Unit,
    ) {
        activity.runtimeLaunchSession.syncAfterAppConfigSave(item.packageName, onRuntimeSyncComplete)
        activity.showToast(R.string.status_save_success_inline)
        scopeCoordinator.requestAfterSuccessfulSave(item)
        activity.runtimeLaunchSession.syncHyperOsNativeProxyAfterSave(item)
        activity.mainWorkspaceSession.refreshApps()
    }
}
