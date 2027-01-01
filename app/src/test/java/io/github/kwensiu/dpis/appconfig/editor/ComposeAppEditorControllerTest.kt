package io.github.kwensiu.dpis.appconfig.editor

import io.github.kwensiu.dpis.appconfig.AppConfigProcessAction
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.applist.AppListFilterState
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.templates.TemplateConfigValue
import io.github.kwensiu.dpis.templates.TemplateConfigValueAdapters
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.kwensiu.dpis.ui.ConfigEditorDestination
import io.github.kwensiu.dpis.ui.MainUiState
import io.github.kwensiu.dpis.ui.MainViewModel

class ComposeAppEditorControllerTest {
    @Test
    fun createStateRequiresMatchingPackageItemAndSession() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost()
        val controller = controller(viewModel, host)

        assertNull(controller.createState())

        viewModel.editingPackageName = ITEM.packageName
        assertNull(controller.createState())

        host.item = null
        viewModel.editorSession = session(ITEM, saved = false)
        assertNull(controller.createState())

        host.item = OTHER
        viewModel.editorSession = session(ITEM, saved = false)
        assertNull(controller.createState())
    }

    @Test
    fun createStateProjectsPrefillSessionAndWiresActions() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost()
        val controller = controller(viewModel, host)

        controller.open(ITEM)

        val state = controller.createState()
        assertNotNull(state)
        assertEquals(AppConfigEditorChip.PREFILL, state!!.chip)
        assertFalse(state.dirty)
        assertEquals("1.2.3", state.versionName)
        assertEquals(ConfigEditorDestination.MAIN, state.destination)

        state.actions.reset()
        assertEquals(AppConfigEditorChip.NONE, viewModel.editorSession!!.chip)
        assertTrue(viewModel.editorSession!!.prefillInvalidated)
    }

    @Test
    fun openIgnoresNullAndReusesSessionForTheSamePackage() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost()
        val controller = controller(viewModel, host)

        controller.open(null)
        assertNull(viewModel.editorSession)
        assertEquals(0, host.refreshCount)

        controller.open(ITEM)
        val opened = viewModel.editorSession
        assertEquals(AppConfigEditorChip.PREFILL, opened!!.chip)
        assertEquals(1, host.refreshCount)

        controller.open(ITEM)
        assertSame(opened, viewModel.editorSession)
        assertEquals(2, host.refreshCount)
    }

    @Test
    fun openReplacesSessionWhenPackageChangesAndFallsBackWhenHostHasNoItem() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost()
        val controller = controller(viewModel, host)

        controller.open(ITEM)
        host.item = null
        controller.open(OTHER)

        assertEquals(OTHER.packageName, viewModel.editingPackageName)
        assertEquals(OTHER.packageName, viewModel.editorSession!!.draft.packageName)
        assertEquals(AppConfigEditorChip.PREFILL, viewModel.editorSession!!.chip)
    }

    @Test
    fun openSavedPackageIgnoresPrefillAndCanRestoreClosedDraft() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost(hasSaved = true)
        val restored = editorDraft(ITEM.packageName, "140")
        host.restoredDraft = restored
        val controller = controller(viewModel, host)

        controller.open(ITEM)

        assertNull(viewModel.editorSession!!.prefillSnapshot)
        assertEquals("140", viewModel.editorSession!!.draft.fontInput)
        assertEquals(AppConfigEditorChip.NONE, viewModel.editorSession!!.chip)
    }

    @Test
    fun openSavedPackageKeepsOpenedSessionWhenClosedDraftCannotBeRestored() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost(hasSaved = true)
        host.restoredDraft = null
        val controller = controller(viewModel, host)

        controller.open(ITEM)

        assertNull(viewModel.editorSession!!.prefillSnapshot)
        assertEquals(AppConfigEditorChip.NONE, viewModel.editorSession!!.chip)
        assertEquals("", viewModel.editorSession!!.draft.fontInput)
    }

    @Test
    fun updateAndResetDraftNoOpWithoutSessionThenMutateWhenOpen() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost()
        val controller = controller(viewModel, host)
        val next = editorDraft(ITEM.packageName, "140")

        controller.updateDraft(null)
        controller.updateDraft(next)
        controller.resetDraft()
        assertNull(viewModel.editorSession)

        controller.open(ITEM)
        controller.updateDraft(next)
        assertEquals(AppConfigEditorChip.UNSAVED, viewModel.editorSession!!.chip)
        assertEquals("140", viewModel.editorSession!!.draft.fontInput)

        controller.resetDraft()
        assertEquals(AppConfigEditorChip.NONE, viewModel.editorSession!!.chip)
        assertEquals("", viewModel.editorSession!!.draft.fontInput)
    }

    @Test
    fun refreshCloseAndSaveFeedbackFollowHostAndSessionBoundaries() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost()
        val controller = controller(viewModel, host)
        controller.open(ITEM)

        controller.refresh()
        assertEquals(1, host.appsLoadCount)

        controller.markSaved(null)
        assertFalse(viewModel.isEditingSaveFeedback)

        val draft = viewModel.editorSession!!.draft
        controller.markSaved(draft)
        assertTrue(viewModel.isEditingSaveFeedback)
        assertNull(viewModel.editorSession!!.prefillSnapshot)
        assertEquals(AppConfigEditorChip.NONE, viewModel.editorSession!!.chip)
        assertEquals(1, host.delayed.size)
        host.delayed.single().run()
        assertFalse(viewModel.isEditingSaveFeedback)

        controller.markSaved(draft)
        viewModel.isEditingSaveFeedback = false
        host.delayed.last().run()
        assertFalse(viewModel.isEditingSaveFeedback)

        controller.close()
        assertNull(viewModel.editorSession)
        assertNull(viewModel.editingPackageName)
    }

    @Test
    fun staleDiagnosticActionCannotTargetReplacementPackage() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost(hasSaved = true)
        val controller = controller(viewModel, host)
        controller.open(ITEM)
        val staleActions = controller.createState()!!.actions

        controller.open(OTHER)
        checkNotNull(staleActions.startFeedbackDiagnostic).invoke()

        assertNull(host.diagnosticDraft)
        assertEquals(0, host.unsavedFeedbackCount)
    }

    @Test
    fun diagnosticEntryBlocksUnsavedDraftAndResumesAfterSave() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost(hasSaved = true)
        val controller = controller(viewModel, host)
        controller.open(ITEM)
        controller.updateDraft(editorDraft(ITEM.packageName, "125"))

        val blockedState = controller.createState()!!
        val startDiagnostic = checkNotNull(blockedState.actions.startFeedbackDiagnostic)
        val initialRefreshCount = host.refreshCount
        startDiagnostic()
        assertNull(host.diagnosticDraft)
        assertEquals(1, host.unsavedFeedbackCount)
        assertTrue(host.refreshCount > initialRefreshCount)
        assertEquals(1, controller.createState()!!.unsavedFeedbackRequest)
        assertEquals(ConfigEditorDestination.MAIN, viewModel.editingDestination)

        val refreshCountBeforeSecondTap = host.refreshCount
        startDiagnostic()
        assertNull(host.diagnosticDraft)
        assertEquals(2, host.unsavedFeedbackCount)
        assertTrue(host.refreshCount > refreshCountBeforeSecondTap)
        assertEquals(2, controller.createState()!!.unsavedFeedbackRequest)
        assertEquals(0, host.saveCount)

        host.saveSucceeds = false
        blockedState.actions.save()
        assertTrue(controller.createState()!!.dirty)
        startDiagnostic()
        assertNull(host.diagnosticDraft)
        assertEquals(3, host.unsavedFeedbackCount)

        host.saveSucceeds = true
        blockedState.actions.save()
        val savedState = controller.createState()!!
        assertFalse(savedState.dirty)
        checkNotNull(savedState.actions.startFeedbackDiagnostic).invoke()

        assertEquals("125", host.diagnosticDraft!!.fontInput)
        assertEquals(3, host.unsavedFeedbackCount)
        assertEquals(2, host.saveCount)
        controller.updateDraft(editorDraft(ITEM.packageName, "130"))
        assertEquals(0, controller.createState()!!.unsavedFeedbackRequest)
    }

    @Test
    fun presentationActionsDelegateSaveCloseNavigateAndSideEffects() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost(hasSaved = true)
        val controller = controller(viewModel, host)
        controller.open(ITEM)
        val presented = controller.createState()!!
        val actions = presented.actions

        actions.navigate(ConfigEditorDestination.TYPEFACE)
        assertEquals(ConfigEditorDestination.TYPEFACE, viewModel.editingDestination)

        actions.showWechatDpiHelp()
        assertTrue(host.wechatHelpShown)

        actions.toggleScope()
        assertTrue(host.scopeToggled)

        actions.toggleDpisEnabled()
        assertFalse(host.requestedDpisEnabled!!)

        actions.startProcess()
        assertEquals(AppConfigProcessAction.START, host.processAction)

        checkNotNull(actions.startFeedbackDiagnostic).invoke()
        assertNotNull(host.diagnosticDraft)
        assertFalse(host.diagnosticDraft!!.dpisEnabled)
        assertEquals(0, host.unsavedFeedbackCount)

        host.saveSucceeds = false
        actions.save()
        assertFalse(viewModel.isEditingSaveFeedback)

        host.saveSucceeds = true
        actions.save()
        assertTrue(viewModel.isEditingSaveFeedback)

        actions.close()
        assertNull(viewModel.editorSession)
    }

    @Test
    fun delayedRuntimeSyncFailureWarnsForTheSavedAppAndKeepsTheSavedBaseline() {
        val viewModel = MainViewModel(emptyState())
        val host = RecordingHost()
        val controller = controller(viewModel, host)
        controller.open(ITEM)
        val edited = editorDraft(ITEM.packageName, "125")
        controller.updateDraft(edited)
        controller.createState()!!.actions.save()

        assertEquals("125", viewModel.editorSession!!.persistedBaseline.fontInput)
        assertTrue(viewModel.isEditingSaveFeedback)
        assertTrue(host.syncWarnings.isEmpty())

        host.syncCompletion!!.invoke(false)

        assertEquals(listOf(ITEM.packageName), host.syncWarnings)
        assertEquals(edited.fontInput, viewModel.editorSession!!.persistedBaseline.fontInput)
        assertTrue(viewModel.isEditingSaveFeedback)
    }

    @Test
    fun markSavedNoOpsWhenThereIsNoSession() {
        val viewModel = MainViewModel(emptyState())
        val controller = controller(viewModel, RecordingHost())

        controller.markSaved(editorDraft(ITEM.packageName, "125"))

        assertNull(viewModel.editorSession)
        assertFalse(viewModel.isEditingSaveFeedback)
    }

    private fun controller(
        viewModel: MainViewModel,
        host: RecordingHost,
    ) = ComposeAppEditorController(
        viewModel,
        host,
        ComposeAppEditorSaveWorkflow(
            persister = { _, _, _, _ ->
                host.saveCount++
                if (host.saveSucceeds) {
                    AppConfigSaveHandler.Result.success(0)
                } else {
                    AppConfigSaveHandler.Result.failure(0)
                }
            },
            effects = object : ComposeAppEditorSaveWorkflow.PostSaveEffects {
                override fun afterPersist(
                    result: AppConfigSaveHandler.Result,
                    item: AppListItem,
                    draft: EditorDraft,
                ) = result
                override fun showMessage(messageResId: Int) = Unit
                override fun showRuntimeSyncFailure(item: AppListItem) {
                    host.syncWarnings += item.packageName
                }
                override fun afterSuccessfulSave(
                    item: AppListItem,
                    draft: EditorDraft,
                    onRuntimeSyncComplete: (Boolean) -> Unit,
                ) {
                    host.syncCompletion = onRuntimeSyncComplete
                }
            },
        ),
    )

    private class RecordingHost(
        var hasSaved: Boolean = false,
    ) : ComposeAppEditorController.Host {
        var item: AppListItem? = ITEM
        var restoredDraft: EditorDraft? = null
        var refreshCount = 0
        var appsLoadCount = 0
        var wechatHelpShown = false
        var scopeToggled = false
        var requestedDpisEnabled: Boolean? = null
        var processAction: AppConfigProcessAction? = null
        var diagnosticDraft: EditorDraft? = null
        var unsavedFeedbackCount = 0
        var saveSucceeds = true
        var saveCount = 0
        var syncCompletion: ((Boolean) -> Unit)? = null
        val syncWarnings = mutableListOf<String>()
        val delayed = mutableListOf<Runnable>()

        override fun resolveEditorItem(packageName: String) = item?.takeIf { it.packageName == packageName }
        override fun hasSavedPackageConfig(packageName: String) = hasSaved
        override fun resolveGlobalPrefill(): TemplateConfigValue? = PREFILL
        override fun resolvePackageVersionName(packageName: String) = "1.2.3"
        override fun typefaceSelectorText(typefaceId: String?) = typefaceId ?: "default"
        override fun hookChainText(
            item: AppListItem,
            draft: EditorDraft,
        ) = "hook"
        override fun systemHooksEnabled() = true
        override fun automaticFontHookDomains() = setOf("android.widget.TextView")
        override fun restoreClosedDraft(item: AppListItem, draft: EditorDraft?) = restoredDraft
        override fun refreshEditor() { refreshCount++ }
        override fun requestAppsLoad() { appsLoadCount++ }
        override fun showWechatDpiHelp() { wechatHelpShown = true }
        override fun toggleScope(
            item: AppListItem,
            currentlySelected: Boolean,
            onSelected: Runnable,
            onDeselected: Runnable,
        ) {
            scopeToggled = true
        }
        override fun setDpisEnabled(packageName: String, enabled: Boolean): Boolean {
            requestedDpisEnabled = enabled
            return true
        }
        override fun executeProcessAction(
            item: AppListItem,
            action: AppConfigProcessAction,
        ) {
            processAction = action
        }
        override fun startFeedbackDiagnostic(item: AppListItem, draft: EditorDraft) {
            diagnosticDraft = draft
        }
        override fun showUnsavedDiagnosticFeedback() {
            unsavedFeedbackCount++
        }
        override fun postDelayed(delayMillis: Long, action: Runnable) {
            delayed += action
        }
    }

    private companion object {
        val PREFILL: TemplateConfigValue = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.relativeScale(87500),
            ViewportApplyMode.AUTO,
            125,
            FontApplyMode.FIELD_REWRITE,
            "serif",
            "resources_font",
        )
        val ITEM: AppListItem = app("Example", "com.example.app")
        val OTHER: AppListItem = app("Other", "com.example.other")

        fun emptyState() = MainUiState.initial(
            "",
            AppListFilterState.defaultState(),
            emptyList(),
            emptySet(),
        )

        fun editorDraft(packageName: String, fontInput: String) = EditorDraft(
            packageName, "", "", "", "relative_scale", fontInput,
            FontApplyMode.SYSTEM_EMULATION, null, null, ViewportApplyMode.OFF,
            false, false, "", true, true,
        )

        fun session(item: AppListItem, saved: Boolean) =
            io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorSession.open(item, saved, PREFILL)

        fun app(label: String, packageName: String) = AppListItem(
            label,
            packageName,
            false,
            true,
            null,
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            null,
            true,
            false,
            false,
            null,
        )
    }
}
