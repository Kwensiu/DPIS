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
import java.util.concurrent.atomic.AtomicBoolean

internal class ResourceReadHooks(private val registration: Xposed82HookRegistration) {
    companion object {
        private val RESOURCES_READ_INSTALLED = AtomicBoolean(false)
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
                "android.content.res.Resources", false, bootClassLoader
            )

            val getConfigurationMethod: Method? =
                resourcesClass.getDeclaredMethod("getConfiguration")
            registration.hook(
                getConfigurationMethod,
                after = after@{ param ->
                    val result: Any? = param.result
                    if (result is Configuration) {
                        val activePackage: String? =
                            ResourceHost.resolvePackageName(
                                packageName
                            )
                        val activeStore: DpisConfigStore? =
                            ResourceHost.resolveStore(
                                activePackage,
                                store
                            )
                        val activeResources = param.thisObject as? Resources
                        if (!policy.viewportHandlingEnabled) {
                            if (policy.configurationFontOverrideEnabled &&
                                activeResources != null && activePackage != null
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
                            if (activeResources != null && activePackage != null) {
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
                            "LegacyResourcesRead(getConfiguration)"
                        )
                    }
                },
            )

            val getDisplayMetricsMethod: Method? =
                resourcesClass.getDeclaredMethod("getDisplayMetrics")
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
                    RESOURCES_READ_INTERNAL_UPDATE.set(
                        true
                    )
                    try {
                        val config: Configuration? = thisObject.configuration
                        val activePackage: String? =
                            ResourceHost.resolvePackageName(
                                packageName
                            )
                        if (!policy.viewportHandlingEnabled) {
                            if (policy.metricsTargetFontOverrideEnabled) {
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
                            result,
                            config,
                            activePackage
                        )
                    } finally {
                        RESOURCES_READ_INTERNAL_UPDATE.remove()
                    }
                },
            )

            val getSystemMethod: Method? = resourcesClass.getDeclaredMethod("getSystem")
            registration.hook(
                getSystemMethod,
                after = after@{ param ->
                    val result: Any? = param.result
                    if (result !is Resources) {
                        return@after
                    }
                    RESOURCES_READ_INTERNAL_UPDATE.set(
                        true
                    )
                    try {
                        val config: Configuration? = result.configuration
                        val activePackage: String? =
                            ResourceHost.resolvePackageName(
                                packageName
                            )
                        val activeStore: DpisConfigStore? =
                            ResourceHost.resolveStore(
                                activePackage,
                                store
                            )
                        if (!policy.viewportHandlingEnabled) {
                            if (policy.configurationFontOverrideEnabled && activePackage != null) {
                                val fontScale = FontScaleOverride.resolveForResources(
                                    result,
                                    activeStore,
                                    activePackage,
                                    config?.fontScale ?: result.configuration.fontScale,
                                )
                                FontScaleOverride.applyToConfiguration(config, fontScale)
                            }
                            if (policy.metricsTargetFontOverrideEnabled) {
                                FontScaleOverride.applyScaledDensity(result.displayMetrics, config)
                            }
                            return@after
                        }
                        ResourcesReadHooker.applyConfigurationOverride(
                            config, activePackage, activeStore ?: return@after,
                            "LegacyResourcesRead(getSystem)"
                        )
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
}
