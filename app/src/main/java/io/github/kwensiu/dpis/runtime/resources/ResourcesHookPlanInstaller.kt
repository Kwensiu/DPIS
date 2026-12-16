package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.runtime.installation.ViewportInstallIntent
import io.github.kwensiu.dpis.hooks.ResourcesReadHookPolicy
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller
import io.github.kwensiu.dpis.runtime.resources.manager.ResourcesManagerHooker
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker

internal object ResourcesHookPlanInstaller {

    fun install(
        plan: HookExecutionPlan,
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: HookCapabilities,
        viewportHandlingEnabled: Boolean,
        intent: ViewportInstallIntent,
    ) {
        dispatch(
            plan = plan,
            packageName = packageName,
            viewportHandlingEnabled = viewportHandlingEnabled,
            intent = intent,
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
        intent: ViewportInstallIntent,
        installResourcesManager: (Boolean) -> Unit,
        installResourcesImpl: (Boolean) -> Unit,
        installResourcesRead: (ResourcesReadHookPolicy) -> Unit,
        log: (String) -> Unit,
    ) {
        if (!plan.resourcesHooksEnabled) return

        val managerSelected = intent.routes.getValue("resourcesManager").selected
        val managerFontOnly = intent.routes.getValue("resourcesManagerFontOnly").selected
        if (managerSelected || managerFontOnly) {
            installResourcesManager(managerSelected)
        } else {
            log("ResourcesManager viewport route skipped: ${intent.routes.getValue("resourcesManager").reason}")
        }

        val implSelected = intent.routes.getValue("resourcesImpl").selected
        val implFontOnly = intent.routes.getValue("resourcesImplFontOnly").selected
        if (implSelected || implFontOnly) {
            installResourcesImpl(implSelected)
        } else {
            log("ResourcesImpl viewport route skipped: ${intent.routes.getValue("resourcesImpl").reason}")
        }

        val readSelected = intent.routes.getValue("resourcesRead").selected
        val readFontSelected = intent.routes.getValue("resourcesReadFont").selected
        if (readSelected || readFontSelected) {
            installResourcesRead(
                plan.resourcesReadPolicy.copy(
                    viewportHandlingEnabled = intent.routes.getValue("resourcesReadViewport").selected,
                    displayViewportHandlingEnabled = if (readSelected) {
                        intent.routes.getValue("resourcesReadDisplayViewport").selected
                    } else {
                        plan.resourcesReadPolicy.displayViewportHandlingEnabled
                    },
                ),
            )
        } else {
            log("ResourcesRead viewport route skipped: ${intent.routes.getValue("resourcesRead").reason}")
        }
    }
}
