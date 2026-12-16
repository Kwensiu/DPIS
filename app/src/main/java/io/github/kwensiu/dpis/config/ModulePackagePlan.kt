package io.github.kwensiu.dpis.config

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec

class ModulePackagePlan private constructor(
    @JvmField val packageName: String?,
    targetViewportSpec: ViewportTargetSpec?,
    @JvmField val targetViewportMode: String?,
    @JvmField val targetFontScalePercent: Int?,
    @JvmField val targetFontMode: String?,
    @JvmField val targetTypefaceId: String?,
    @JvmField val targetDpisEnabled: Boolean,
    @JvmField val viewportConfigured: Boolean,
    @JvmField val fontScaleActive: Boolean,
    @JvmField val typefaceActive: Boolean,
    @JvmField val flutterSettingsFontEnabled: Boolean,
    @JvmField val hyperOsNativeFlutterFontEnabled: Boolean,
    hookDomainOverride: HookDomainOverride?,
) {
    @JvmField val targetViewportSpec = targetViewportSpec ?: ViewportTargetSpec.off()
    @JvmField val hookDomainOverride = hookDomainOverride ?: HookDomainOverride.automatic()


    fun shouldInstallHooks(executionPlan: HookExecutionPlan): Boolean =
        targetDpisEnabled && (
            executionPlan.viewportEnabled ||
                executionPlan.resolvedFontMode != "off" ||
                typefaceActive
            )

    fun shouldInstallLegacyHooks(executionPlan: HookExecutionPlan): Boolean =
        targetDpisEnabled && (
            executionPlan.viewportEnabled ||
                typefaceActive ||
                fontScaleActive
            )
    fun withoutViewportRoute(): ModulePackagePlan = create(
        packageName,
        ViewportTargetSpec.off(),
        ViewportApplyMode.OFF,
        targetFontScalePercent,
        targetFontMode,
        targetTypefaceId,
        targetDpisEnabled,
        false,
        fontScaleActive,
        typefaceActive,
        flutterSettingsFontEnabled,
        hyperOsNativeFlutterFontEnabled,
        hookDomainOverride,
    )


    fun targetViewportWidthDp(): Int? =
        if (targetViewportSpec.isAbsoluteDp()) targetViewportSpec.absoluteWidthDp() else null

    companion object {
        @JvmStatic
        fun resolve(snapshot: ConfigSnapshot?, packageName: String?): ModulePackagePlan {
            if (snapshot == null || packageName.isNullOrBlank() || !snapshot.isConfigured(packageName)) {
                return inactive(packageName)
            }
            val config = snapshot.getPackage(packageName) ?: return inactive(packageName)
            val viewport = config.targetViewportSpec
            val fontScale = config.targetFontScalePercent
            val typeface = config.targetTypefaceId
            val fontScaleActive =
                fontScale != null && fontScale > 0 &&
                    FontApplyMode.isEnabled(config.targetFontMode)
            val typefaceActive = !typeface.isNullOrBlank()
            val flutterSettings = config.flutterFontHookEnabled && config.flutterSettingsFontHookEnabled
            val hyperOs = config.flutterFontHookEnabled && config.hyperOsFlutterFontHookEnabled
            return create(
                packageName,
                viewport,
                config.targetViewportMode,
                fontScale,
                config.targetFontMode,
                typeface,
                config.dpisEnabled,
                viewport.isEnabled(),
                fontScaleActive,
                typefaceActive,
                flutterSettings,
                hyperOs,
                config.hookDomainOverride,
            )
        }

        private fun inactive(packageName: String?) = create(
            packageName,
            ViewportTargetSpec.off(),
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            null,
            false,
            false,
            false,
            false,
            false,
            false,
            HookDomainOverride.automatic(),
        )

        private fun create(
            packageName: String?,
            viewport: ViewportTargetSpec?,
            viewportMode: String?,
            fontScale: Int?,
            fontMode: String?,
            typeface: String?,
            dpisEnabled: Boolean,
            viewportConfigured: Boolean,
            fontScaleActive: Boolean,
            typefaceActive: Boolean,
            flutterSettings: Boolean,
            hyperOs: Boolean,
            override: HookDomainOverride?,
        ) = ModulePackagePlan(
            packageName,
            viewport,
            viewportMode,
            fontScale,
            fontMode,
            typeface,
            dpisEnabled,
            viewportConfigured,
            fontScaleActive,
            typefaceActive,
            flutterSettings,
            hyperOs,
            override,
        )
    }
}
