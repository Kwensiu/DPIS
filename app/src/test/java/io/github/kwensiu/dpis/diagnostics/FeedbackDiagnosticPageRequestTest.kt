package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedbackDiagnosticPageRequestTest {
    @Test
    fun keepsTargetIdentityForRestore() {
        val item = AppListItem(
            "App",
            "com.example.app",
            true,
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
        val request = FeedbackDiagnosticPageRequest(item, EditorDraft.fromItem(item), "1.2.3")
        assertEquals("com.example.app", request.item.packageName)
        assertEquals("com.example.app", request.draft.packageName)
        assertEquals("1.2.3", request.versionName)
    }
}
