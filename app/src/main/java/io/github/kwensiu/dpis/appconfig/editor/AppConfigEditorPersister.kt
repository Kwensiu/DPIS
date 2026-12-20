package io.github.kwensiu.dpis.appconfig.editor

import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec

/**
 * Maps a parsed editor draft onto [AppConfigSaveHandler.saveResolved].
 *
 * Store and system-hook availability stay on the caller so main workspace and
 * Quick Config can share persist without sharing post-save effects.
 */
class AppConfigEditorPersister(
    private val saveHandler: AppConfigSaveHandler,
    private val systemHooksEnabled: () -> Boolean,
    private val xposedConfigReady: () -> Boolean,
    private val configStore: () -> DpisConfigStore?,
) : ComposeAppEditorSaveWorkflow.Persister {
    override fun persist(
        item: AppListItem,
        draft: EditorDraft,
        viewport: ViewportTargetSpec,
        fontPercent: Int?,
    ): AppConfigSaveHandler.Result {
        if (!xposedConfigReady()) {
            return AppConfigSaveHandler.Result.failure(R.string.system_settings_save_failed)
        }
        return saveHandler.saveResolved(
            item,
            viewport,
            draft.viewportMode,
            draft.viewportApplyMode,
            draft.viewportApplyModeResetRequested,
            fontPercent,
            draft.fontMode,
            draft.selectedTypefaceId,
            draft.draftFontHookDomainsRaw,
            draft.fontHookDomainsResetRequested,
            draft.viewportScaleInput,
            draft.viewportAbsoluteInput,
            systemHooksEnabled(),
            configStore(),
            null,
        )
    }
}
