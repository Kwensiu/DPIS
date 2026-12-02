package com.dpis.module.runtime.resources

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.resources.hooks.ResourcesReadHooker
import com.dpis.module.resources.projection.ResourceProjectionApplier
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.legacy.ResourceHost
import com.dpis.module.runtime.legacy.Xposed82HookRegistration
import com.dpis.module.runtime.legacy.XposedHookLog.debug
import com.dpis.module.runtime.legacy.XposedHookLog.error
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
        if (!RESOURCES_READ_INSTALLED.compareAndSet(
                false,
                true
            )
        ) {
            return
        }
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
            registration.hook(
                getDisplayMetricsMethod,
                after = after@{ param ->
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
                            activePackage
                },
            )

            registration.hook(
                getSystemMethod,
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
                            return@after
                        }
                        ResourcesReadHooker.applyMetricsOverride(
                            result.displayMetrics, config, activePackage
                        )
                    } finally {
                        RESOURCES_READ_INTERNAL_UPDATE.remove()
                    }
                },
            )

            debug("legacy Resources read hook installed")
        } catch (throwable: Throwable) {
            RESOURCES_READ_INSTALLED.set(false)
            error(
                ("legacy Resources read hook failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }
    /**
     * Route for the getters registered for [owner]: the installed binding, or another
     * package's own binding when it has one. A different package without a binding stays
     * closed instead of inheriting this package's policy.
     */
}
