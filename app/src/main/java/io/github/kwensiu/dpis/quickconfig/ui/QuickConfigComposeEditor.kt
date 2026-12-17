package io.github.kwensiu.dpis.quickconfig.ui

import android.content.Context
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigPrefillPreview.resolveForEditor
import io.github.kwensiu.dpis.appconfig.AppConfigProcessAction
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorPersister
import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorSession
import io.github.kwensiu.dpis.appconfig.editor.ComposeAppEditorSaveWorkflow
import io.github.kwensiu.dpis.appconfig.editor.EditorActions
import io.github.kwensiu.dpis.appconfig.editor.EditorActions.create
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentation
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentationFactory
import io.github.kwensiu.dpis.appconfig.ui.AppConfigTypefaceLabels
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageConfigRepository
import io.github.kwensiu.dpis.fonts.hookdomain.Presentation.Companion.forOverride
import io.github.kwensiu.dpis.fonts.hookdomain.Registry.automaticCustomizableDomains
import io.github.kwensiu.dpis.fonts.ui.TypefaceSelectorLabels
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.hooks.HookDomainOverrideStore
import io.github.kwensiu.dpis.hooks.SystemScopeCoordinator
import io.github.kwensiu.dpis.quickconfig.QuickConfigActivity
import io.github.kwensiu.dpis.quickconfig.QuickConfigEditorSession
import io.github.kwensiu.dpis.quickconfig.QuickConfigSaveFeedbackState
import io.github.kwensiu.dpis.quirks.WechatDpiEditor
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.templates.GlobalPrefillStore
import io.github.kwensiu.dpis.ui.ConfigEditorDestination

/**
 * Owns the Quick Config Compose editor session: draft, save, scope, and presentation refresh.
 */
internal class QuickConfigComposeEditor(
    private val activity: QuickConfigActivity,
    saveHandler: AppConfigSaveHandler,
    private val scopeCoordinator: SystemScopeCoordinator,
    private val onProcessAction: (AppListItem, AppConfigProcessAction) -> Unit,
    private val onStartDiagnostic: (AppListItem, EditorDraft) -> Unit,
) {
    var item: AppListItem? = null
        private set
    private var editorSession: AppConfigEditorSession? = null
    private var draft: EditorDraft? = null
    private var savedDraft: EditorDraft? = null
    private val saveWorkflow = ComposeAppEditorSaveWorkflow(
        AppConfigEditorPersister(
            saveHandler,
            { activity.isSystemHookEnabled },
            DpisApplication::isXposedConfigReady,
            { activity.hookConfigStore },
        ),
        QuickConfigPostSaveEffects(),
    )
    private var destination: ConfigEditorDestination? = ConfigEditorDestination.MAIN
    private val saveFeedback = QuickConfigSaveFeedbackState()
    private var scopeRequestPending = false

    fun restore(retained: QuickConfigEditorSession) {
        item = retained.item
        editorSession = retained.editorSession
        draft = retained.draft
        savedDraft = retained.savedDraft
        destination = retained.destination
        refresh()
    }

    fun open(resolvedItem: AppListItem) {
        val store = activity.hookConfigStore
        val refreshedItem = store?.let(resolvedItem::withPersistedConfig) ?: resolvedItem
        val resolved = resolveForEditor(activity, refreshedItem, store) ?: refreshedItem
        item = resolved
        val hasSaved = PackageConfigRepository(store).hasRealPackageConfig(resolvedItem.packageName)
        val prefill = if (hasSaved) {
            null
        } else {
            GlobalPrefillStore(
                activity.getSharedPreferences(DpisConfigStore.GROUP, Context.MODE_PRIVATE),
            ).read()
        }
        val session = AppConfigEditorSession.open(resolved, hasSaved, prefill)
        editorSession = session
        draft = session.draft
        savedDraft = session.persistedBaseline
        refresh()
    }

    fun retain(): QuickConfigEditorSession? {
        val currentItem = item
        val currentDraft = draft
        if (currentItem == null || currentDraft == null) {
            return null
        }
        return QuickConfigEditorSession(
            currentItem,
            currentDraft,
            savedDraft,
            destination,
            editorSession,
        )
    }

    fun saveCurrentForDiagnostic(target: AppListItem): AppListItem? {
        val currentDraft = draft
        if (currentDraft != null && target.packageName == currentDraft.packageName) {
            if (!save(target, currentDraft)) {
                return null
            }
            return target.withWechatDpi(readPersistedWechatDpi(target.packageName))
        }
        return target
    }

    private fun refresh() {
        val currentItem = item
        val currentDraft = draft
        val presentation = activity.presentation
        if (currentItem == null || currentDraft == null || presentation == null) {
            return
        }
        presentation.show(
            EditorPresentationFactory.create(
                currentItem,
                activity.resolvePackageVersionName(currentItem.packageName),
                currentDraft,
                AppConfigTypefaceLabels.selectorText(activity, currentDraft.selectedTypefaceId),
                forOverride(
                    resolveFontHookDomains(currentItem, currentDraft),
                    automaticCustomizableDomains(),
                ).buttonText(activity),
                savedDraft,
                saveFeedback.isVisible,
                activity.isSystemHookEnabled,
                automaticCustomizableDomains(),
                destination,
                createActions(currentItem, currentDraft),
                editorSession,
            ),
        )
    }

    private fun createActions(
        currentItem: AppListItem,
        currentDraft: EditorDraft,
    ): EditorPresentation.Actions = create(
        object : EditorActions.Host {
            override fun updateDraft(draft: EditorDraft) {
                applyDraft(draft)
            }

            override fun resetDraft() {
                val current = editorSession ?: return
                editorSession = current.reset()
                draft = editorSession!!.draft
                refresh()
            }

            override fun showWechatDpiHelp() {
                activity.presentation?.show(
                    QuickConfigDialog.Message(
                        activity.getString(R.string.dialog_wechat_dpi_help_title),
                        activity.getString(R.string.dialog_wechat_dpi_help_message),
                    ),
                )
            }

            override fun navigate(destination: ConfigEditorDestination) {
                this@QuickConfigComposeEditor.destination = destination
                refresh()
            }

            override fun toggleScope(
                currentlySelected: Boolean,
                onSelected: Runnable,
                onDeselected: Runnable,
            ) {
                scopeCoordinator.toggleScope(
                    currentItem.packageName,
                    currentItem.label,
                    currentlySelected,
                    onSelected,
                    onDeselected,
                )
            }

            override fun setDpisEnabled(enabled: Boolean): Boolean =
                setDpisEnabled(currentItem.packageName, enabled)

            override fun executeProcessAction(action: AppConfigProcessAction) {
                onProcessAction(currentItem, action)
            }

            override fun startFeedbackDiagnostic(draft: EditorDraft) {
                onStartDiagnostic(currentItem, draft)
            }

            override fun save(draft: EditorDraft) {
                save(currentItem, draft)
            }

            override fun close() {
                activity.finish()
            }
        },
        currentItem,
        currentDraft,
    )

    private fun applyDraft(next: EditorDraft) {
        editorSession = editorSession?.withDraft(next)
            ?: AppConfigEditorSession(next, null, next, false)
        draft = editorSession!!.draft
        refresh()
    }

    private fun save(currentItem: AppListItem, currentDraft: EditorDraft): Boolean =
        saveWorkflow.save(currentItem, currentDraft)

    private inner class QuickConfigPostSaveEffects : ComposeAppEditorSaveWorkflow.PostSaveEffects {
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
            activity.showToast(R.string.runtime_property_package_sync_incomplete, item.label)
        }

        override fun afterSuccessfulSave(
            item: AppListItem,
            draft: EditorDraft,
            onRuntimeSyncComplete: (Boolean) -> Unit,
        ) {
            val saved = (editorSession?.withDraft(draft) ?: AppConfigEditorSession(draft, null, draft, false))
                .afterSave()
            editorSession = saved
            savedDraft = saved.persistedBaseline
            this@QuickConfigComposeEditor.draft = saved.draft
            val saveGeneration = saveFeedback.onSaved()
            activity.publishAfterSave(item.packageName, onRuntimeSyncComplete)
            requestScopeAfterSave(item)
            refresh()
            activity.window.decorView.postDelayed({
                if (saveFeedback.expire(saveGeneration)) {
                    refresh()
                }
            }, 1500L)
        }
    }

    private fun requestScopeAfterSave(currentItem: AppListItem?) {
        val currentDraft = draft
        if (currentItem == null ||
            currentDraft == null ||
            !currentItem.scopeKnown ||
            currentDraft.scopeSelected ||
            scopeRequestPending ||
            currentItem.packageName != currentDraft.packageName
        ) {
            return
        }
        scopeRequestPending = true
        val requestStarted = scopeCoordinator.requestScope(
            currentItem.packageName,
            currentItem.label,
            { onScopeApproved(currentItem.packageName) },
            { scopeRequestPending = false },
            false,
        )
        if (requestStarted) {
            activity.showToast(R.string.save_scope_request_notice)
        } else {
            scopeRequestPending = false
        }
    }

    private fun onScopeApproved(packageName: String) {
        val current = editorSession
        if (current != null && packageName == current.draft.packageName) {
            editorSession = current.withScopeSelected(true)
            draft = editorSession!!.draft
            savedDraft = editorSession!!.persistedBaseline
        }
        refresh()
    }

    private fun setDpisEnabled(packageName: String?, enabled: Boolean): Boolean {
        if (!DpisApplication.isXposedConfigReady()) {
            activity.showToast(R.string.system_settings_save_failed)
            return false
        }
        val targetPackageName = packageName ?: return false
        val store = activity.hookConfigStore
        if (store == null || !store.setTargetDpisEnabled(targetPackageName, enabled)) {
            activity.showToast(R.string.system_settings_save_failed)
            return false
        }
        PackageRuntimeProperties.shared.syncAfterSaveAsync(targetPackageName, store) { synced ->
            if (!synced) activity.runOnUiThread {
                activity.showToast(R.string.runtime_property_sync_incomplete)
            }
        }
        activity.showToast(
            if (enabled) {
                R.string.dialog_dpis_enabled_status
            } else {
                R.string.dialog_dpis_disabled_status
            },
        )
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        return true
    }

    private fun readPersistedWechatDpi(packageName: String?): Int? {
        if (!WechatDpiConfig.appliesTo(packageName)) {
            return null
        }
        return activity.hookConfigStore?.getWechatDpi(packageName)
    }

    private fun resolveFontHookDomains(
        currentItem: AppListItem?,
        currentDraft: EditorDraft?,
    ): HookDomainOverride {
        if (currentDraft != null && currentDraft.fontHookDomainsResetRequested) {
            return HookDomainOverride.automatic()
        }
        val automaticDomains = automaticCustomizableDomains()
        if (currentDraft != null &&
            (currentItem?.previewFromGlobalPrefill == true ||
                currentDraft.draftFontHookDomainsRaw != null)
        ) {
            return HookDomainOverrideStore.automaticIfSelectionMatchesAutomatic(
                HookDomainOverrideStore.fromRaw(currentDraft.draftFontHookDomainsRaw),
                automaticDomains,
            )
        }
        return HookDomainOverrideStore.automaticIfSelectionMatchesAutomatic(
            HookDomainOverrideStore(activity.hookConfigStore).read(currentItem?.packageName),
            automaticDomains,
        )
    }
}
