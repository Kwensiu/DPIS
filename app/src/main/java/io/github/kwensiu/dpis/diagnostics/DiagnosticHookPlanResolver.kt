package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.ConfigSnapshotLoader
import io.github.kwensiu.dpis.config.ModulePackagePlan
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.SystemScopeCoordinator
import io.github.kwensiu.dpis.runtime.application.AppProcessHookInstaller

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
