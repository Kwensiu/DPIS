package io.github.kwensiu.dpis.appconfig.editor

/** Keeps the diagnostic-entry gate independent from Compose and Activity details. */
internal object FeedbackDiagnosticEntryPolicy {
    fun shouldBlockForUnsavedChanges(chip: AppConfigEditorChip): Boolean =
        chip == AppConfigEditorChip.UNSAVED || chip == AppConfigEditorChip.PREFILL
}
