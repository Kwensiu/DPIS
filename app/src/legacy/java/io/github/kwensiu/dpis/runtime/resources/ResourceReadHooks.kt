package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.ResourcesReadHookPolicy
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.legacy.Xposed82HookRegistration
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.debug
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.error
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker
import io.github.kwensiu.dpis.runtime.resources.ResourceProjectionApplier
import java.lang.reflect.Method

internal class ResourceReadHooks(private val registration: Xposed82HookRegistration) {
    companion object {
        private val RESOURCES_READ_GATE = LegacyResourceHookGate("legacy Resources read hook")
        private val RESOURCES_READ_INTERNAL_UPDATE = ThreadLocal.withInitial { false }
    }

    fun installResourcesReadHooks(
        packageName: String?,
        store: DpisConfigStore?,
        policy: ResourcesReadHookPolicy,
    ) {
        val owner: String = RESOURCES_READ_GATE.owner(packageName) ?: return
        when (RESOURCES_READ_GATE.enter(owner, store, policy)) {
            LegacyResourceHookGate.Decision.INSTALL -> Unit
            LegacyResourceHookGate.Decision.REBIND -> {
                // The getters are already hooked and their closures resolve the route
                // per call, so rebinding the package context is the whole update.
                // Registering again would stack a duplicate mutation on a hot getter.
                LegacyResourceRouteContext.bindRead(owner, store, policy)
                return
            }

            LegacyResourceHookGate.Decision.IDEMPOTENT -> return
        }
        val previousBinding: LegacyResourceRouteContext.ReadRoute? =
            LegacyResourceRouteContext.readBinding(owner)
        // Bind before registering so the getters never run with an unbound package.
        LegacyResourceRouteContext.bindRead(owner, store, policy)
        var registeredMethods = 0
        try {
            val bootClassLoader: ClassLoader? = ClassLoader.getSystemClassLoader()
            val resourcesClass: Class<*> = Class.forName(
                "android.content.res.Resources", false, bootClassLoader,
            )
            // Resolve every method before hooking any of them: a lookup failure must not
            // leave this process with a partly registered group.
            val getConfigurationMethod: Method? =
                resourcesClass.getDeclaredMethod("getConfiguration")
            val getDisplayMetricsMethod: Method? =
                resourcesClass.getDeclaredMethod("getDisplayMetrics")
            val getSystemMethod: Method? = resourcesClass.getDeclaredMethod("getSystem")
            registration.hook(
                getConfigurationMethod,
                after = after@{ param ->
                    val result: Any? = param.result
                    if (result !is Configuration) {
                        return@after
                    }
                    val route: LegacyResourceRouteContext.ReadRoute =
                        resolveReadRoute(owner) ?: return@after
                    val activePolicy: ResourcesReadHookPolicy = route.policy
                    val activePackage: String = route.packageName
                    val activeStore: DpisConfigStore? = route.store
                    val activeResources: Resources? = param.thisObject as? Resources
                    if (!activePolicy.viewportHandlingEnabled) {
                        if (activePolicy.configurationFontOverrideEnabled &&
                            activeResources != null
                        ) {
                            val fontScale = FontScaleOverride.resolveForResources(
                                activeResources,
                                activeStore,
                                activePackage,
                                result.fontScale,
                            )
                            FontScaleOverride.applyToConfiguration(result, fontScale)
                        }
                        return@after
                    }
                    val decision = ResourcesReadHooker.projectionDecisionFor(
                        activeResources,
                        activePackage,
                    )
                    ResourcesReadHooker.recordDecisionProbe("legacy_configuration", decision)
                    if (decision != null) {
                        ResourceProjectionApplier.applyConfiguration(decision, result)
                        if (activeResources != null) {
                            val fontScale = FontScaleOverride.resolveForResources(
                                activeResources,
                                activeStore,
                                activePackage,
                                result.fontScale,
                            )
                            FontScaleOverride.applyToConfiguration(result, fontScale)
                        }
                        return@after
                    }
                    ResourcesReadHooker.applyConfigurationOverride(
                        result, activePackage, activeStore ?: return@after,
                        "LegacyResourcesRead(getConfiguration)",
                    )
                },
            )
            registeredMethods++

            registration.hook(
                getDisplayMetricsMethod,
                after = after@{ param ->
                    val result: Any? = param.result
                    val thisObject: Any? = param.thisObject
                    if (result !is DisplayMetrics || thisObject !is Resources) {
                        return@after
                    }
                    if (RESOURCES_READ_INTERNAL_UPDATE.get() == true) {
                        return@after
                    }
                    RESOURCES_READ_INTERNAL_UPDATE.set(true)
                    try {
                        val config: Configuration? = thisObject.configuration
                        val route: LegacyResourceRouteContext.ReadRoute =
                            resolveReadRoute(owner) ?: return@after
                        val activePolicy: ResourcesReadHookPolicy = route.policy
                        val activePackage: String = route.packageName
                        val activeStore: DpisConfigStore? = route.store
                        if (!activePolicy.viewportHandlingEnabled) {
                            if (activePolicy.metricsTargetFontOverrideEnabled) {
                                FontScaleOverride.applyScaledDensity(result, config)
                            }
                            return@after
                        }
                        val beforeDpi = result.densityDpi
                        val beforeDensity = result.density
                        val isolation = route.isolation
                        val generation = isolation?.let {
                            ProcessRuntimeSnapshotRegistry.forPackage(activePackage)?.generation
                        }
                        val decision = ResourcesReadHooker.projectionDecisionFor(
                            thisObject,
                            activePackage,
                        )
                        ResourcesReadHooker.recordDecisionProbe("legacy_metrics", decision)
                        if (decision != null) {
                            ResourceProjectionApplier.applyMetrics(
                                decision,
                                result,
                                config?.fontScale ?: thisObject.configuration.fontScale,
                            )
                        } else {
                            ResourcesReadHooker.applyMetricsOverride(
                                thisObject, result, config, activePackage, activeStore,
                            )
                        }
                        if (isolation != null && config != null && generation != null) {
                            val returned = isolation.afterRead(
                                thisObject, result, config, beforeDpi, beforeDensity, activePackage, generation, decision,
                            )
                            if (returned !== result) param.result = returned
                        } else {
                            isolation?.forget(result)
                        }
                    } finally {
                        RESOURCES_READ_INTERNAL_UPDATE.remove()
                    }
                },
            )
            registeredMethods++

            registration.hook(
                getSystemMethod,
                after = after@{ param ->
                    val result: Any? = param.result
                    if (result !is Resources) {
                        return@after
                    }
                    RESOURCES_READ_INTERNAL_UPDATE.set(true)
                    try {
                        val config: Configuration? = result.configuration
                        val route: LegacyResourceRouteContext.ReadRoute =
                            resolveReadRoute(owner) ?: return@after
                        val activePolicy: ResourcesReadHookPolicy = route.policy
                        val activePackage: String = route.packageName
                        val activeStore: DpisConfigStore? = route.store
                        if (!activePolicy.viewportHandlingEnabled) {
                            if (activePolicy.configurationFontOverrideEnabled) {
                                val fontScale = FontScaleOverride.resolveForResources(
                                    result,
                                    activeStore,
                                    activePackage,
                                    config?.fontScale ?: result.configuration.fontScale,
                                )
                                FontScaleOverride.applyToConfiguration(config, fontScale)
                            }
                            if (activePolicy.metricsTargetFontOverrideEnabled) {
                                FontScaleOverride.applyScaledDensity(result.displayMetrics, config)
                            }
                            return@after
                        }
                        ResourcesReadHooker.applyConfigurationOverride(
                            config, activePackage, activeStore ?: return@after,
                            "LegacyResourcesRead(getSystem)"
                        )
                        ResourcesReadHooker.applyMetricsOverride(
                            result,
                            result.displayMetrics,
                            config,
                            activePackage,
                            activeStore,
                        )
                    } finally {
                        RESOURCES_READ_INTERNAL_UPDATE.remove()
                    }
                },
            )
            registeredMethods++

            debug("legacy Resources read hook installed for $owner")
        } catch (throwable: Throwable) {
            // A partial registration cannot be undone. Keep the live hooks bound to the
            // route and stop retrying; a retry would double-hook the getters that did
            // register, running their mutation twice per call.
            if (registeredMethods == 0) {
                LegacyResourceRouteContext.restoreRead(owner, previousBinding)
                RESOURCES_READ_GATE.installFailed(owner)
            }
            error(
                ("legacy Resources read hook failed"
                        + " (registered=$registeredMethods): "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    /**
     * Route for the getters registered for [owner]: the installed binding, or another
     * package's own binding when it has one. A different package without a binding stays
     * closed instead of inheriting this package's policy.
     */
    private fun resolveReadRoute(owner: String): LegacyResourceRouteContext.ReadRoute? =
        LegacyResourceRouteContext.resolveRead(owner)
}
