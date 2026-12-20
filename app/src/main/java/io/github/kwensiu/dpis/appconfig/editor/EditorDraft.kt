package io.github.kwensiu.dpis.appconfig.editor

import io.github.kwensiu.dpis.appconfig.AppConfigInput
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetType

/**
 * Cross-surface draft for the per-app editor. The editable viewport inputs remain independent so
 * switching target type never discards the inactive value.
 */
class EditorDraft(
    @JvmField val packageName: String,
    viewportInput: String?,
    viewportScaleInput: String?,
    viewportAbsoluteInput: String?,
    @JvmField val viewportMode: String,
    fontInput: String?,
    @JvmField val fontMode: String,
    @JvmField val selectedTypefaceId: String?,
    @JvmField val draftFontHookDomainsRaw: String?,
    viewportApplyMode: String?,
    @JvmField val fontHookDomainsResetRequested: Boolean,
    @JvmField val viewportApplyModeResetRequested: Boolean,
    wechatDpiInput: String?,
    @JvmField val scopeSelected: Boolean,
    @JvmField val dpisEnabled: Boolean,
) {
    @JvmField val viewportInput: String = viewportInput.orEmpty()
    @JvmField val viewportScaleInput: String = viewportScaleInput.orEmpty()
    @JvmField val viewportAbsoluteInput: String = viewportAbsoluteInput.orEmpty()
    @JvmField val fontInput: String = fontInput.orEmpty()
    @JvmField val viewportApplyMode: String = ViewportApplyMode.normalize(viewportApplyMode)
    @JvmField val wechatDpiInput: String = wechatDpiInput.orEmpty()

    fun viewportInputFor(targetType: String?): String = if (
        ViewportTargetType.ABSOLUTE_DP == ViewportTargetType.normalize(targetType)
    ) viewportAbsoluteInput else viewportScaleInput

    fun withViewportInput(targetType: String?, value: String?): EditorDraft {
        val normalized = ViewportTargetType.normalize(targetType)
        val scale = if (ViewportTargetType.ABSOLUTE_DP == normalized) viewportScaleInput else value.orEmpty()
        val absolute = if (ViewportTargetType.ABSOLUTE_DP == normalized) value.orEmpty() else viewportAbsoluteInput
        return copy(scale, absolute, normalized, fontInput, fontMode, selectedTypefaceId,
            draftFontHookDomainsRaw, viewportApplyMode, fontHookDomainsResetRequested,
            viewportApplyModeResetRequested, wechatDpiInput, scopeSelected, dpisEnabled)
    }

    fun withViewportMode(targetType: String?): EditorDraft = copy(
        viewportScaleInput, viewportAbsoluteInput, ViewportTargetType.normalize(targetType), fontInput,
        fontMode, selectedTypefaceId, draftFontHookDomainsRaw, viewportApplyMode,
        fontHookDomainsResetRequested, viewportApplyModeResetRequested, wechatDpiInput,
        scopeSelected, dpisEnabled,
    )

    fun withFontInput(value: String?): EditorDraft = copy(
        viewportScaleInput, viewportAbsoluteInput, viewportMode, value.orEmpty(), fontMode,
        selectedTypefaceId, draftFontHookDomainsRaw, viewportApplyMode, fontHookDomainsResetRequested,
        viewportApplyModeResetRequested, wechatDpiInput, scopeSelected, dpisEnabled,
    )

    fun withFontMode(value: String?): EditorDraft = copy(
        viewportScaleInput, viewportAbsoluteInput, viewportMode, fontInput,
        AppConfigInput.initialFontMode(value), selectedTypefaceId, draftFontHookDomainsRaw,
        viewportApplyMode, fontHookDomainsResetRequested, viewportApplyModeResetRequested,
        wechatDpiInput, scopeSelected, dpisEnabled,
    )

    fun withWechatDpiInput(value: String?): EditorDraft = copy(
        viewportScaleInput, viewportAbsoluteInput, viewportMode, fontInput, fontMode,
        selectedTypefaceId, draftFontHookDomainsRaw, viewportApplyMode, fontHookDomainsResetRequested,
        viewportApplyModeResetRequested, value.orEmpty(), scopeSelected, dpisEnabled,
    )

    fun withAdvancedConfig(
        typefaceId: String?, hookDomainsRaw: String?, applyMode: String?, hookDomainsReset: Boolean,
        applyModeReset: Boolean,
    ): EditorDraft = copy(viewportScaleInput, viewportAbsoluteInput, viewportMode, fontInput,
        fontMode, typefaceId, hookDomainsRaw, applyMode, hookDomainsReset, applyModeReset,
        wechatDpiInput, scopeSelected, dpisEnabled)

    fun cleared(): EditorDraft = copy("", "", ViewportTargetType.RELATIVE_SCALE, "",
        FontApplyMode.SYSTEM_EMULATION, null, null, ViewportApplyMode.OFF, true, true, "",
        scopeSelected, dpisEnabled)

    fun withScopeSelected(value: Boolean): EditorDraft = copy(viewportScaleInput,
        viewportAbsoluteInput, viewportMode, fontInput, fontMode, selectedTypefaceId,
        draftFontHookDomainsRaw, viewportApplyMode, fontHookDomainsResetRequested,
        viewportApplyModeResetRequested, wechatDpiInput, value, dpisEnabled)

    fun withDpisEnabled(value: Boolean): EditorDraft = copy(viewportScaleInput,
        viewportAbsoluteInput, viewportMode, fontInput, fontMode, selectedTypefaceId,
        draftFontHookDomainsRaw, viewportApplyMode, fontHookDomainsResetRequested,
        viewportApplyModeResetRequested, wechatDpiInput, scopeSelected, value)

    fun fontHookDomainsEditable(): Boolean =
        FontApplyMode.FIELD_REWRITE == FontApplyMode.normalize(fontMode)

    fun hasSameSavedConfig(other: EditorDraft?): Boolean {
        if (other == null || !hasSamePersistedConfig(other)) return false
        return fontHookDomainsResetRequested == other.fontHookDomainsResetRequested
            && viewportApplyModeResetRequested == other.viewportApplyModeResetRequested
    }

    /**
     * Package-config identity for editor chips. Reset-request flags are save commands, not
     * persisted configuration, so they must not make an emptied prefill look Unsaved.
     */
    fun hasSamePersistedConfig(other: EditorDraft?): Boolean = other != null
        && packageName == other.packageName
        && viewportScaleInput == other.viewportScaleInput
        && viewportAbsoluteInput == other.viewportAbsoluteInput
        && viewportMode == other.viewportMode
        && fontInput == other.fontInput
        && fontMode == other.fontMode
        && selectedTypefaceId == other.selectedTypefaceId
        && persistedFontHookDomainsRaw() == other.persistedFontHookDomainsRaw()
        && persistedViewportApplyMode() == other.persistedViewportApplyMode()
        && wechatDpiInput == other.wechatDpiInput

    private fun persistedFontHookDomainsRaw(): String? =
        if (fontHookDomainsResetRequested) null else draftFontHookDomainsRaw

    /**
     * Saving an empty viewport stores apply mode OFF. Leftover AUTO from a scale-only prefill
     * must not make that empty draft look Unsaved.
     */
    private fun persistedViewportApplyMode(): String {
        val spec = AppConfigInput.parseViewportTargetSpec(
            viewportInputFor(viewportMode),
            viewportMode,
        )
        return if (spec.isEnabled) viewportApplyMode else ViewportApplyMode.OFF
    }

    fun afterSuccessfulSave(): EditorDraft = copy(viewportScaleInput, viewportAbsoluteInput,
        viewportMode, fontInput, fontMode, selectedTypefaceId, draftFontHookDomainsRaw,
        viewportApplyMode, fontHookDomainsResetRequested, false, wechatDpiInput,
        scopeSelected, dpisEnabled)

    private fun copy(
        scaleInput: String, absoluteInput: String, nextViewportMode: String, nextFontInput: String,
        nextFontMode: String, nextTypefaceId: String?, nextHookDomains: String?,
        nextViewportApplyMode: String?, nextHookDomainsReset: Boolean,
        nextViewportModeReset: Boolean, nextWechatDpiInput: String, nextScopeSelected: Boolean,
        nextDpisEnabled: Boolean,
    ) = EditorDraft(packageName, viewportInputFor(nextViewportMode), scaleInput, absoluteInput,
        nextViewportMode, nextFontInput, nextFontMode, nextTypefaceId, nextHookDomains,
        nextViewportApplyMode, nextHookDomainsReset, nextViewportModeReset, nextWechatDpiInput,
        nextScopeSelected, nextDpisEnabled)

    companion object {
        @JvmStatic
        fun fromItem(item: AppListItem): EditorDraft {
            // A global prefill can retain a value for the inactive viewport mode. Its declared
            // target type is the editor selection; the resolved runtime spec alone is insufficient.
            val preferredTargetType = ViewportTargetType.normalize(item.viewportTargetType)
            val targetType = if (preferredTargetType != ViewportTargetType.OFF) {
                preferredTargetType
            } else {
                AppConfigInput.initialViewportTargetType(item.viewportTargetSpec)
            }
            val scaleInput = item.viewportScaleMilliPercent?.let {
                AppConfigInput.formatScaleMilliPercentInput(it)
            } ?: ""
            val absoluteInput = item.viewportWidthDp?.toString()
                ?: ""
            val viewportInput = if (targetType == ViewportTargetType.ABSOLUTE_DP) {
                absoluteInput
            } else {
                scaleInput
            }
            return EditorDraft(item.packageName, viewportInput, scaleInput, absoluteInput, targetType,
                item.fontScalePercent?.toString() ?: "", AppConfigInput.initialFontMode(item.fontMode),
                item.typefaceId, item.effectiveFontHookDomainsRaw(), item.viewportMode, false, false,
                item.wechatDpi?.toString() ?: "", item.inScope, item.dpisEnabled)
        }
    }
}
