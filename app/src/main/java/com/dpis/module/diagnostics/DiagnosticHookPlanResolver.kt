package com.dpis.module.diagnostics

import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.ConfigSnapshotLoader
import com.dpis.module.config.ModulePackagePlan
import com.dpis.module.hooks.HookExecutionPlanner
import com.dpis.module.hooks.HookExecutionPlan
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.SystemScopeCoordinator
import com.dpis.module.runtime.application.AppProcessHookInstaller

/** Builds diagnostic route evidence from the effective system-scope state. */
object DiagnosticHookPlanResolver {
    @JvmStatic
    fun resolve(
        store: DpisConfigStore?,
        packageName: String?,
    ): HookExecutionPlan? = resolveForEffectiveSystemHooks(
        store,
        packageName,
        store?.let(SystemScopeCoordinator::resolveSystemHookEffectiveEnabled) ?: false,
    )

    @JvmStatic
    fun resolveForEffectiveSystemHooks(
        store: DpisConfigStore?,
        packageName: String?,
        effectiveSystemHooksEnabled: Boolean,
    ): HookExecutionPlan? {
        if (store == null || packageName.isNullOrBlank()) return null
        val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
        return HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
                policy = HookRuntimePolicy.fromEffectiveSystemHookState(store, effectiveSystemHooksEnabled),
                packageName = packageName,
                viewportConfigured = packagePlan.viewportConfigured,
                viewportMode = packagePlan.targetViewportMode,
                fontScaleActive = packagePlan.fontScaleActive,
                fontMode = packagePlan.targetFontMode,
                flutterSettingsFontEnabled = packagePlan.flutterSettingsFontEnabled,
                hyperOsNativeFlutterEnabled = packagePlan.hyperOsNativeFlutterFontEnabled,
                hookDomainOverride = packagePlan.hookDomainOverride,
                debugOverride = AppProcessHookInstaller.resolveDebugFontOverrideForPackage(packageName),
            ),
        )
    }
}
