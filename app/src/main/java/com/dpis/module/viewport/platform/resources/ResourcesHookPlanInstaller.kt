package com.dpis.module.viewport.platform.resources

import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.hooks.HookExecutionPlan
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.HookCapabilities
import com.dpis.module.runtime.probe.DebugPackageOverride
import com.dpis.module.runtime.resources.ResourcesReadHookPolicy
import com.dpis.module.viewport.platform.resources.impl.ResourcesImplHookInstaller
import com.dpis.module.viewport.platform.resources.manager.ResourcesManagerHooker
import com.dpis.module.viewport.platform.resources.read.ResourcesReadHooker

internal object ResourcesHookPlanInstaller {
    private const val PROP_DISABLE_RESOURCES_MANAGER_PACKAGE =
        "debug.dpis.viewport.disable_resources_manager_package"
    private const val PROP_DISABLE_RESOURCES_IMPL_PACKAGE =
        "debug.dpis.viewport.disable_resources_impl_package"
    private const val PROP_DISABLE_RESOURCES_READ_PACKAGE =
        "debug.dpis.viewport.disable_resources_read_package"
    private const val PROP_DISABLE_DISPLAY_READ_PACKAGE =
        "debug.dpis.viewport.disable_display_read_package"

    fun install(
        plan: HookExecutionPlan,
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: HookCapabilities,
        viewportHandlingEnabled: Boolean,
    ) {
        dispatch(
            plan = plan,
            packageName = packageName,
            viewportHandlingEnabled = viewportHandlingEnabled,
            isDebugPropertyPackageMatch = DebugPackageOverride::matches,
            installResourcesManager = { enabled ->
                ResourcesManagerHooker.install(
                    xposed,
                    packageName,
                    store,
                    policy,
                    apiCapabilities,
                    enabled,
                )
            },
            installResourcesImpl = { enabled ->
                ResourcesImplHookInstaller.install(
                    xposed,
                    packageName,
                    store,
                    policy,
                    apiCapabilities,
                    enabled,
                )
            },
            installResourcesRead = { readPolicy ->
                ResourcesReadHooker.install(
                    xposed,
                    packageName,
                    store,
                    policy,
                    readPolicy,
                    apiCapabilities,
                )
            },
            log = DpisLog::i,
        )
    }

    internal fun dispatch(
        plan: HookExecutionPlan,
        packageName: String?,
        viewportHandlingEnabled: Boolean,
        isDebugPropertyPackageMatch: (String, String?) -> Boolean,
        installResourcesManager: (Boolean) -> Unit,
        installResourcesImpl: (Boolean) -> Unit,
        installResourcesRead: (ResourcesReadHookPolicy) -> Unit,
        log: (String) -> Unit,
    ) {
        if (!plan.resourcesHooksEnabled) return

        if (!plan.resourcesWriteHooksEnabled) {
            log("Resources write hooks skipped: package=$packageName")
        } else if (isDebugPropertyPackageMatch(
                PROP_DISABLE_RESOURCES_MANAGER_PACKAGE,
                packageName,
            )
        ) {
            log("ResourcesManager hook skipped by debug property for $packageName")
        } else {
            installResourcesManager(viewportHandlingEnabled)
        }

        if (!plan.resourcesWriteHooksEnabled && !plan.resourcesImplHookEnabled) {
            log("ResourcesImpl hook skipped: package=$packageName")
        } else if (isDebugPropertyPackageMatch(
                PROP_DISABLE_RESOURCES_IMPL_PACKAGE,
                packageName,
            )
        ) {
            log("ResourcesImpl hook skipped by debug property for $packageName")
        } else {
            installResourcesImpl(viewportHandlingEnabled)
        }

        if (!plan.resourcesReadHooksEnabled) {
            log("ResourcesRead hook skipped: package=$packageName")
        } else if (isDebugPropertyPackageMatch(
                PROP_DISABLE_RESOURCES_READ_PACKAGE,
                packageName,
            )
        ) {
            log("ResourcesRead hook skipped by debug property for $packageName")
        } else {
            installResourcesRead(
                plan.resourcesReadPolicy.copy(
                    viewportHandlingEnabled =
                        plan.resourcesReadPolicy.viewportHandlingEnabled && viewportHandlingEnabled,
                    displayViewportHandlingEnabled =
                        !isDebugPropertyPackageMatch(PROP_DISABLE_DISPLAY_READ_PACKAGE, packageName),
                ),
            )
        }
    }
}
