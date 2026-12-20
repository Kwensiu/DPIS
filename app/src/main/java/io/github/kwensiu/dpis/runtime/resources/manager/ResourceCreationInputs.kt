package io.github.kwensiu.dpis.runtime.resources.manager

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import java.lang.reflect.Method

internal object ResourceCreationInputs {
    data class ConfigurationArgument(
        val configuration: Configuration?,
        val identity: Any?,
    )

    fun configurationArgument(method: Method, chain: HookBackend.Chain): ConfigurationArgument? {
        val index = findConfigurationArgIndex(method)
        if (index < 0) return null
        val argument = chain.getArg(index)
        return ConfigurationArgument(
            if (argument is Configuration) argument else configurationFromKey(argument),
            argument?.takeUnless { it is Configuration },
        )
    }

    // CompatibilityInfo is an internal type required to hook this platform method signature.
    @Suppress("PrivateApi")
    fun applyConfigurationMethod(managerClass: Class<*>, loader: ClassLoader): Method =
        managerClass.getDeclaredMethod(
            "applyConfigurationToResources",
            Configuration::class.java,
            Class.forName("android.content.res.CompatibilityInfo", false, loader),
        )

    @SuppressLint("BlockedPrivateApi")
    @Throws(ReflectiveOperationException::class)
    fun resolveUpdateResourcesForActivityMethod(
        resourcesManagerClass: Class<*>,
        bootClassLoader: ClassLoader?
    ): Method {
        // Xposed module runtime depends on this hidden framework method to keep
        // activity-scoped resource overrides aligned with viewport spoofing.
        val iBinderClass = Class.forName("android.os.IBinder", false, bootClassLoader)
        return resourcesManagerClass.getDeclaredMethod(
            "updateResourcesForActivity",
            iBinderClass,
            Configuration::class.java,
            Int::class.javaPrimitiveType
        )
    }

    fun readResourcesManagerConfiguration(resourcesManager: Any?): Configuration? {
        if (resourcesManager == null) return null
        try {
            val method = resourcesManager.javaClass.getDeclaredMethod("getConfiguration")
            method.isAccessible = true
            val result = method.invoke(resourcesManager)
            if (result is Configuration) {
                return result
            }
        } catch (ignored: ReflectiveOperationException) {
        } catch (ignored: RuntimeException) {
        }
        val config = readField(resourcesManager, "mResConfiguration")
        return if (config is Configuration) config else null
    }

    fun readResourcesManagerDisplayMetrics(resourcesManager: Any?): DisplayMetrics? {
        if (resourcesManager == null) return null
        return runCatching {
            resourcesManager.javaClass.getDeclaredMethod("getDisplayMetrics").apply {
                isAccessible = true
            }.invoke(resourcesManager) as? DisplayMetrics
        }.getOrNull() ?: (readField(resourcesManager, "mResDisplayMetrics") as? DisplayMetrics)
    }

    fun hasResourcesKeyFirstArg(method: Method): Boolean {
        val parameterTypes = method.parameterTypes
        return parameterTypes.size > 0
                && "android.content.res.ResourcesKey" == parameterTypes[0]!!.name
    }

    /**
     * Index of the argument that carries the configuration for [method], or -1.
     *
     * Older releases pass a `Configuration` directly. Later ones pass a frozen
     * `ResourcesKey`, which holds the configuration as a field; the manager's
     * `applyConfigurationToResources` still receives the configuration separately, so the
     * creation path is the only place that needs this second shape.
     */
    fun findConfigurationArgIndex(method: Method): Int {
        val parameterTypes = method.parameterTypes
        for (i in parameterTypes.indices) {
            if (Configuration::class.java == parameterTypes[i]) {
                return i
            }
        }
        for (i in parameterTypes.indices) {
            if (RESOURCES_KEY_CLASS_NAME == parameterTypes[i].name) {
                return i
            }
        }
        return -1
    }

    /** `Configuration` read from a `ResourcesKey` argument, or null. */
    fun configurationFromKey(key: Any?): Configuration? {
        if (key == null) return null
        return runCatching {
            key.javaClass.getMethod("getConfiguration").invoke(key) as? Configuration
        }.getOrNull() ?: runCatching {
            key.javaClass.getDeclaredField("mOverrideConfiguration").apply {
                isAccessible = true
            }.get(key) as? Configuration
        }.getOrNull()
    }

    /** `android.content.res.ResourcesKey`, the frozen configuration carrier. */
    private const val RESOURCES_KEY_CLASS_NAME = "android.content.res.ResourcesKey"


    /**
     * A creation method whose name is stable across releases.
     *
     * This is the fast path only. Android 17 reaches the same result through the frozen
     * `ResourcesKey` overloads, whose names the list above does not contain, so
     * the creation hook selector also accepts any method that returns `Resources`
     * (see [returnsResources]).
     */
    fun isResourceCreationMethod(methodName: String?): Boolean {
        return methodName != null
                && (methodName.contains("createResources")
                || methodName.contains("getOrCreateResources")
                || methodName.contains("createBaseTokenResources"))
    }

    /** A method that hands resources to a caller, whatever it is called. */
    fun returnsResources(method: Method): Boolean =
        android.content.res.Resources::class.java.isAssignableFrom(method.returnType)

    /**
     * Hooks named creation methods and otherwise requires a configuration/key identity.
     * A no-argument Resources getter has no safe package configuration to seed.
     */
    fun isResourceCreationHookCandidate(method: Method): Boolean =
        isResourceCreationMethod(method.name) ||
                (returnsResources(method) && findConfigurationArgIndex(method) >= 0)

    fun readField(target: Any?, fieldName: String): Any? {
        if (target == null) return null
        return try {
            target.javaClass.getDeclaredField(fieldName).apply {
                isAccessible = true
            }.get(target)
        } catch (ignored: ReflectiveOperationException) {
            null
        } catch (ignored: RuntimeException) {
            null
        }
    }
}
