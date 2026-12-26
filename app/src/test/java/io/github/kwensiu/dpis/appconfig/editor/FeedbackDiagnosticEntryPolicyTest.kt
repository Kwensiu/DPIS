package io.github.kwensiu.dpis.appconfig.editor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackDiagnosticEntryPolicyTest {
    @Test
    fun blocksBothUnsavedAndGlobalPrefillDraftsForBothEditorEntryPoints() {
        assertTrue(FeedbackDiagnosticEntryPolicy.shouldBlockForUnsavedChanges(AppConfigEditorChip.UNSAVED))
        assertTrue(FeedbackDiagnosticEntryPolicy.shouldBlockForUnsavedChanges(AppConfigEditorChip.PREFILL))
        assertFalse(FeedbackDiagnosticEntryPolicy.shouldBlockForUnsavedChanges(AppConfigEditorChip.NONE))
    }
}
