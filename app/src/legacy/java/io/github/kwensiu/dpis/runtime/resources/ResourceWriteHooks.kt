package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.legacy.Xposed82HookRegistration
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.debug
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.error
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller
import io.github.kwensiu.dpis.runtime.resources.manager.ResourcesManagerHooker
import java.lang.reflect.Method

internal class ResourceWriteHooks(private val registration: Xposed82HookRegistration) {
    companion object {
        private val RESOURCES_IMPL_GATE = LegacyResourceHookGate("legacy ResourcesImpl hook")
        private val RESOURCES_MANAGER_GATE = LegacyResourceHookGate("legacy ResourcesManager hook")
        private val IMPL_GROUP = LegacyResourceRouteContext.Group.WRITE_IMPL
        private val MANAGER_GROUP = LegacyResourceRouteContext.Group.WRITE_MANAGER
        private const val VIEWPORT_GATE_REJECTED_EXTRA = "dpis.resourcesImpl.viewportGateRejected"
    }

    // ResourcesImpl and CompatibilityInfo are hidden framework hook targets with no public equivalent.
    @Suppress("PrivateApi")
    fun installResourcesImplHook(
        packageName: String?,
        store: DpisConfigStore?,
        viewportHandlingEnabled: Boolean = true,
    ) {
        val owner: String = RESOURCES_IMPL_GATE.owner(packageName) ?: return
        when (RESOURCES_IMPL_GATE.enter(owner, store, viewportHandlingEnabled)) {
            LegacyResourceHookGate.Decision.INSTALL -> Unit
            LegacyResourceHookGate.Decision.REBIND -> {
                // The framework method is already hooked for this process; rebinding the
                // route is enough for the registered closures to see the new package
                // context, and calling into XposedBridge again would stack a duplicate.
                LegacyResourceRouteContext.bindWrite(
                    IMPL_GROUP, owner, store, viewportHandlingEnabled,
                )
                return
            }

            LegacyResourceHookGate.Decision.IDEMPOTENT -> return
        }
        val previousBinding: LegacyResourceRouteContext.WriteRoute? =
            LegacyResourceRouteContext.writeBinding(IMPL_GROUP, owner)
        // Bind before registering so the hook never runs with an unbound package.
        LegacyResourceRouteContext.bindWrite(IMPL_GROUP, owner, store, viewportHandlingEnabled)
        try {
            val bootClassLoader: ClassLoader? = ClassLoader.getSystemClassLoader()
            val resourcesImplClass: Class<*> = Class.forName(
                "android.content.res.ResourcesImpl", false, bootClassLoader
            )
            val compatibilityInfoClass: Class<*>? = Class.forName(
                "android.content.res.CompatibilityInfo", false, bootClassLoader
            )
            val method: Method? = resourcesImplClass.getDeclaredMethod(
                "updateConfiguration",
                Configuration::class.java,
                DisplayMetrics::class.java,
                compatibilityInfoClass
            )
            registration.hook(
                method,
                before = before@{ param ->
                    // Closed when this callback belongs to another package that has no
                    // resource route of its own; projecting the installed package's
                    // density onto it would be cross-package reuse.
                    val route: LegacyResourceRouteContext.WriteRoute =
                        LegacyResourceRouteContext.resolveWrite(IMPL_GROUP, owner) ?: return@before
                    val viewportGateRejected = applyDensityOverride(
                        route,
                        param.args[0] as Configuration?,
                        param.args[1] as DisplayMetrics?,
                        param.thisObject,
                    )
                    param.setObjectExtra(VIEWPORT_GATE_REJECTED_EXTRA, viewportGateRejected)
                },

                after = after@{ param ->
                    val route: LegacyResourceRouteContext.WriteRoute =
                        LegacyResourceRouteContext.resolveWrite(IMPL_GROUP, owner) ?: return@after
                    val viewportGateRejected =
                        param.getObjectExtra(VIEWPORT_GATE_REJECTED_EXTRA) as? Boolean ?: false
                    applyStoredMetricsAfterUpdate(
                        route,
                        param.thisObject,
                        param.args[0] as Configuration?,
                        viewportGateRejected,
                    )
                },
            )
            debug("legacy ResourcesImpl hook installed for $owner")
        } catch (throwable: Throwable) {
            // hookMethod either installs the whole callback or throws, so a failed group
            // registered nothing and this package may retry. The route binding is rolled
            // back so a failed attempt leaves no trace for the running hooks.
            LegacyResourceRouteContext.restoreWrite(IMPL_GROUP, owner, previousBinding)
            RESOURCES_IMPL_GATE.installFailed(owner)
            error(
                ("legacy ResourcesImpl hook failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    // ResourcesManager and CompatibilityInfo are hidden framework hook targets with no public equivalent.
    @Suppress("PrivateApi")
    fun installResourcesManagerHook(
        packageName: String?,
        store: DpisConfigStore?,
        viewportHandlingEnabled: Boolean = true,
    ) {
        val owner: String = RESOURCES_MANAGER_GATE.owner(packageName) ?: return
        when (RESOURCES_MANAGER_GATE.enter(owner, store, viewportHandlingEnabled)) {
            LegacyResourceHookGate.Decision.INSTALL -> Unit
            LegacyResourceHookGate.Decision.REBIND -> {
                LegacyResourceRouteContext.bindWrite(
                    MANAGER_GROUP, owner, store, viewportHandlingEnabled,
                )
                return
            }

            LegacyResourceHookGate.Decision.IDEMPOTENT -> return
        }
        val previousBinding: LegacyResourceRouteContext.WriteRoute? =
            LegacyResourceRouteContext.writeBinding(MANAGER_GROUP, owner)
        LegacyResourceRouteContext.bindWrite(
            MANAGER_GROUP, owner, store, viewportHandlingEnabled,
        )
        try {
            val bootClassLoader: ClassLoader? = ClassLoader.getSystemClassLoader()
            val resourcesManagerClass: Class<*> = Class.forName(
                "android.app.ResourcesManager", false, bootClassLoader
            )
            val compatibilityInfoClass: Class<*>? = Class.forName(
                "android.content.res.CompatibilityInfo", false, bootClassLoader
            )
            val method: Method? = resourcesManagerClass.getDeclaredMethod(
                "applyConfigurationToResources",
                Configuration::class.java,
                compatibilityInfoClass
            )
            registration.hook(
                method,
                before = before@{ param ->
                    applyResourceOverrides(
                        owner,
                        param.args[0] as Configuration?,
                    )
                },
            )
            // legacy keeps viewport mutations on stable resource/read/display
            // boundaries. ResourcesManager activity/create/key hooks can reapply
            // per-activity configuration during navigation and drift from the
            // system_server launch configuration, so they stay disabled here.
            val activityHookCount = 0
            val createHookCount = 0
            val keyHookCount = 0
            debug(
                ("legacy ResourcesManager hook installed for " + owner
                        + " (activityHooks=" + activityHookCount
                        + ", createHooks=" + createHookCount
                        + ", keyHooks=" + keyHookCount + ")")
            )
        } catch (throwable: Throwable) {
            LegacyResourceRouteContext.restoreWrite(MANAGER_GROUP, owner, previousBinding)
            RESOURCES_MANAGER_GATE.installFailed(owner)
            error(
                ("legacy ResourcesManager hook failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    private fun applyDensityOverride(
        route: LegacyResourceRouteContext.WriteRoute,
        config: Configuration?,
        metrics: DisplayMetrics?,
        resourceScope: Any?,
    ): Boolean {
        val packageName = route.packageName
        val store = route.store
        val viewportHandlingEnabled = route.viewportHandlingEnabled
        return ResourcesImplHookInstaller.applyDensityOverride(
            packageName,
            config,
            metrics,
            store,
            policy = null,
            viewportHandlingEnabled = viewportHandlingEnabled,
            resourceScope = resourceScope,
        )
    }

    /** Maps one resolved route to the stored-metrics reassert after a framework update. */
    private fun applyStoredMetricsAfterUpdate(
        route: LegacyResourceRouteContext.WriteRoute,
        resourceScope: Any?,
        config: Configuration?,
        viewportGateRejected: Boolean,
    ) {
        val packageName = route.packageName
        val store = route.store
        val viewportHandlingEnabled = route.viewportHandlingEnabled
        ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
            resourceScope,
            packageName,
            config,
            store,
            policy = null,
            viewportHandlingEnabled = viewportHandlingEnabled,
            viewportGateRejected = viewportGateRejected,
        )
    }

    private fun applyResourceOverrides(owner: String, config: Configuration?) {
        try {
            val route: LegacyResourceRouteContext.WriteRoute =
                LegacyResourceRouteContext.resolveWrite(MANAGER_GROUP, owner) ?: return
            ResourcesManagerHooker.applyResourceOverrides(
                config,
                route.store,
                route.packageName,
                "LegacyResourcesManager",
                viewportHandlingEnabled = route.viewportHandlingEnabled,
            )
        } catch (throwable: Throwable) {
            error(
                ("legacy resource override failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }
}
