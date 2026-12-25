package io.github.kwensiu.dpis.appconfig.editor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackDiagnosticEntryPolicyTest {
    @Test
    fun blocksOnlyUnsavedDraftsForBothEditorEntryPoints() {
        assertTrue(FeedbackDiagnosticEntryPolicy.shouldBlockForUnsavedChanges(AppConfigEditorChip.UNSAVED))
        assertFalse(FeedbackDiagnosticEntryPolicy.shouldBlockForUnsavedChanges(AppConfigEditorChip.NONE))
        assertFalse(FeedbackDiagnosticEntryPolicy.shouldBlockForUnsavedChanges(AppConfigEditorChip.PREFILL))
    }
}
