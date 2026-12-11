package com.dpis.module.quickconfig.ui

import android.content.Context
import com.dpis.module.DpisApplication
import com.dpis.module.R
import com.dpis.module.appconfig.AppConfigPrefillPreview.resolveForEditor
import com.dpis.module.appconfig.AppConfigProcessAction
import com.dpis.module.appconfig.AppConfigSaveHandler
import com.dpis.module.appconfig.WechatDpiConfig
import com.dpis.module.appconfig.editor.AppConfigEditorPersister
import com.dpis.module.appconfig.editor.AppConfigEditorSession
import com.dpis.module.appconfig.editor.ComposeAppEditorSaveWorkflow
import com.dpis.module.appconfig.editor.EditorActions
import com.dpis.module.appconfig.editor.EditorActions.create
import com.dpis.module.appconfig.editor.EditorDraft
import com.dpis.module.appconfig.editor.EditorPresentation
import com.dpis.module.appconfig.editor.EditorPresentationFactory
import com.dpis.module.appconfig.ui.AppConfigTypefaceLabels
import com.dpis.module.applist.AppListItem
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.PackageConfigRepository
import com.dpis.module.fonts.hookdomain.Presentation.Companion.forOverride
import com.dpis.module.fonts.hookdomain.Registry.automaticCustomizableDomains
import com.dpis.module.hooks.HookDomainOverride
import com.dpis.module.hooks.HookDomainOverrideStore
import com.dpis.module.hooks.SystemScopeCoordinator
import com.dpis.module.quickconfig.QuickConfigActivity
import com.dpis.module.quickconfig.QuickConfigEditorSession
import com.dpis.module.quirks.WechatDpiEditor
import com.dpis.module.runtime.delivery.PackageRuntimeProperties
import com.dpis.module.runtime.delivery.RuntimeConfigDelivery
import com.dpis.module.templates.GlobalPrefillStore
import com.dpis.module.ui.ConfigEditorDestination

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
    private var saveFeedback = false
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
                saveFeedback,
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
            saveFeedback = true
            activity.publishAfterSave(item.packageName, onRuntimeSyncComplete)
            requestScopeAfterSave(item)
            refresh()
            activity.window.decorView.postDelayed({
                if (savedDraft === saved.persistedBaseline) {
                    saveFeedback = false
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
        if (enabled) {
            PackageRuntimeProperties.shared.syncWechatAsync(targetPackageName, store) { synced ->
                if (!synced) activity.runOnUiThread {
                    activity.showToast(R.string.runtime_property_sync_incomplete)
                }
            }
        } else {
            PackageRuntimeProperties.shared.syncAfterPackageClearAsync(targetPackageName, store) { synced ->
                if (!synced) activity.runOnUiThread {
                    activity.showToast(R.string.runtime_property_sync_incomplete)
                }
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
