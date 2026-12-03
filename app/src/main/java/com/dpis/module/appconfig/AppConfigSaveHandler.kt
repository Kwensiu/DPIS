package com.dpis.module.appconfig

import com.dpis.module.R
import com.dpis.module.applist.AppListItem
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.PackageConfigValue
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.fonts.hookdomain.FontHookDomainPresentation
import com.dpis.module.fonts.hookdomain.FontHookDomainPropertySyncer
import com.dpis.module.hooks.HookDomainOverrideStore
import com.dpis.module.viewport.EffectiveModeResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.ViewportTargetType

class AppConfigSaveHandler internal constructor(
    private val publishFontHookDomains: (String?, DpisConfigStore?) -> Unit,
) {
    constructor() : this(Companion::publishFontHookDomainsAfterSave)

    fun saveResolved(
        item: AppListItem,
        viewportTargetSpec: ViewportTargetSpec?,
        viewportTargetType: String?,
        currentViewportApplyMode: String?,
        viewportApplyModeResetRequested: Boolean,
        fontScalePercent: Int?,
        fontMode: String?,
        selectedTypefaceId: String?,
        draftFontHookDomainsRaw: String?,
        fontHookDomainsResetRequested: Boolean,
        viewportScaleInput: String?,
        viewportAbsoluteInput: String?,
        systemHooksEnabled: Boolean,
        store: DpisConfigStore?,
        onChanged: Runnable?
    ): Result {
        if (store == null) {
            return Result.Companion.failure(R.string.status_save_requires_init)
        }
        try {
            val identity = store.packageIdentity(item.packageName)
            val originalPackageConfig = store.readPackageConfig(identity)
            val viewportApplyMode: String? = resolveViewportApplyModeForSave(
                store, item.packageName, currentViewportApplyMode,
                viewportApplyModeResetRequested, viewportTargetSpec
            )
            val viewportEmulationIneffective =
                viewportTargetSpec != null && viewportTargetSpec.isEnabled()
                        && ViewportApplyMode.SYSTEM == ViewportApplyMode.normalize(viewportApplyMode)
                        && (ViewportApplyMode.SYSTEM != EffectiveModeResolver.resolveViewportMode(
                    viewportApplyMode,
                    systemHooksEnabled
                ))
            val fontEmulationIneffective =
                fontScalePercent != null && FontApplyMode.SYSTEM_EMULATION == FontApplyMode.normalize(
                    fontMode
                )
                        && (FontApplyMode.SYSTEM_EMULATION != EffectiveModeResolver.resolveFontMode(
                    fontMode,
                    systemHooksEnabled
                ))
            val emulationRequestedWithoutSystemScope =
                viewportEmulationIneffective || fontEmulationIneffective
            val packageConfig = packageConfigValueForSave(
                viewportTargetSpec,
                viewportTargetType,
                viewportApplyMode,
                fontScalePercent,
                fontMode,
                selectedTypefaceId,
                draftFontHookDomainsRaw,
                fontHookDomainsResetRequested,
                originalPackageConfig,
            )
            var saved = store.writePackageConfig(identity, packageConfig)
            if (viewportTargetSpec == null || !viewportTargetSpec.isEnabled()) {
                saved = store.setTargetViewportTypeDraft(
                    item.packageName,
                    DraftSavePolicy.viewportTargetTypeForSave(viewportTargetType),
                ) && saved
            } else {
                saved = saveInactiveViewportDraft(
                    store,
                    item.packageName,
                    viewportTargetSpec,
                    viewportScaleInput,
                    viewportAbsoluteInput,
                ) && saved
            }
            val convertingPrefillPreview = item.previewFromGlobalPrefill
            if (isDefaultPackageState(item, store) && !convertingPrefillPreview) {
                saved = store.clearTargetPackageConfig(item.packageName) && saved
            } else if (!convertingPrefillPreview) {
                saved = store.prunePackageIfOnlyDefaultConfigRemains(item.packageName) && saved
            } else if (isDefaultPackageState(item, store)) {
                saved = store.setTargetViewportTypeDraft(
                    item.packageName,
                    DraftSavePolicy.viewportTargetTypeForSave(viewportTargetType),
                ) && saved
            }
            if (!saved) {
                return Result.Companion.failure(R.string.system_settings_save_failed)
            }
            publishFontHookDomains(item.packageName, store)
            if (onChanged != null) {
                onChanged.run()
            }
            val hint = if (emulationRequestedWithoutSystemScope) {
                R.string.system_mode_requires_system_scope_hint
            } else {
                0
            }
            return Result.Companion.success(hint)
        } catch (exception: NumberFormatException) {
            return Result.Companion.failure(R.string.status_save_invalid)
        }
    }

    class Result private constructor(@JvmField val success: Boolean, @JvmField val messageResId: Int) {
        companion object {
            @JvmStatic
            fun success(messageResId: Int): Result {
                return Result(true, messageResId)
            }

            @JvmStatic
            fun failure(messageResId: Int): Result {
                return Result(false, messageResId)
            }
        }
    }

    private class ViewportDraftValue(val valid: Boolean, val value: Int?) {
        companion object {
            fun valid(value: Int?): ViewportDraftValue {
                return ViewportDraftValue(true, value)
            }

            fun invalid(): ViewportDraftValue {
                return ViewportDraftValue(false, null)
            }
        }
    }

    companion object {
        @JvmStatic
        fun persistPreviewOnlyConfig(
            store: DpisConfigStore?,
            item: AppListItem?,
            draftFontHookDomainsRaw: String?,
            fontHookDomainsResetRequested: Boolean
        ): Boolean {
            if (store == null || item == null) {
                return true
            }
            if (fontHookDomainsResetRequested) {
                return HookDomainOverrideStore(store).restoreRecommended(item.packageName)
            }
            if (draftFontHookDomainsRaw == null) {
                return true
            }
            val normalizedRaw = FontHookDomainPresentation
                .forAutomaticDomainsRaw(draftFontHookDomainsRaw)
                .normalizedRawOrNull()
            if (normalizedRaw == null) {
                return HookDomainOverrideStore(store).restoreRecommended(item.packageName)
            }
            return store.setPackageFontHookDomainsRaw(item.packageName, normalizedRaw)
        }

        private fun packageConfigValueForSave(
            viewportTargetSpec: ViewportTargetSpec?,
            viewportTargetType: String?,
            viewportApplyMode: String?,
            fontScalePercent: Int?,
            fontMode: String?,
            selectedTypefaceId: String?,
            draftFontHookDomainsRaw: String?,
            fontHookDomainsResetRequested: Boolean,
            originalPackageConfig: PackageConfigValue?
        ): PackageConfigValue {
            val original = originalPackageConfig ?: PackageConfigValue.EMPTY
            val normalizedViewportSpec = viewportTargetSpec ?: ViewportTargetSpec.off()
            var savedViewportType = if (normalizedViewportSpec.isEnabled())
                normalizedViewportSpec.type()
            else
                ViewportTargetType.OFF
            var savedViewportMode = DraftSavePolicy.viewportApplyModeForSave(
                viewportApplyMode,
                normalizedViewportSpec,
            )
            var savedFontMode = if (fontScalePercent != null)
                FontApplyMode.normalize(fontMode)
            else
                DraftSavePolicy.fontApplyModeForSave(fontMode)
            if (savedViewportType != ViewportTargetType.ABSOLUTE_DP) {
                savedViewportType = ViewportTargetType.OFF
            }
            if (savedViewportMode != ViewportApplyMode.SYSTEM && savedViewportMode != ViewportApplyMode.COMPAT) {
                savedViewportMode = ViewportApplyMode.OFF
            }
            if (savedFontMode != FontApplyMode.FIELD_REWRITE) {
                savedFontMode = FontApplyMode.OFF
            }
            return PackageConfigValue(
                normalizedViewportSpec,
                savedViewportType,
                savedViewportMode,
                fontScalePercent,
                savedFontMode,
                selectedTypefaceId,
                fontHookDomainsRawForSave(
                    draftFontHookDomainsRaw,
                    fontHookDomainsResetRequested,
                    original.fontHookDomainsRaw(),
                ),
                original.dpisEnabled(),
                original.wechatDpi(),
            )
        }

        private fun fontHookDomainsRawForSave(
            draftFontHookDomainsRaw: String?,
            fontHookDomainsResetRequested: Boolean,
            currentFontHookDomainsRaw: String?,
        ): String? {
            if (fontHookDomainsResetRequested) return null
            if (draftFontHookDomainsRaw == null) return currentFontHookDomainsRaw
            return FontHookDomainPresentation
                .forAutomaticDomainsRaw(draftFontHookDomainsRaw)
                .normalizedRawOrNull()
        }

        private fun publishFontHookDomainsAfterSave(packageName: String?, store: DpisConfigStore?) {
            if (store == null) return
            val override = HookDomainOverrideStore(store).read(packageName)
            if (override.customPathEnabled) {
                FontHookDomainPropertySyncer.publishTargetAsync(
                    packageName,
                    override.enabledKnownDomains,
                    store.packageConfigOwnerUserId(),
                )
                return
            }
            FontHookDomainPropertySyncer.clearTargetAsync(
                packageName,
                store.packageConfigOwnerUserId(),
            )
        }

        private fun isDefaultPackageState(item: AppListItem?, store: DpisConfigStore?): Boolean {
            if (item == null || store == null || !store.isTargetDpisEnabled(item.packageName)) {
                return false
            }
            return !store.getTargetViewportSpec(item.packageName).isEnabled() &&
                store.getTargetFontScalePercent(item.packageName) == null &&
                FontApplyMode.FIELD_REWRITE != FontApplyMode.normalize(
                    store.getTargetFontApplyMode(item.packageName),
                ) && store.getTargetTypefaceId(item.packageName) == null &&
                store.getTargetFontHookDomainsRaw(item.packageName) == null &&
                store.getWechatDpi(item.packageName) == null
        }

        @JvmStatic
        fun resolveViewportApplyModeForSave(
            store: DpisConfigStore?,
            packageName: String?,
            itemViewportMode: String?,
            viewportApplyModeResetRequested: Boolean,
            viewportTargetSpec: ViewportTargetSpec?,
        ): String? {
            if (viewportTargetSpec == null || !viewportTargetSpec.isEnabled()) return ViewportApplyMode.OFF
            if (viewportApplyModeResetRequested) return ViewportApplyMode.OFF
            val draftMode = ViewportApplyMode.normalize(itemViewportMode)
            if (ViewportApplyMode.isEnabled(draftMode)) return draftMode
            val persistedMode = if (store != null && packageName != null)
                store.getTargetViewportApplyMode(packageName)
            else
                ViewportApplyMode.OFF
            return if (ViewportApplyMode.isEnabled(persistedMode)) persistedMode else ViewportApplyMode.AUTO
        }

        private fun saveInactiveViewportDraft(
            store: DpisConfigStore?,
            packageName: String?,
            activeSpec: ViewportTargetSpec?,
            viewportScaleInput: String?,
            viewportAbsoluteInput: String?,
        ): Boolean {
            if (store == null || packageName.isNullOrBlank() || activeSpec == null || !activeSpec.isEnabled()) return true
            if (activeSpec.isRelativeScale()) {
                val draft = parseViewportWidthDraft(viewportAbsoluteInput)
                if (!draft.valid) return true
                return store.setTargetViewportWidthDraft(packageName, draft.value)
            }
            if (activeSpec.isAbsoluteDp()) {
                val draft = parseViewportScaleMilliPercentDraft(viewportScaleInput)
                if (!draft.valid) return true
                return store.setTargetViewportScaleMilliPercentDraft(packageName, draft.value)
            }
            return true
        }

        private fun parseViewportWidthDraft(rawInput: String?): ViewportDraftValue {
            val raw = rawInput?.trim() ?: ""
            if (raw.isEmpty()) return ViewportDraftValue.valid(null)
            val value = AppConfigInput.parsePositiveIntOrNull(raw)
            return if (value != null) ViewportDraftValue.valid(value) else ViewportDraftValue.invalid()
        }

        private fun parseViewportScaleMilliPercentDraft(rawInput: String?): ViewportDraftValue {
            val raw = rawInput?.trim() ?: ""
            if (raw.isEmpty()) return ViewportDraftValue.valid(null)
            val value = AppConfigInput.parseViewportScaleMilliPercentOrNull(raw)
            return if (value != null) ViewportDraftValue.valid(value) else ViewportDraftValue.invalid()
        }
    }
}
