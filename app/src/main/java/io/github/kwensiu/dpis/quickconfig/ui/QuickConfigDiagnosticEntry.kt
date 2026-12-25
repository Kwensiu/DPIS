package io.github.kwensiu.dpis.quickconfig.ui

import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorChip
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.appconfig.editor.FeedbackDiagnosticEntryPolicy

/** Resolves the live Quick Config session state when a retained editor action is invoked. */
internal class QuickConfigDiagnosticEntry(
    private val currentChip: () -> AppConfigEditorChip?,
    private val currentDraft: () -> EditorDraft? = { null },
    private val currentPackage: () -> String? = { null },
    private val expectedPackage: String? = null,
    private val onBlocked: () -> Unit,
    private val onStart: (EditorDraft) -> Unit,
) {
    fun start(draft: EditorDraft) {
        if (expectedPackage != null && currentPackage() != expectedPackage) {
            onBlocked()
        } else if (currentChip()?.let(FeedbackDiagnosticEntryPolicy::shouldBlockForUnsavedChanges) == true) {
            onBlocked()
        } else {
            onStart(currentDraft() ?: draft)
        }
    }
}
