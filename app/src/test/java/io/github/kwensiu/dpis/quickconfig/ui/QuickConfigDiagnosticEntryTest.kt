package io.github.kwensiu.dpis.quickconfig.ui

import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorChip
import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorSession
import io.github.kwensiu.dpis.appconfig.editor.ComposeAppEditorSaveWorkflow
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickConfigDiagnosticEntryTest {
    @Test
    fun retainedDiagnosticActionBlocksUntilSaveSucceedsAndDoesNotWriteAgain() {
        val item = AppListItem(
            "Target", PACKAGE, false, false, null, ViewportApplyMode.AUTO, null, null,
            false, false, false, null,
        )
        val baseline = draft("100")
        val edited = draft("125")
        var editorSession = AppConfigEditorSession(baseline, null, baseline, false)
            .withDraft(edited)
        var saveSucceeds = false
        var writes = 0
        var diagnosticDraft: EditorDraft? = null
        var blocked = 0
        val entry = QuickConfigDiagnosticEntry(
            currentChip = { editorSession.chip },
            currentDraft = { editorSession.draft },
            currentPackage = { editorSession.draft.packageName },
            expectedPackage = PACKAGE,
            onBlocked = { blocked++ },
            onStart = { diagnosticDraft = it },
        )
        val save = ComposeAppEditorSaveWorkflow(
            persister = ComposeAppEditorSaveWorkflow.Persister { _, _, _, _ ->
                writes++
                if (saveSucceeds) AppConfigSaveHandler.Result.success(0)
                else AppConfigSaveHandler.Result.failure(1)
            },
            effects = object : ComposeAppEditorSaveWorkflow.PostSaveEffects {
                override fun afterPersist(result: AppConfigSaveHandler.Result, item: AppListItem, draft: EditorDraft) = result
                override fun showMessage(messageResId: Int) = Unit
                override fun afterSuccessfulSave(
                    item: AppListItem,
                    draft: EditorDraft,
                    onRuntimeSyncComplete: (Boolean) -> Unit,
                ) {
                    editorSession = editorSession.withDraft(draft).afterSave()
                    onRuntimeSyncComplete(true)
                }
                override fun showRuntimeSyncFailure(item: AppListItem) = Unit
            },
        )

        entry.start(edited)
        assertEquals(1, blocked)
        assertEquals(0, writes)
        assertNull(diagnosticDraft)

        assertFalse(save.save(item, edited))
        entry.start(edited)
        assertEquals(2, blocked)
        assertEquals(1, writes)
        assertNull(diagnosticDraft)

        saveSucceeds = true
        assertTrue(save.save(item, edited))
        editorSession = editorSession.withScopeSelected(true)
        entry.start(edited)
        assertEquals(2, blocked)
        assertEquals(2, writes)
        assertTrue(diagnosticDraft === editorSession.draft)
        assertTrue(diagnosticDraft!!.scopeSelected)
        assertEquals(AppConfigEditorChip.NONE, editorSession.chip)
        val startedDraft = diagnosticDraft

        val otherPackage = "com.example.other"
        val otherPackageDraft = draft("100", otherPackage)
        editorSession = AppConfigEditorSession(otherPackageDraft, null, otherPackageDraft, false)
        entry.start(edited)
        assertEquals(3, blocked)
        assertTrue(diagnosticDraft === startedDraft)
        assertFalse(diagnosticDraft === editorSession.draft)
    }

    private fun draft(font: String, packageName: String = PACKAGE) = EditorDraft(
        packageName,
        "",
        "",
        "",
        ViewportTargetType.RELATIVE_SCALE,
        font,
        "system",
        null,
        null,
        ViewportApplyMode.AUTO,
        false,
        false,
        "",
        false,
        true,
    )

    private companion object {
        const val PACKAGE = "com.example.quickconfig"
    }
}
