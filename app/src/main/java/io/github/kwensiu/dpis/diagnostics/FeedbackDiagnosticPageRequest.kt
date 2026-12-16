package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem

/** Inputs needed to rebuild the diagnostic page after a configuration change. */
data class FeedbackDiagnosticPageRequest(
    val item: AppListItem,
    val draft: EditorDraft,
    val versionName: String,
)
