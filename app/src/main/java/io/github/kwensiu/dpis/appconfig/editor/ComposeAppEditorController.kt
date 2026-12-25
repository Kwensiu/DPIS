package io.github.kwensiu.dpis.appconfig.editor

import io.github.kwensiu.dpis.appconfig.AppConfigProcessAction
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.templates.TemplateConfigValue
import io.github.kwensiu.dpis.ui.ConfigEditorDestination
import io.github.kwensiu.dpis.ui.MainViewModel

/**
 * Session and action owner for the primary-workspace Compose app editor.
 *
 * The Activity supplies Android-bound capabilities; this controller owns editor-session
 * transitions so opening, saving, closing, and asynchronous presentation feedback do not grow
 * another feature workflow inside the app shell. Persist and post-save effects belong to
 * [ComposeAppEditorSaveWorkflow], not the Activity host.
 */
class ComposeAppEditorController(
    private val session: MainViewModel,
    private val host: Host,
    private val saveWorkflow: ComposeAppEditorSaveWorkflow,
) {
    private var unsavedFeedbackRequest = 0
    interface Host {
        fun resolveEditorItem(packageName: String): AppListItem?
        fun hasSavedPackageConfig(packageName: String): Boolean
        fun resolveGlobalPrefill(): TemplateConfigValue?
        fun resolvePackageVersionName(packageName: String): String
        fun typefaceSelectorText(typefaceId: String?): String
        fun hookChainText(
            item: AppListItem,
            draft: EditorDraft,
        ): String
        fun systemHooksEnabled(): Boolean
        fun automaticFontHookDomains(): Set<String>
        fun restoreClosedDraft(item: AppListItem, draft: EditorDraft?): EditorDraft?
        fun refreshEditor()
        fun requestAppsLoad()
        fun showWechatDpiHelp()
        fun toggleScope(
            item: AppListItem,
            currentlySelected: Boolean,
            onSelected: Runnable,
            onDeselected: Runnable,
        )
        fun setDpisEnabled(packageName: String, enabled: Boolean): Boolean
        fun executeProcessAction(item: AppListItem, action: AppConfigProcessAction)
        fun startFeedbackDiagnostic(item: AppListItem, draft: EditorDraft)
        fun showUnsavedDiagnosticFeedback()
        fun postDelayed(delayMillis: Long, action: Runnable)
    }

    fun createState(): EditorPresentation.State? {
        val packageName = session.editingPackageName ?: return null
        val item = host.resolveEditorItem(packageName) ?: return null
        val editorSession = session.editorSession ?: return null
        if (editorSession.draft.packageName != item.packageName) return null
        val draft = editorSession.draft
        return EditorPresentationFactory.create(
            item,
            host.resolvePackageVersionName(item.packageName),
            draft,
            host.typefaceSelectorText(draft.selectedTypefaceId),
            host.hookChainText(item, draft),
            editorSession.persistedBaseline,
            session.isEditingSaveFeedback,
            host.systemHooksEnabled(),
            host.automaticFontHookDomains(),
            session.editingDestination,
            createActions(item, draft),
            editorSession,
            unsavedFeedbackRequest,
        )
    }

    fun open(item: AppListItem?) {
        item ?: return
        val editorItem = host.resolveEditorItem(item.packageName) ?: item
        session.editingPackageName = editorItem.packageName
        session.editingDestination = ConfigEditorDestination.MAIN
        val current = session.editorSession
        if (current == null || current.draft.packageName != editorItem.packageName) {
            unsavedFeedbackRequest = 0
            session.editorSession = openSession(editorItem)
        }
        host.refreshEditor()
    }

    fun updateDraft(draft: EditorDraft?) {
        draft ?: return
        val current = session.editorSession ?: return
        session.editorSession = current.withDraft(draft)
        unsavedFeedbackRequest = 0
        host.refreshEditor()
    }

    fun resetDraft() {
        val current = session.editorSession ?: return
        session.editorSession = current.reset()
        unsavedFeedbackRequest = 0
        host.refreshEditor()
    }

    fun refresh() {
        host.requestAppsLoad()
        host.refreshEditor()
    }

    fun close() {
        unsavedFeedbackRequest = 0
        session.clearEditingDraft()
        session.clearEditingPackageName()
        host.refreshEditor()
    }

    fun markSaved(draft: EditorDraft?) {
        draft ?: return
        val current = session.editorSession?.withDraft(draft) ?: return
        session.editorSession = current.afterSave()
        session.isEditingSaveFeedback = true
        host.refreshEditor()
        host.postDelayed(1500L, Runnable {
            if (session.isEditingSaveFeedback) {
                session.isEditingSaveFeedback = false
                host.refreshEditor()
            }
        })
    }

    private fun requestUnsavedDiagnosticFeedback() {
        unsavedFeedbackRequest++
        host.showUnsavedDiagnosticFeedback()
        host.refreshEditor()
    }

    private fun createActions(item: AppListItem, draft: EditorDraft): EditorPresentation.Actions =
        EditorActions.create(object : EditorActions.Host {
            override fun updateDraft(draft: EditorDraft) {
                this@ComposeAppEditorController.updateDraft(draft)
            }
            override fun resetDraft() {
                this@ComposeAppEditorController.resetDraft()
            }
            override fun showWechatDpiHelp() = host.showWechatDpiHelp()
            override fun navigate(destination: ConfigEditorDestination) {
                session.editingDestination = destination
                host.refreshEditor()
            }
            override fun toggleScope(currentlySelected: Boolean, onSelected: Runnable, onDeselected: Runnable) =
                host.toggleScope(item, currentlySelected, onSelected, onDeselected)
            override fun setDpisEnabled(enabled: Boolean): Boolean =
                host.setDpisEnabled(item.packageName, enabled)
            override fun executeProcessAction(action: AppConfigProcessAction) =
                host.executeProcessAction(item, action)
            override fun startFeedbackDiagnostic(draft: EditorDraft) {
                val current = session.editorSession ?: return
                if (current.draft.packageName != item.packageName) return
                if (FeedbackDiagnosticEntryPolicy.shouldBlockForUnsavedChanges(current.chip)) {
                    requestUnsavedDiagnosticFeedback()
                    return
                }
                host.startFeedbackDiagnostic(item, current.draft)
            }
            override fun save(draft: EditorDraft) {
                if (saveWorkflow.save(item, draft)) markSaved(draft)
            }
            override fun close() {
                this@ComposeAppEditorController.close()
            }
        }, item, draft)

    private fun openSession(editorItem: AppListItem): AppConfigEditorSession {
        val hasSaved = host.hasSavedPackageConfig(editorItem.packageName)
        val prefill = if (hasSaved) null else host.resolveGlobalPrefill()
        val opened = AppConfigEditorSession.open(editorItem, hasSaved, prefill)
        if (!hasSaved) return opened
        val restored = host.restoreClosedDraft(
            editorItem,
            session.getLastClosedEditingDraft(editorItem.packageName),
        ) ?: return opened
        return AppConfigEditorSession(restored, null, restored, false)
    }
}
