package com.dpis.module.runtime.resources


import android.annotation.SuppressLint
import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DensityWriteTrace
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.hooks.ViewportRouteDecision
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.hookapi.ModernApiCapabilities
import com.dpis.module.runtime.probe.DebugPackageOverride
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.probe.RuntimeHotPathEvidenceSampler
import com.dpis.module.viewport.runtime.ResourceProjectionRegistry
import com.dpis.module.viewport.runtime.ResourceProjectionScope
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.EffectiveModeResolver
import com.dpis.module.viewport.AppProcessDensityProjection
import com.dpis.module.viewport.RelativeViewportOwnership
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportConfigurationScope.isWindowScoped
import com.dpis.module.viewport.ViewportModePolicy
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportResolvedTarget
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeMarkerProbe
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportLaneResolver
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.VirtualDisplayPlan
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.policy.ConfigurationTransientPolicy
import com.dpis.module.viewport.window.WindowBoundsState
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.Hooker
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.Volatile

object ResourcesManagerHookInstaller {
    private const val HOOK_ID_APPLY_CONFIGURATION =
        "resources_manager_apply_configuration_to_resources"
    private const val HOOK_ID_UPDATE_RESOURCES_FOR_ACTIVITY =
        "resources_manager_update_resources_for_activity"
    private const val HOOK_ID_RESOURCE_CREATION_PREFIX =
        "resources_manager_resource_creation_config"
    private const val HOOK_ID_RESOURCES_KEY_PREFIX = "resources_manager_create_resources_impl_key"
    private const val PROP_DISABLE_VIEWPORT_RESOURCES_MANAGER_KEY_PACKAGE =
        "debug.dpis.viewport.disable_resources_manager_key_package"

    @Volatile
    private var hookInstalled = false
    private val LAST_MESSAGES: MutableMap<String?, String?> = ConcurrentHashMap<String?, String?>()
    private val HOTPATH_SAMPLER = RuntimeHotPathEvidenceSampler()

    @JvmStatic
    fun resetForHotReload() {
        hookInstalled = false
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore,
        apiCapabilities: ModernApiCapabilities
    ) {
        install(xposed, packageName, store, HookRuntimePolicy.fromStore(store), apiCapabilities)
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: ModernApiCapabilities,
        viewportHandlingEnabled: Boolean = true,
    ) {
        if (hookInstalled) {
            return
        }
        synchronized(ResourcesManagerHookInstaller::class.java) {
            if (hookInstalled) {
                return
            }
            val bootClassLoader = ClassLoader.getSystemClassLoader()
            val resourcesManagerClass = Class.forName(
                "android.app.ResourcesManager", false, bootClassLoader
            )
            val compatibilityInfoClass = Class.forName(
                "android.content.res.CompatibilityInfo", false, bootClassLoader
            )
            val applyConfigurationMethod = resourcesManagerClass.getDeclaredMethod(
                "applyConfigurationToResources", Configuration::class.java, compatibilityInfoClass
            )
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(applyConfigurationMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE),
                HOOK_ID_APPLY_CONFIGURATION
            )
                .intercept(Hooker { chain: XposedInterface.Chain? ->
                    val config = chain!!.getArg(0) as Configuration?
                    applyResourceOverrides(
                        config, store, packageName, "ResourcesManager",
                        policy, viewportHandlingEnabled,
                    )
                    chain.proceed()
                })

            val updateResourcesForActivityMethod = resolveUpdateResourcesForActivityMethod(
                resourcesManagerClass, bootClassLoader
            )
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(updateResourcesForActivityMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE),
                HOOK_ID_UPDATE_RESOURCES_FOR_ACTIVITY
            )
                .intercept(Hooker { chain: XposedInterface.Chain? ->
                    val overrideConfig = chain!!.getArg(1) as Configuration?
                    applyResourceOverrides(
                        overrideConfig, store, packageName,
                        "ResourcesManagerActivity", policy, viewportHandlingEnabled,
                    )
                    chain.proceed()
                })

            val createHookCount = installResourceCreationHooks(
                xposed, resourcesManagerClass, packageName, store, policy,
                apiCapabilities, viewportHandlingEnabled,
            )
            val keyHookCount = installResourcesKeyHooks(
                xposed, resourcesManagerClass, packageName, store, policy,
                apiCapabilities, viewportHandlingEnabled,
            )
            hookInstalled = true
            DpisLog.i(
                ("ResourcesManager hook ready (createHooks=" + createHookCount
                        + ", keyHooks=" + keyHookCount + ")")
            )
        }
    }

    @SuppressLint("BlockedPrivateApi")
    @Throws(ReflectiveOperationException::class)
    private fun resolveUpdateResourcesForActivityMethod(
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

    private fun installResourceCreationHooks(
        xposed: XposedInterface,
        resourcesManagerClass: Class<*>,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: ModernApiCapabilities,
        viewportHandlingEnabled: Boolean,
    ): Int {
        return hookMatchingMethods(
            xposed,
            resourcesManagerClass.declaredMethods,
            apiCapabilities,
            HOOK_ID_RESOURCE_CREATION_PREFIX,
            { method ->
                when {
                    isResourceCreationMethod(method.name) -> 0
                    returnsResources(method) -> 0
                    else -> -1
                }.takeIf { it >= 0 }
            },
            afterProceed = { method, chain, created ->
                seedCreatedResources(
                    method, chain, created, packageName, store, policy,
                )
            },
        ) { method, chain ->
            val configArgIndex = findConfigurationArgIndex(method)
            if (configArgIndex >= 0) {
                val rawArg = chain.getArg(configArgIndex)
                val config = if (rawArg is Configuration) rawArg else configurationFromKey(rawArg)
                if (rawArg != null && rawArg !is Configuration && config != null) {
                    ResourceProjectionRegistry.bind(
                        rawArg,
                        packageName,
                        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
                        Configuration(config),
                        readResourcesManagerDisplayMetrics(chain.thisObject),
                        ResourceProjectionScope.UNKNOWN,
                    )
                }
                applyResourceOverrides(
                    config, store, packageName,
                    "ResourcesManagerCreate(" + method.name + ")", policy,
                    viewportHandlingEnabled,
                )
            }
        }
    }

    /**
     * Seeds the created resource only after the framework has produced its ResourcesImpl.
     *
     * WHY. ResourcesImpl's update hook may settle target metrics during the original call;
     * the shared wrapper therefore must finish that call before this seed step runs, and this
     * helper must never proceed the chain itself.
     * WHAT. Copy the configuration font scale and route-selected density into the created
     * ResourcesImpl.mMetrics object without changing the original Resources return value.
     * WHEN TO OVERTURN. Replace this callback when the creation API directly exposes the final
     * stored DisplayMetrics used by the returned Resources.
     */
    private fun seedCreatedResources(
        method: Method,
        chain: XposedInterface.Chain,
        created: Any?,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
    ) {
        val configArgIndex = findConfigurationArgIndex(method)
        val config = if (configArgIndex >= 0) {
            val rawArg = chain.getArg(configArgIndex)
            if (rawArg is Configuration) rawArg else configurationFromKey(rawArg)
        } else {
            readResourcesManagerConfiguration(chain.thisObject)
        }
        if (created == null || config == null || config.densityDpi <= 0) return

        val sourceIdentity = configArgIndex.takeIf { it >= 0 }
            ?.let { chain.getArg(it) }
            ?.takeUnless { it is Configuration }
        val generation =
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        ResourceProjectionRegistry.aliasResources(
            created,
            sourceIdentity,
            packageName,
            generation,
        )

        val createdRoute = managerViewportRoute(packageName, store, policy)
        ResourcesImplStoredMetrics.applyToResources(
            created,
            metricsDensityAfterCreation(
                packageName,
                config.densityDpi,
                createdRoute.mode,
                generation,
            ),
            config.fontScale,
        )
    }

    private fun installResourcesKeyHooks(
        xposed: XposedInterface,
        resourcesManagerClass: Class<*>,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: ModernApiCapabilities,
        viewportHandlingEnabled: Boolean,
    ): Int {
        return hookMatchingMethods(
            xposed,
            resourcesManagerClass.declaredMethods,
            apiCapabilities,
            HOOK_ID_RESOURCES_KEY_PREFIX,
            { method ->
                if (method.name == "createResourcesImpl" && hasResourcesKeyFirstArg(method)) {
                    0
                } else {
                    null
                }
            },
        ) { method, chain ->
            maybeApplyKeyOverride(
                chain.thisObject,
                chain.getArg(0),
                store,
                packageName,
                method.name,
                policy,
                viewportHandlingEnabled,
            )
        }
    }

    private fun hookMatchingMethods(
        xposed: XposedInterface,
        methods: Array<Method>,
        apiCapabilities: ModernApiCapabilities,
        hookIdPrefix: String,
        argumentIndex: (Method) -> Int?,
        afterProceed: (Method, XposedInterface.Chain, Any?) -> Unit = { _, _, _ -> },
        beforeProceed: (Method, XposedInterface.Chain) -> Unit,
    ): Int {
        val hookedMethods = HashSet<Method>()
        var hookedCount = 0
        for (method in methods) {
            if (argumentIndex(method) == null || !hookedMethods.add(method)) continue
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE),
                hookIdPrefix + "#" + method.toGenericString(),
            ).intercept(Hooker { chain: XposedInterface.Chain? ->
                val activeChain = chain!!
                beforeProceed(method, activeChain)
                val result = activeChain.proceed()
                afterProceed(method, activeChain, result)
                result
            })
            hookedCount++
        }
        return hookedCount
    }

    @JvmOverloads
    @JvmStatic
    fun maybeApplyKeyOverride(
        resourcesManager: Any?,
        key: Any?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        viewportHandlingEnabled: Boolean = true,
    ) {
        var store = store
        var packageName = packageName
        packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(store, packageName)
        store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(store, packageName)
        val route = managerViewportRoute(packageName, store, policy)
        if (!shouldApplyManagerConfigProjection(viewportHandlingEnabled, route)) return
        if (resourcesManager == null || key == null) {
            recordViewportSkip(
                packageName, "resources_manager_key_override",
                "missing_resources_manager_or_key",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=missing_resources_manager_or_key")
            )
            return
        }
        if (DebugPackageOverride.matches(
                PROP_DISABLE_VIEWPORT_RESOURCES_MANAGER_KEY_PACKAGE, packageName
            )
        ) {
            logIfChanged(
                packageName + ":ResourcesManagerKey(" + sourceTag + "):debug-skip",
                ("ResourcesManagerKey(" + sourceTag
                        + ") skipped by debug property for " + packageName)
            )
            return
        }
        val override = readField(key, "mOverrideConfiguration")
        if (override !is Configuration) {
            recordViewportSkip(
                packageName, "resources_manager_key_override",
                "missing_override_configuration",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=missing_override_configuration")
            )
            return
        }
        val baseConfig = readResourcesManagerConfiguration(resourcesManager)
        if (baseConfig == null) {
            recordViewportSkip(
                packageName, "resources_manager_key_override",
                "missing_base_configuration",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=missing_base_configuration")
            )
            return
        }
        if (!shouldReplaceResourcesKeyOverride(override, baseConfig)) {
            recordViewportSkip(
                packageName, "resources_manager_key_override",
                "preserve_existing_override",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=preserve_existing_override")
            )
            return
        }
        val targetConfig = Configuration()
        val sourceConfig = if (isEffectivelyEmpty(override)) baseConfig else override
        val sourceResolution = TargetViewportWidthResolver.resolve(
            store,
            packageName,
            ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER,
                sourceConfig,
                null,
            ),
        )
        val lane = configurationLane(packageName, sourceConfig, store, policy)
        val windowScoped = lane == ViewportLaneResolver.Lane.WINDOW ||
                lane == ViewportLaneResolver.Lane.INSET_CONTENT ||
                ViewportConfigurationScope.isWindowScoped(sourceConfig) ||
                WindowBoundsState.matchesWindowConfiguration(packageName, sourceConfig) ||
                isLikelyWindowScopedRelativeConfiguration(packageName, sourceConfig, sourceResolution)
        val configurationOverrideEnabled =
            ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
                packageName,
                ViewportModePolicy.shouldApplyConfigurationOverride(policy, store, packageName),
                windowScoped,
            )
        if (!configurationOverrideEnabled) {
            recordViewportSkip(
                packageName, "resources_manager_key_override",
                "configuration_override_disabled",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=configuration_override_disabled")
            )
            return
        }
        if (!isEffectivelyEmpty(override)
            && shouldPreserveWindowLikeResourcesKeyOverride(
                sourceConfig, store, packageName, sourceTag
            )
        ) {
            recordViewportSkip(
                packageName, "resources_manager_key_override",
                "preserve_window_like_override",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=preserve_window_like_override")
            )
            return
        }
        copyViewportConfiguration(sourceConfig, targetConfig)
        targetConfig.fontScale = sourceConfig.fontScale
        applyResourceOverrides(
            targetConfig, store, packageName,
            "ResourcesManagerKey(" + sourceTag + ")", policy,
            viewportHandlingEnabled,
        )
        if (!hasViewportOverride(targetConfig, sourceConfig)) {
            recordViewportSkip(
                packageName, "resources_manager_key_override",
                "no_viewport_delta_after_resolution",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=no_viewport_delta_after_resolution")
            )
            return
        }
        copyViewportConfiguration(targetConfig, override)
    }

    /**
     * Resolves the frozen owner used by ResourcesManager configuration callbacks.
     *
     * WHAT IT IS FOR. Both the global Configuration hook and ResourcesKey hook use this route
     * before mutating viewport fields. Compat resolves to APP_PROCESS, so this manager cannot
     * become a second configuration writer in that mode.
     *
     * WHY SNAPSHOT FIRST. The process generation owns the route after installation; consulting
     * mutable prefs in each callback could switch owner in the middle of resource creation.
     * Before the snapshot exists, the configured mode is resolved from the store and policy;
     * compat still maps to the app-process owner.
     *
     * WHEN TO OVERTURN. When every Manager callback is passed an explicit immutable route, this
     * fallback resolution can move to the caller and this helper can be deleted.
     */
    private fun managerViewportRoute(
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
    ): ManagerViewportRoute {
        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport?.let {
            return ManagerViewportRoute(it.owner, it.mode)
        }
        val requestedMode = packageName?.takeIf { it.isNotBlank() }
            ?.let { store?.getTargetViewportApplyMode(it) }
        val mode = EffectiveModeResolver.resolveViewportMode(
            requestedMode,
            policy?.systemServerHooksEnabled ?: store?.isSystemServerHooksEnabled() == true,
        )
        val owner = if (mode == ViewportApplyMode.COMPAT) {
            RuntimeOwner.APP_PROCESS
        } else {
            RuntimeOwner.UNRESOLVED
        }
        return ManagerViewportRoute(owner, mode)
    }

    /**
     * Whether this Manager callback may project viewport Configuration fields.
     *
     * Compat assigns that mutation to the app-process ResourcesImpl route; the Manager hook
     * remains installed for font and creation integration. A system-owned result keeps the
     * existing Manager fallback when the caller enables it.
     *
     * If compat later moves its Configuration writer back to ResourcesManager as the sole
     * owner, this exclusion must be removed together with the ResourcesImpl compat writer.
     */
    internal fun managerConfigProjectionAllowed(
        viewportEnabled: Boolean,
        owner: RuntimeOwner,
        mode: String,
    ): Boolean = viewportEnabled &&
        !(owner == RuntimeOwner.APP_PROCESS && mode == ViewportApplyMode.COMPAT)

    private fun shouldApplyManagerConfigProjection(
        viewportEnabled: Boolean,
        route: ManagerViewportRoute,
    ): Boolean {
        val allowed = managerConfigProjectionAllowed(
            viewportEnabled,
            route.owner,
            route.mode,
        )
        if (viewportEnabled && !allowed) {
            RuntimeHotPathEvents.countRouteOnce(
                "viewport.owner_policy",
                "compat_manager_viewport_writer_disabled",
                "compat_manager_viewport_writer_disabled",
                "owner=" + route.owner + ", mode=" + route.mode,
            )
        }
        return allowed
    }

    private fun readResourcesManagerConfiguration(resourcesManager: Any): Configuration? {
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

    private fun readResourcesManagerDisplayMetrics(resourcesManager: Any): DisplayMetrics? {
        return runCatching {
            resourcesManager.javaClass.getDeclaredMethod("getDisplayMetrics").apply {
                isAccessible = true
            }.invoke(resourcesManager) as? DisplayMetrics
        }.getOrNull() ?: (readField(resourcesManager, "mResDisplayMetrics") as? DisplayMetrics)
    }

    private fun isEffectivelyEmpty(config: Configuration?): Boolean {
        return config != null && config.screenWidthDp <= 0 && config.screenHeightDp <= 0 && config.smallestScreenWidthDp <= 0 && config.densityDpi <= 0
    }

    private fun shouldReplaceResourcesKeyOverride(
        overrideConfig: Configuration?,
        baseConfig: Configuration?
    ): Boolean {
        if (overrideConfig == null || baseConfig == null) {
            return false
        }
        if (isEffectivelyEmpty(overrideConfig)) {
            return true
        }
        val hasViewportFields =
            overrideConfig.screenWidthDp > 0 || overrideConfig.screenHeightDp > 0 || overrideConfig.smallestScreenWidthDp > 0 || overrideConfig.densityDpi > 0
        if (!hasViewportFields) {
            return true
        }
        val sameBounds = (overrideConfig.screenWidthDp <= 0
                || overrideConfig.screenWidthDp == baseConfig.screenWidthDp)
                && (overrideConfig.screenHeightDp <= 0
                || overrideConfig.screenHeightDp == baseConfig.screenHeightDp)
                && (overrideConfig.smallestScreenWidthDp <= 0
                || overrideConfig.smallestScreenWidthDp == baseConfig.smallestScreenWidthDp)
        val sameDensity = overrideConfig.densityDpi <= 0
                || overrideConfig.densityDpi == baseConfig.densityDpi
        return sameBounds && sameDensity
    }

    private fun shouldPreserveWindowLikeResourcesKeyOverride(
        sourceConfig: Configuration?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String
    ): Boolean {
        if (sourceConfig == null || sourceConfig.screenWidthDp <= 0 || sourceConfig.screenHeightDp <= 0 || sourceConfig.smallestScreenWidthDp <= 0 || sourceConfig.densityDpi <= 0) {
            return false
        }
        val source = ViewportSourceSnapshot.fromConfiguration(
            ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER, sourceConfig, null
        )
        val resolution =
            TargetViewportWidthResolver.resolve(store, packageName, source)
        if (resolution.record == null) {
            return false
        }
        val displayResult =
            ViewportResolvedTarget.viewportResult(resolution, false)
        if (displayResult == null || displayResult.widthDp <= 0 || displayResult.heightDp <= 0 || displayResult.smallestWidthDp <= 0 || displayResult.densityDpi <= 0) {
            return false
        }
        val targetWidthAndDensity =
            sourceConfig.screenWidthDp == displayResult.widthDp && sourceConfig.smallestScreenWidthDp == displayResult.smallestWidthDp && sourceConfig.densityDpi == displayResult.densityDpi
        val shorterThanDisplayTarget = sourceConfig.screenHeightDp < displayResult.heightDp
        if (!targetWidthAndDensity || !shorterThanDisplayTarget) {
            return false
        }
        val message = ("DPIS_VIEWPORT ResourcesManagerKey(" + sourceTag
                + ") preserve window-like key: package=" + packageName
                + ", source=" + describeConfiguration(sourceConfig)
                + ", displayTarget=" + describeViewportResult(displayResult))
        logIfChanged(packageName + ":" + sourceTag + ":preserve-window-like-key", message)
        return true
    }

    private fun hasViewportOverride(target: Configuration?, source: Configuration?): Boolean {
        return target != null && source != null && (target.screenWidthDp != source.screenWidthDp || target.screenHeightDp != source.screenHeightDp || target.smallestScreenWidthDp != source.smallestScreenWidthDp || target.densityDpi != source.densityDpi)
    }

    private fun copyViewportConfiguration(source: Configuration, target: Configuration) {
        target.screenWidthDp = source.screenWidthDp
        target.screenHeightDp = source.screenHeightDp
        target.smallestScreenWidthDp = source.smallestScreenWidthDp
        target.densityDpi = source.densityDpi
    }

    private fun hasResourcesKeyFirstArg(method: Method): Boolean {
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
    private fun findConfigurationArgIndex(method: Method): Int {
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
    private fun configurationFromKey(key: Any?): Configuration? {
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

    private data class ManagerViewportRoute(
        val owner: RuntimeOwner,
        val mode: String,
    )

    /**
     * A creation method whose name is stable across releases.
     *
     * This is the fast path only. Android 17 reaches the same result through the frozen
     * `ResourcesKey` overloads, whose names the list above does not contain, so
     * [installResourceCreationHooks] also accepts any method that returns `Resources`
     * (see [returnsResources]).
     */
    private fun isResourceCreationMethod(methodName: String?): Boolean {
        return methodName != null
                && (methodName.contains("createResources")
                || methodName.contains("getOrCreateResources")
                || methodName.contains("createBaseTokenResources"))
    }

    /** A method that hands resources to a caller, whatever it is called. */
    private fun returnsResources(method: Method): Boolean =
        android.content.res.Resources::class.java.isAssignableFrom(method.returnType)

    /**
     * Selects the density to seed into stored metrics after Resources creation.
     *
     * COMPAT keeps source density in Configuration and projects target density into
     * ResourcesImpl.mMetrics. Use the generation's settled target for that route; other
     * owners seed the density already present in their Configuration.
     * Revisit this lookup if creation callbacks expose their final stored DisplayMetrics.
     */
    internal fun metricsDensityAfterCreation(
        packageName: String?,
        configurationDensityDpi: Int,
        viewportMode: String,
        generation: Long,
    ): Int {
        if (ViewportModePolicy.shouldWriteTargetConfigurationDensity(viewportMode)) {
            return configurationDensityDpi
        }
        return AppProcessDensityProjection.settledTargetFor(packageName, generation)
            ?.densityDpi
            ?.takeIf { it > 0 }
            ?: configurationDensityDpi
    }

    @JvmOverloads
    @JvmStatic
    fun applyResourceOverrides(
        config: Configuration?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        viewportHandlingEnabled: Boolean = true,
    ) {
        var store = store
        var packageName = packageName
        packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(store, packageName)
        store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(store, packageName)
        if (config == null) {
            recordViewportSkip(
                packageName, "resources_manager_config_override",
                "null_configuration",
                "source=" + sourceTag + ", reason=null_configuration"
            )
            return
        }
        ResourcesLifecycleEvidence.record(
            packageName,
            "ResourcesManager:$sourceTag",
            null,
            config,
            null,
        )
        if (ConfigurationTransientPolicy.isTransient(config)) {
            recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "transient_configuration",
                "source=" + sourceTag + ", reason=transient_configuration",
            )
            return
        }
        val fontScale = FontScaleOverride.resolveForResources(
            store, packageName, config.fontScale,
        )
        FontScaleOverride.applyToConfiguration(config, fontScale)
        val runtimeViewport = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport
        val managerRoute = managerViewportRoute(packageName, store, policy)
        val runtimeOwnsViewport = managerRoute.owner == RuntimeOwner.SYSTEM_SERVER
        val systemServerOwnsThisConfiguration = runtimeOwnsViewport &&
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(store, packageName, policy, config)
        if (!shouldApplyManagerConfigProjection(viewportHandlingEnabled, managerRoute)) return
        val targetSpec = runtimeViewport?.targetSpec ?: store?.getTargetViewportSpec(packageName)
        val effectiveViewportMode = managerRoute.mode
        if (runtimeViewport == null && effectiveViewportMode == ViewportApplyMode.SYSTEM &&
            targetSpec?.isEnabled == true &&
            !ViewportRuntimeMarkerBridge.read(
                packageName, targetSpec.fingerprint(), RuntimeClock.crossProcessMarkerMillis(),
            ).hit
        ) {
            recordViewportSkip(
                packageName, "resources_manager_config_override",
                "system_route_not_frozen", "source=$sourceTag, reason=system_route_not_frozen",
            )
            return
        }
        if (systemServerOwnsThisConfiguration) {
            recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "system_server_owns_configuration",
                "source=" + sourceTag + ", reason=system_server_owns_configuration" +
                    ", configMatchesWindow=" +
                    WindowBoundsState.matchesWindowConfiguration(packageName, config) +
                    ", windowScoped=" + ViewportConfigurationScope.isWindowScoped(config),
            )
            return
        }
        if (managerRoute.owner != RuntimeOwner.APP_PROCESS &&
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(store, packageName, policy, config)
        ) {
            ResourcesReadHookInstaller.retainPublishedDisplay(
                store,
                packageName,
                config,
                "resources_manager_config_override",
                sourceTag,
                "config",
            )
            recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "system_server_owns_relative_viewport",
                "source=" + sourceTag + ", reason=system_server_owns_relative_viewport",
            )
            return
        }
        val originalWidthDp = config.screenWidthDp
        val originalHeightDp = config.screenHeightDp
        val originalSmallestWidthDp = config.smallestScreenWidthDp
        val originalDensityDpi = config.densityDpi
        if (originalWidthDp <= 0 && originalHeightDp <= 0 && originalDensityDpi <= 0) {
            val seeded = publishedActivityViewport(store, packageName, runtimeViewport)
            if (seeded != null && sourceTag.contains("createResourcesForActivity")) {
                val seededResult = seeded
                ViewportOverride.apply(config, seededResult)
                val seededDetail = ("source=" + sourceTag
                        + ", mode=config, scope=display"
                        + ", widthDp=0->" + seededResult.widthDp
                        + ", heightDp=0->" + seededResult.heightDp
                        + ", smallestWidthDp=0->" + seededResult.smallestWidthDp
                        + ", densityDpi=0->" + seededResult.densityDpi
                        + ", fontScale=" + fontScale.original + "->" + config.fontScale)
                if (logIfChanged(
                        packageName + ":" + sourceTag + ":activity-seed",
                        "DPIS_VIEWPORT " + sourceTag + " activity seed: package=" + packageName
                                + ", " + seededDetail,
                    )
                ) {
                    RuntimeHotPathEvents.applied(
                        packageName,
                        "viewport",
                        "resources_manager_config_override",
                        seededDetail,
                    )
                }
                return
            }
            if (fontScale.changed) {
                val fontMessage = ("DPIS_FONT " + sourceTag + " override: package="
                        + packageName + ", fontScale "
                        + fontScale.original + " -> " + config.fontScale)
                logIfChanged(packageName + ":" + sourceTag + ":font-only", fontMessage)
            } else {
                recordViewportSkip(
                    packageName, "resources_manager_config_override",
                    "empty_viewport_configuration",
                    "source=" + sourceTag + ", reason=empty_viewport_configuration"
                )
            }
            return
        }
        val source = ViewportSourceSnapshot.fromConfiguration(
            ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER, config, null
        )
        val resolution =
            TargetViewportWidthResolver.resolve(store, packageName, source)
        val targetViewportWidth = if (resolution.hasTarget())
            resolution.effectiveSmallestWidthDp
        else
            null
        if (targetViewportWidth != null && resolution.spec.isEnabled) {
            ViewportRuntimeMarkerProbe.observeAppProcessProbe(
                packageName, resolution.spec, sourceTag
            )
        }
        val lane = configurationLane(packageName, config, store, policy)
        val windowScoped = lane == ViewportLaneResolver.Lane.WINDOW ||
                lane == ViewportLaneResolver.Lane.INSET_CONTENT ||
                isWindowScoped(config) ||
                WindowBoundsState.isWindowScopedForConfiguration(packageName, config) ||
                isLikelyWindowScopedRelativeConfiguration(packageName, config, resolution)
        val writeConfigurationDensity =
            ViewportModePolicy.shouldWriteTargetConfigurationDensity(effectiveViewportMode)
        val stableTarget =
            ViewportResolvedTarget.virtualDisplayResult(resolution, targetViewportWidth)
        val physicalWindowBounds = if (windowScoped)
            WindowBoundsState.pixelsForConfiguration(packageName, config)
        else
            null
        val resolvedRecordResult =
            ViewportResolvedTarget.viewportResult(resolution, windowScoped, config)
        val result = if (resolvedRecordResult != null)
            resolvedRecordResult
        else
            if (physicalWindowBounds != null) {
                ViewportOverride.deriveWindowScoped(
                    config,
                    if (targetViewportWidth != null) targetViewportWidth else 0,
                    stableTarget,
                    physicalWindowBounds.width,
                    physicalWindowBounds.height,
                )
            } else {
                ViewportOverride.derive(
                    config,
                    if (targetViewportWidth != null) targetViewportWidth else 0,
                    windowScoped,
                    stableTarget
                )
            }
        if (result == null) {
            if (fontScale.changed) {
                val fontMessage = ("DPIS_FONT " + sourceTag + " override: package="
                        + packageName + ", fontScale "
                        + fontScale.original + " -> " + config.fontScale)
                logIfChanged(packageName + ":" + sourceTag + ":font-only", fontMessage)
            } else {
                recordViewportSkip(
                    packageName, "resources_manager_config_override",
                    "no_viewport_result",
                    ("source=" + sourceTag
                            + ", reason=no_viewport_result"
                            + ", targetViewportWidthDp="
                            + describeNullable(targetViewportWidth))
                )
            }
            return
        }
        val sharedResult = VirtualDisplayPlan.derivePublishableResult(
            originalWidthDp,
            originalHeightDp,
            originalSmallestWidthDp,
            originalDensityDpi,
            0,
            0,
            result.smallestWidthDp
        )
        if (!windowScoped && resolution.spec.isEnabled && source != null && source.displayScoped()) {
            var canPublishRecord = true
            if (sharedResult != null) {
                canPublishRecord = VirtualDisplayState.setUnlessDerivedFromTargetConfig(
                    sharedResult, originalSmallestWidthDp, targetViewportWidth
                )
            }
            if (canPublishRecord) {
                VirtualDisplayState.publish(
                    packageName,
                    resolution.spec,
                    source,
                    result,
                    sharedResult,
                    ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                    com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
                )
            }
        }
        val needsViewportUpdate =
            result.widthDp != originalWidthDp || result.heightDp != originalHeightDp || result.smallestWidthDp != originalSmallestWidthDp || (result.densityDpi > 0 && result.densityDpi != originalDensityDpi)
        if (needsViewportUpdate && source != null && source.displayScoped()) {
            ViewportRuntimeMarkerBridge.publishRelativeResultIfChanged(
                packageName, resolution, source, result, windowScoped
            )
        }
        val applyToConfiguration = ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
            packageName,
            ViewportModePolicy.shouldApplyConfigurationOverride(
                policy, store, packageName, resolution, needsViewportUpdate,
            ),
            windowScoped,
        )
        if (!needsViewportUpdate
            && !fontScale.changed
        ) {
            val stableResult =
                VirtualDisplayState.getStableTargetResult(
                    packageName, originalSmallestWidthDp, targetViewportWidth
                )
            var stableTargetApplied = false
            if (writeConfigurationDensity && result.densityDpi <= 0 && stableResult != null &&
                stableResult.densityDpi > 0 && config.densityDpi != stableResult.densityDpi
            ) {
                DensityWriteTrace.instant(
                    "resources_manager_stable_config",
                    stableResult.densityDpi,
                    "from=${config.densityDpi}",
                )
                config.densityDpi = stableResult.densityDpi
                stableTargetApplied = true
                val message = ("DPIS_VIEWPORT " + sourceTag
                        + " stable target: package=" + packageName
                        + ", targetViewportWidthDp=" + describeNullable(targetViewportWidth)
                        + ", actual=" + describeConfiguration(config)
                        + ", widthDp " + originalWidthDp
                        + " -> " + config.screenWidthDp
                        + ", heightDp " + originalHeightDp
                        + " -> " + config.screenHeightDp
                        + ", smallestWidthDp " + originalSmallestWidthDp
                        + " -> " + config.smallestScreenWidthDp
                        + ", densityDpi " + originalDensityDpi
                        + " -> " + config.densityDpi
                        + ", fontScale " + fontScale.original
                        + " -> " + config.fontScale)
                logIfChanged(packageName + ":" + sourceTag + ":stable-target", message)
            }
            if (!stableTargetApplied) {
                recordViewportSkip(
                    packageName, "resources_manager_config_override",
                    "stable_configuration",
                    ("source=" + sourceTag
                            + ", reason=stable_configuration"
                            + ", targetViewportWidthDp="
                            + describeNullable(targetViewportWidth))
                )
            }
            return
        }
        if (applyToConfiguration && needsViewportUpdate) {
            ViewportOverride.apply(config, result, writeConfigurationDensity)
        }
        val modeLabel = if (applyToConfiguration) "config" else "metrics"
        val detail = ("source=" + sourceTag
                + ", mode=" + modeLabel
                + ", scope=" + (if (windowScoped) "window" else "display")
                + ", targetViewportWidthDp=" + describeNullable(targetViewportWidth)
                + ", widthDp=" + originalWidthDp + "->" + result.widthDp
                + ", heightDp=" + originalHeightDp + "->" + result.heightDp
                + ", smallestWidthDp=" + originalSmallestWidthDp + "->"
                + result.smallestWidthDp
                + ", densityDpi=" + originalDensityDpi + "->" + config.densityDpi
                + ", targetMetricsDensityDpi=" + result.densityDpi
                + ", fontScale=" + fontScale.original + "->" + config.fontScale)
        val message = ("DPIS_VIEWPORT " + sourceTag + " (" + modeLabel
                + ") override: package=" + packageName
                + ", targetViewportWidthDp=" + describeNullable(targetViewportWidth)
                + ", scope=" + (if (windowScoped) "window" else "display")
                + ", target=" + describeViewportResult(result)
                + ", actual=" + describeConfiguration(config)
                + ", widthDp "
                + originalWidthDp + " -> " + result.widthDp
                + ", heightDp " + originalHeightDp + " -> " + result.heightDp
                + ", smallestWidthDp " + originalSmallestWidthDp + " -> "
                + result.smallestWidthDp
                + ", densityDpi " + originalDensityDpi + " -> " + config.densityDpi
                + ", targetMetricsDensityDpi " + result.densityDpi
                + ", fontScale " + fontScale.original + " -> " + config.fontScale)
        if (logIfChanged(packageName + ":" + sourceTag, message)) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_manager_config_override",
                detail
            )
        }
    }

    private fun publishedActivityViewport(
        store: DpisConfigStore?,
        packageName: String?,
        runtimeViewport: ViewportRouteDecision? = null,
    ): ViewportOverride.Result? {
        if (runtimeViewport?.owner == RuntimeOwner.APP_PROCESS &&
            runtimeViewport.mode == ViewportApplyMode.COMPAT
        ) return null
        val current = VirtualDisplayState.getForPackage(packageName)
        if (current != null && current.widthDp > 0 && current.densityDpi > 0) {
            return ViewportOverride.Result(
                current.widthDp,
                current.heightDp,
                current.smallestWidthDp,
                current.densityDpi,
            )
        }
        if (packageName.isNullOrBlank()) return null
        val spec = (runtimeViewport?.targetSpec ?: store?.getTargetViewportSpec(packageName))?.takeIf { it.isEnabled }
            ?: return null
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            spec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        val record = marker.record
        if (!marker.hit || record == null || record.resultWidthDp <= 0 || record.resultDensityDpi <= 0) {
            return null
        }
        return ViewportOverride.Result(
            record.resultWidthDp,
            record.resultHeightDp,
            record.resultSmallestWidthDp,
            record.resultDensityDpi,
        )
    }

    private fun logIfChanged(key: String?, message: String): Boolean {
        if (key == null) {
            DpisLog.i(message)
            return true
        }
        val previous = LAST_MESSAGES.put(key, message)
        if (message != previous) {
            DpisLog.i(message)
            return true
        }
        return false
    }


    /** Configuration-only adapter for the shared lane resolver. */
    private fun configurationLane(
        packageName: String?,
        config: Configuration,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
    ): ViewportLaneResolver.Lane {
        val densityDpi = config.densityDpi
        val metrics = DisplayMetrics().apply {
            if (densityDpi > 0) {
                widthPixels = (config.screenWidthDp * (densityDpi / 160f)).toInt()
                heightPixels = (config.screenHeightDp * (densityDpi / 160f)).toInt()
            }
        }
        val context = RelativeViewportOwnership.resolveContext(store, packageName, policy)
        return ViewportLaneResolver.resolve(packageName, config, metrics, context.record).lane
    }

    private fun isLikelyWindowScopedRelativeConfiguration(
        packageName: String?,
        config: Configuration,
        resolution: ViewportTargetResolution,
    ): Boolean {
        if (config.screenWidthDp <= 0 || config.screenHeightDp <= 0) {
            return false
        }
        val reference = ViewportConfigurationScope.publishedRelativeResult(packageName, resolution)
            ?: return false
        if (WindowBoundsState.isRecentWindow(packageName, reference)) {
            return true
        }
        return ViewportConfigurationScope.isDifferentDisplayAspect(
            config.screenWidthDp,
            config.screenHeightDp,
            reference.widthDp,
            reference.heightDp,
        )
    }

    private fun recordViewportSkip(
        packageName: String?,
        routeName: String?,
        reason: String?,
        detail: String?
    ) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key(
                "skip",
                packageName ?: "",
                routeName ?: "",
                reason ?: "",
            ),
        ) { detail ?: "" }
        if (sample.emit) {
            RuntimeHotPathEvents.skipped(
                packageName,
                "viewport",
                routeName,
                sample.detail
            )
        }
    }

    @JvmStatic
    fun resetHotPathSamplerForTest() {
        HOTPATH_SAMPLER.resetForTest()
    }

    private fun readField(target: Any?, fieldName: String): Any? {
        if (target == null) {
            return null
        }
        try {
            val field = target.javaClass.getDeclaredField(fieldName)
            field.isAccessible = true
            return field.get(target)
        } catch (ignored: ReflectiveOperationException) {
            return null
        } catch (ignored: RuntimeException) {
            return null
        }
    }

    private fun describeConfiguration(config: Configuration?): String {
        if (config == null) {
            return "null"
        }
        return ("{widthDp=" + config.screenWidthDp
                + ",heightDp=" + config.screenHeightDp
                + ",smallestWidthDp=" + config.smallestScreenWidthDp
                + ",densityDpi=" + config.densityDpi
                + ",fontScale=" + config.fontScale + "}")
    }

    private fun describeViewportResult(result: ViewportOverride.Result?): String {
        if (result == null) {
            return "null"
        }
        return ("{widthDp=" + result.widthDp
                + ",heightDp=" + result.heightDp
                + ",smallestWidthDp=" + result.smallestWidthDp
                + ",densityDpi=" + result.densityDpi + "}")
    }

    private fun describeNullable(value: Int?): String {
        return if (value == null) "none" else value.toString()
    }
}
