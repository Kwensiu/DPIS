package io.github.kwensiu.dpis.runtime.systemserver

import io.github.kwensiu.dpis.hooks.HookRuntimePolicy

object MutationPolicy {
    @JvmStatic
    fun shouldApplyPreProceedMutations(entryName: String?): Boolean =
        EntryRoute.isPreProceedMutationEntry(entryName)

    @JvmStatic
    fun shouldApplyMutationField(entryName: String?, field: MutationField?): Boolean {
        return field != null && when (field) {
            MutationField.VIEWPORT -> true
            MutationField.FONT_SCALE -> EntryRoute.isLaunchOnlyMutationEntry(entryName)
        }
        // Keep this package-neutral. Hook domains express user intent; this
        // field policy decides where a requested mutation can safely write.
        //
        // FONT_SCALE is launch-only on purpose. Writing Configuration.fontScale
        // during config-dispatch (updateReportedConfigurationAndSend) flips
        // CONFIG_FONT_SCALE and triggers an Activity relaunch, which is worse
        // than leaving the running config untouched. The accepted tradeoff is a
        // runtime base/target split: scaledDensity reaches the target via the
        // app-process resources_font read path, while Configuration.fontScale
        // stays at the system base on later dispatches. Apps that need both
        // values consistent should use compat mode (it unifies them on the
        // app-process read path without going through config-dispatch). See
        // docs/font-routing.md "Why FONT_SCALE is launch-only".
    }

    @JvmStatic
    fun shouldApplyPostProceedMutations(entryName: String?): Boolean =
        EntryRoute.isPostProceedMutationEntry(entryName)

    @JvmStatic
    fun shouldInstallTarget(entryName: String?, safeModeEnabled: Boolean): Boolean {
        return !safeModeEnabled || EntryRoute.isLowRiskSystemServerEntry(entryName)
        // Safe mode keeps only the lowest-risk system_server entry.
    }

    @JvmStatic
    fun shouldInstallSystemServerHooks(
        processName: String?,
        packageName: String?,
        policy: HookRuntimePolicy?,
    ): Boolean {
        return HostProcess.isSystemServer(processName, packageName) && (policy == null || policy.systemServerHooksEnabled)
    }
}
