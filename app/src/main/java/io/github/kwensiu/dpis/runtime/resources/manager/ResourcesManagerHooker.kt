package io.github.kwensiu.dpis.runtime.resources.manager

import android.annotation.SuppressLint
import android.content.res.Configuration
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.diagnostics.resources.ResourceMetricsEvidence
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.runtime.resources.ConfigurationPixelDensity
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplProjectionWriter
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.ConfigurationProjectionProvenance
import java.lang.reflect.Method
import kotlin.concurrent.Volatile

object ResourcesManagerHooker {
    private const val HOOK_ID_APPLY_CONFIGURATION =
        "resources_manager_apply_configuration_to_resources"
    private const val HOOK_ID_UPDATE_RESOURCES_FOR_ACTIVITY =
        "resources_manager_update_resources_for_activity"
    private const val HOOK_ID_RESOURCE_CREATION_PREFIX =
        "resources_manager_resource_creation_config"
    private const val HOOK_ID_RESOURCES_KEY_PREFIX = "resources_manager_create_resources_impl_key"

    @Volatile
    private var hookInstalled = false

    @JvmStatic
    fun resetForHotReload() {
        hookInstalled = false
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore,
        apiCapabilities: HookCapabilities
    ) {
        install(xposed, packageName, store, HookRuntimePolicy.fromStore(store), apiCapabilities)
    }

    // Hooking ResourcesManager's private configuration path keeps target resource projections current.
    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: HookCapabilities,
        viewportHandlingEnabled: Boolean = true,
    ) {
        if (hookInstalled) {
            return
        }
        synchronized(ResourcesManagerHooker::class.java) {
            if (hookInstalled) {
                return
            }
            val bootClassLoader = ClassLoader.getSystemClassLoader()
            val resourcesManagerClass = Class.forName(
                "android.app.ResourcesManager", false, bootClassLoader
            )
            val applyConfigurationMethod = ResourceCreationInputs.applyConfigurationMethod(
                resourcesManagerClass, bootClassLoader,
            )
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(applyConfigurationMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_APPLY_CONFIGURATION
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    val config = chain.getArg(0) as Configuration?
                    interceptConfiguration(
                        config, store, packageName, "ResourcesManager", policy, viewportHandlingEnabled,
                    ) { chain.proceed() }
                })

            val updateResourcesForActivityMethod =
                ResourceCreationInputs.resolveUpdateResourcesForActivityMethod(
                    resourcesManagerClass, bootClassLoader
                )
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(updateResourcesForActivityMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_UPDATE_RESOURCES_FOR_ACTIVITY
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    val overrideConfig = chain.getArg(1) as Configuration?
                    interceptConfiguration(
                        overrideConfig, store, packageName, "ResourcesManagerActivity",
                        policy, viewportHandlingEnabled,
                    ) { chain.proceed() }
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

    internal fun interceptConfiguration(
        config: Configuration?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String,
        policy: HookRuntimePolicy?,
        viewportHandlingEnabled: Boolean,
        creation: ResourceCreationInputs.ConfigurationArgument? = null,
        proceed: () -> Any?,
    ): Any? {
        if (config == null) return proceed()
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
        var projection: ConfigurationProjectionProvenance? = null
        ResourcesManagerConfiguration.applyResourceOverrides(
            config, store, packageName, sourceTag, policy, viewportHandlingEnabled,
            creation?.identity,
            generation.takeIf { viewportHandlingEnabled || creation != null },
            projectionObserver = { projection = it },
        )
        return ConfigurationPixelDensity.duringManagerCall(config, projection, creation != null) {
            val created = proceed()
            if (creation != null && created != null) {
                seedCreatedResources(config, creation.identity, created, packageName, store, policy)
            }
            created
        }
    }

    private fun installResourceCreationHooks(
        xposed: HookBackend,
        resourcesManagerClass: Class<*>,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: HookCapabilities,
        viewportHandlingEnabled: Boolean,
    ): Int {
        return hookMatchingMethods(
            xposed,
            resourcesManagerClass.declaredMethods,
            apiCapabilities,
            HOOK_ID_RESOURCE_CREATION_PREFIX,
            { method ->
                when {
                    ResourceCreationInputs.isResourceCreationHookCandidate(method) -> 0
                    else -> -1
                }.takeIf { it >= 0 }
            },
        ) { method, chain ->
            val input = ResourceCreationInputs.configurationArgument(method, chain)
            val config = input?.configuration
            val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            if (input?.identity != null && config != null && generation != null) {
                ResourceProjectionRegistry.bind(
                    input.identity,
                    packageName,
                    generation,
                    config,
                    ResourceCreationInputs.readResourcesManagerDisplayMetrics(chain.thisObject),
                )
            }
            interceptConfiguration(
                config, store, packageName, "ResourcesManagerCreate(${method.name})",
                policy, viewportHandlingEnabled, input,
            ) { chain.proceed() }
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
        config: Configuration,
        sourceIdentity: Any?,
        created: Any,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
    ) {
        val implementation = ResourcesImplStoredMetrics.implementationOf(created) ?: return
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
        if (generation != null && sourceIdentity != null) {
            ResourceProjectionRegistry.aliasResources(
                created, sourceIdentity, implementation, packageName, generation,
            )
        }
        val before = ResourcesImplStoredMetrics.peek(implementation) ?: return
        val conversionDensity = ConfigurationPixelDensity.resolve(
            implementation, packageName, config, created = true,
            missingPixels = before.widthPixels <= 0 || before.heightPixels <= 0,
        )
        if (config.densityDpi <= 0 && conversionDensity == null) return
        val createdRoute = ResourcesManagerConfiguration.managerViewportRoute(packageName, store, policy)
        val targetDensity = metricsDensityAfterCreation(
            packageName, config.densityDpi, createdRoute.mode, generation,
        ).takeIf { it > 0 } ?: conversionDensity ?: return
        val seed = ResourceMetricsEvidence.beginSeed(before)
        val traceSeed = if (BuildConfig.DEBUG) seed > 0 else RuntimeTransport.isCaptureActive
        if (traceSeed) {
            RuntimeHotPathEvents.event(
                packageName,
                "viewport",
                "resources_manager_creation_boundary",
                "before_seed",
                "createdIdentity=${ResourcesImplStoredMetrics.implementationIdentity(created)}, " +
                        "storedIdentity=${ResourcesImplStoredMetrics.storedMetricsIdentity(created)}, " +
                        "configDpi=${config.densityDpi}, targetDpi=$targetDensity, " +
                        "storedDpi=${before.densityDpi}, mode=${createdRoute.mode}, generation=$generation" +
                        ResourceMetricsEvidence.seedDetail(seed, implementation, before, conversionDensity),
            )
        }
        val beforeDpi = before.densityDpi
        val applied = ResourcesImplProjectionWriter.applyCreationSeed(
            implementation,
            targetDensity,
            config.fontScale,
            configuration = config.takeIf { conversionDensity != null },
            configurationPixelDensityDpi = conversionDensity,
        )
        if (traceSeed && RuntimeTransport.isCaptureActive) {
            val after = ResourcesImplStoredMetrics.peek(implementation)
            RuntimeHotPathEvents.event(
                packageName,
                "viewport",
                "resources_manager_creation_boundary",
                "after_seed",
                "createdIdentity=${ResourcesImplStoredMetrics.implementationIdentity(created)}, " +
                        "storedIdentity=${ResourcesImplStoredMetrics.storedMetricsIdentity(created)}, " +
                        "configDpi=${config.densityDpi}, targetDpi=$targetDensity, " +
                        "storedDpi=${after?.densityDpi}, beforeDpi=$beforeDpi, " +
                        "applied=$applied, mode=${createdRoute.mode}, generation=$generation" +
                        ResourceMetricsEvidence.seedDetail(seed, implementation, after, conversionDensity),
            )
        }
    }

    private fun installResourcesKeyHooks(
        xposed: HookBackend,
        resourcesManagerClass: Class<*>,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        apiCapabilities: HookCapabilities,
        viewportHandlingEnabled: Boolean,
    ): Int {
        return hookMatchingMethods(
            xposed,
            resourcesManagerClass.declaredMethods,
            apiCapabilities,
            HOOK_ID_RESOURCES_KEY_PREFIX,
            { method ->
                if (method.name == "createResourcesImpl" && ResourceCreationInputs.hasResourcesKeyFirstArg(
                        method
                    )
                ) {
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
            chain.proceed()
        }
    }

    private fun hookMatchingMethods(
        xposed: HookBackend,
        methods: Array<Method>,
        apiCapabilities: HookCapabilities,
        hookIdPrefix: String,
        argumentIndex: (Method) -> Int?,
        intercept: (Method, HookBackend.Chain) -> Any?,
    ): Int {
        val hookedMethods = HashSet<Method>()
        var hookedCount = 0
        for (method in methods) {
            if (argumentIndex(method) == null || !hookedMethods.add(method)) continue
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                hookIdPrefix + "#" + method.toGenericString(),
            ).intercept(Hooker { chain: HookBackend.Chain ->
                intercept(method, chain)
            })
            hookedCount++
        }
        return hookedCount
    }

    @JvmStatic
    @JvmOverloads
    fun maybeApplyKeyOverride(
        resourcesManager: Any?,
        key: Any?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        viewportHandlingEnabled: Boolean = true,
    ) = ResourcesKeyOverrides.maybeApplyKeyOverride(
        resourcesManager, key, store, packageName, sourceTag, policy, viewportHandlingEnabled,
    )

    @JvmStatic
    @JvmOverloads
    fun applyResourceOverrides(
        config: Configuration?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        viewportHandlingEnabled: Boolean = true,
        managerResourceIdentity: Any? = null,
        managerGeneration: Long? = null,
    ) = ResourcesManagerConfiguration.applyResourceOverrides(
        config, store, packageName, sourceTag, policy, viewportHandlingEnabled,
        managerResourceIdentity, managerGeneration,
    )

    internal fun managerConfigProjectionAllowed(
        viewportEnabled: Boolean,
        owner: RuntimeOwner,
        mode: String,
    ) = ResourcesManagerConfiguration.managerConfigProjectionAllowed(viewportEnabled, owner, mode)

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
        generation: Long?,
    ): Int {
        if (ViewportModePolicy.shouldWriteTargetConfigurationDensity(viewportMode)) {
            return configurationDensityDpi
        }
        return generation?.let {
            io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                packageName,
                it,
            )
        }
            ?.densityDpi
            ?.takeIf { it > 0 }
            ?: configurationDensityDpi
    }

    @JvmStatic
    fun resetHotPathSamplerForTest() = ResourcesManagerDiagnostics.resetHotPathSamplerForTest()
}
