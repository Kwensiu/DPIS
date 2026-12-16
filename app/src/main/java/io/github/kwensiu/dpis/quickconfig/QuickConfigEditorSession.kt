package io.github.kwensiu.dpis.quickconfig

import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorSession
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.ui.ConfigEditorDestination

/**
 * In-memory Quick Config editing session retained only across Activity configuration changes.
 * Closing the Activity still discards the draft instead of turning it into persisted config.
 */
internal class QuickConfigEditorSession @JvmOverloads constructor(
    @JvmField val item: AppListItem?,
    @JvmField val draft: EditorDraft,
    savedDraft: EditorDraft?,
    destination: ConfigEditorDestination?,
    @JvmField val editorSession: AppConfigEditorSession? = null,
) {
    @JvmField val savedDraft: EditorDraft = savedDraft ?: draft
    @JvmField val destination: ConfigEditorDestination = destination ?: ConfigEditorDestination.MAIN
}
