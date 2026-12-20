package io.github.kwensiu.dpis.fonts.hookdomain

import io.github.kwensiu.dpis.config.ConfigSnapshot
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageConfigSnapshot
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.hooks.HookDomainOverrideStore
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.SystemScopeCoordinator
import io.github.kwensiu.dpis.hooks.DebugFontOverride
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec

object Decision {
    @JvmStatic
    fun isHyperOsNativeFlutterEnabled(store: DpisConfigStore?, packageName: String?): Boolean {
        if (store == null || packageName.isNullOrBlank()) return false
        val fontScalePercent = store.getTargetFontScalePercent(packageName)
        return isHyperOsNativeFlutterEnabled(
            HookRuntimePolicy.fromEffectiveSystemHookState(
                store,
                SystemScopeCoordinator.resolveSystemHookEffectiveEnabled(store)
            ),
            packageName,
            store.getTargetViewportSpec(packageName),
            store.getTargetViewportApplyMode(packageName),
            if (store.isTargetDpisEnabled(packageName)) fontScalePercent else null,
            store.getTargetFontApplyMode(packageName),
            HookDomainOverrideStore(store).read(packageName),
        )
    }

    @JvmStatic
    fun isHyperOsNativeFlutterEnabled(
        snapshot: ConfigSnapshot?,
        packageConfig: PackageConfigSnapshot?
    ): Boolean {
        if (snapshot == null || packageConfig == null || !packageConfig.dpisEnabled) return false
        return isHyperOsNativeFlutterEnabled(
            HookRuntimePolicy.fromEffectiveSystemHookState(
                null,
                snapshot.isSystemServerHooksEnabled()
            ),
            packageConfig.packageName,
            packageConfig.targetViewportSpec,
            packageConfig.targetViewportMode,
            packageConfig.targetFontScalePercent,
            packageConfig.targetFontMode,
            packageConfig.hookDomainOverride,
        )
    }

    private fun isHyperOsNativeFlutterEnabled(
        policy: HookRuntimePolicy,
        packageName: String,
        targetViewportSpec: ViewportTargetSpec?,
        targetViewportMode: String?,
        targetFontScalePercent: Int?,
        targetFontMode: String?,
        hookDomainOverride: HookDomainOverride?,
    ): Boolean {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
                policy = policy,
                packageName = packageName,
                viewportConfigured = targetViewportSpec?.isEnabled == true,
                viewportMode = targetViewportMode,
                fontScaleActive = targetFontScalePercent != null && targetFontScalePercent > 0,
                fontMode = targetFontMode,
                flutterSettingsFontEnabled = false,
                hyperOsNativeFlutterEnabled = false,
                hookDomainOverride = hookDomainOverride,
                debugOverride = DebugFontOverride.none(),
            ),
        )
        return plan.hyperOsNativeFlutterEnabled
    }
}
