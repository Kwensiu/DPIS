package com.dpis.module.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.resources.hooks.ResourcesManagerHooker
import com.dpis.module.runtime.legacy.LegacyHookLog.debug
import com.dpis.module.runtime.legacy.LegacyHookLog.error
import com.dpis.module.runtime.legacy.LegacyHookRegistration
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

internal class LegacyResourceWriteHooks(private val registration: LegacyHookRegistration) {
    companion object {
        private val RESOURCES_IMPL_INSTALLED = AtomicBoolean(false)
        private val RESOURCES_MANAGER_INSTALLED = AtomicBoolean(false)
    }

    fun installResourcesImplHook(packageName: String?, store: DpisConfigStore?) {
        if (!RESOURCES_IMPL_INSTALLED.compareAndSet(
                false,
                true
            )
        ) {
            return
        }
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
                    ResourcesImplHookInstaller.applyDensityOverride(
                        packageName,
                        param.args[0] as Configuration?,
                        param.args[1] as DisplayMetrics?,
                        store,
                        policy = null,
                        viewportHandlingEnabled = true,
                        resourceScope = param.thisObject,
                    )
                },

                after = after@{ param ->
                    ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
                        param.thisObject,
                        packageName,
                        param.args[0] as Configuration?,
                        store,
                        policy = null,
                        viewportHandlingEnabled = true,
                    )
                },
            )
            debug("legacy ResourcesImpl hook installed")
        } catch (throwable: Throwable) {
            RESOURCES_IMPL_INSTALLED.set(false)
            error(
                ("legacy ResourcesImpl hook failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    fun installResourcesManagerHook(packageName: String?, store: DpisConfigStore?) {
        if (!RESOURCES_MANAGER_INSTALLED.compareAndSet(
                false,
                true
            )
        ) {
            return
        }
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
                        param.args[0] as Configuration?,
                        store,
                        packageName,
                        "LegacyResourcesManager"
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
                ("legacy ResourcesManager hook installed"
                        + " (activityHooks=" + activityHookCount
                        + ", createHooks=" + createHookCount
                        + ", keyHooks=" + keyHookCount + ")")
            )
        } catch (throwable: Throwable) {
            RESOURCES_MANAGER_INSTALLED.set(false)
            error(
                ("legacy ResourcesManager hook failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    private fun applyResourceOverrides(
        config: Configuration?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String?
    ) {
        try {
            ResourcesManagerHooker.applyResourceOverrides(
                config,
                store,
                packageName,
                sourceTag ?: ""
            )
        } catch (throwable: Throwable) {
            error(
                ("legacy resource override failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }
}
