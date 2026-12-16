package io.github.kwensiu.dpis.runtime.modern

import io.github.kwensiu.dpis.wechat.WechatDpiRouteCoordinator
import io.github.kwensiu.dpis.config.ConfigSnapshotLoader
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.runtime.RuntimeApplicationInfoRef
import io.github.kwensiu.dpis.runtime.RuntimeClassLoaderRef
import io.github.kwensiu.dpis.runtime.RuntimeCoordinator
import io.github.kwensiu.dpis.runtime.RuntimeDecision
import io.github.kwensiu.dpis.runtime.RuntimeHost
import io.github.kwensiu.dpis.runtime.RuntimeLifecycleEvent
import io.github.kwensiu.dpis.runtime.RuntimePhase
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.lifecycle.ModuleRuntimeStateReporter
import io.github.kwensiu.dpis.runtime.lifecycle.XposedSelfActivation
import io.github.kwensiu.dpis.runtime.installation.FlutterRetryLifecycleSource
import io.github.kwensiu.dpis.runtime.installation.QqManagerMetricsRetryLifecycleSource
import io.github.kwensiu.dpis.runtime.installation.PackageReadySupplements
import io.github.kwensiu.dpis.runtime.installation.TypefaceRetryLifecycleSource
import io.github.kwensiu.dpis.runtime.installation.RuntimeConfiguration
import io.github.kwensiu.dpis.runtime.installation.RuntimeHookInstallation
import io.github.kwensiu.dpis.runtime.installation.RuntimeInstallLog
import io.github.kwensiu.dpis.runtime.systemserver.HookDiagnostics
import io.github.kwensiu.dpis.runtime.systemserver.HostProcess
import io.github.libxposed.api.XposedModuleInterface

class ModernRuntime(
    private val backend: HookBackend,
    openConfigStore: () -> DpisConfigStore,
    openFontLibrary: () -> LibraryStore,
) {
    private val coordinator = RuntimeCoordinator()
    private val configuration = RuntimeConfiguration(backend, openConfigStore)
    private val diagnostics = RuntimeInstallLog(backend)
    private val installation =
        RuntimeHookInstallation(backend, coordinator, configuration, diagnostics, openConfigStore, openFontLibrary)
    private val supplements = PackageReadySupplements(backend, coordinator, diagnostics, openFontLibrary)
    private val reload = ModernReloadSession(
        backend,
        coordinator,
        configuration,
        installation,
        supplements,
        diagnostics
    )
    private var firstPackageReadyLogged = false
    private val currentProcessName: String
        get() = coordinator.snapshot().processName ?: "unknown"
    private val moduleLoadedObserved: Boolean
        get() = coordinator.snapshot().moduleLoadedObserved
    private val systemServerInstallAttempted: Boolean
        get() = coordinator.snapshot().systemServerInstallAttempted

    @Synchronized
    fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        val moduleDispatch = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.MODULE_LOADED,
                sourceTag = "module-loaded",
                host = host(param.processName),
                processName = param.processName,
                capabilities = configuration.runtimeCapabilities(),
            ),
        )
        installation.consumeDispatch(moduleDispatch) {
            val store = configuration.reloadStore()
            DpisLog.setLoggingEnabled(store.isGlobalLogEnabled())
            val message =
                "module loaded: process=${param.processName}, marker=${HookDiagnostics.BUILD_MARKER}"
            if (HostProcess.isSystemServer(param.processName, "")) {
                ModuleRuntimeStateReporter.reportSystemServerLoaded()
            }
            HookDiagnostics.recordPending(message)
            DpisLog.i(message)
            diagnostics.log(android.util.Log.INFO, "DPIS " + message)
            try {
                WechatDpiRouteCoordinator.handleModuleLoaded(backend, param.processName)
                moduleDispatch.decisions.filterIsInstance<RuntimeDecision.InstallSystemServer>()
                    .firstOrNull()?.let { decision ->
                    val policy = configuration.systemServerPolicy(store, param.processName)
                    installation.maybeInstallSystemServerHooks(store, policy, decision.request)
                }
                moduleDispatch.decisions.filterIsInstance<RuntimeDecision.InstallAppProcess>()
                    .firstOrNull()?.let { decision ->
                    installation.maybeInstallAppProcessFromModuleLoaded(
                        store,
                        param.processName,
                        decision.request
                    )
                }
            } catch (throwable: Throwable) {
                installation.releaseInstallRequests(moduleDispatch)
                diagnostics.raw(
                    "module-loaded app hook install failed: process=${param.processName}, " +
                            "error=${throwable.javaClass.name}: ${throwable.message}",
                )
                DpisLog.e(
                    "module-loaded app hook install failed: process=${param.processName}",
                    throwable
                )
            }
        }
    }

    @Synchronized
    fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        val store = configuration.store()
        var processName = currentProcessName
        if (!HostProcess.isSystemServer(processName, "android")) {
            processName = "system"
        }
        val dispatch = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.SYSTEM_SERVER_STARTING,
                sourceTag = "system-server-starting",
                host = RuntimeHost.SYSTEM_SERVER,
                processName = processName,
                packageName = "android",
                classLoader = RuntimeClassLoaderRef(param.classLoader),
                capabilities = configuration.runtimeCapabilities(),
            ),
        )
        installation.consumeDispatch(dispatch) {
            val policy = configuration.systemServerPolicy(store, processName)
            diagnostics.bridge(
                "system_server starting hook install enter: process=$processName, " +
                        "classLoader=${param.classLoader?.javaClass?.name ?: "null"}",
            )
            dispatch.decisions.filterIsInstance<RuntimeDecision.InstallSystemServer>().firstOrNull()
                ?.let { decision ->
                    installation.maybeInstallSystemServerHooks(store, policy, decision.request)
                }
        }
    }

    @Synchronized
    fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        val processName = resolveProcessName()
        diagnostics.log(
            android.util.Log.INFO,
            "DPIS onPackageLoaded enter: process=$processName, package=${param.packageName}",
        )
        val store = configuration.store()
        val dispatch = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.PACKAGE_LOADED,
                sourceTag = "package-loaded",
                host = host(processName),
                processName = processName,
                packageName = param.packageName,
                capabilities = configuration.runtimeCapabilities(),
            ),
        )
        try {
            dispatch.decisions.filterIsInstance<RuntimeDecision.InstallAppProcess>().firstOrNull()
                ?.let { decision ->
                    installation.maybeInstallAppProcessFromPackageLoaded(
                        store,
                        processName,
                        param.packageName,
                        decision.request,
                    )
                }
        } catch (throwable: Throwable) {
            installation.releaseInstallRequests(dispatch)
            diagnostics.raw(
                "package-loaded app hook install failed: process=$processName, " +
                        "package=${param.packageName}, error=${throwable.javaClass.name}: " +
                        throwable.message,
            )
            DpisLog.e(
                "package-loaded app hook install failed: process=$processName, package=${param.packageName}",
                throwable,
            )
        }
    }

    @Synchronized
    fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        diagnostics.log(
            android.util.Log.INFO,
            "DPIS onPackageReady enter: process=$currentProcessName, package=${param.packageName}",
        )
        val dispatch = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.PACKAGE_READY,
                sourceTag = "package-ready",
                host = host(currentProcessName),
                processName = currentProcessName,
                packageName = param.packageName,
                classLoader = RuntimeClassLoaderRef(param.classLoader),
                applicationInfo = param.applicationInfo?.let(::RuntimeApplicationInfoRef),
                capabilities = configuration.runtimeCapabilities(),
            ),
        )
        installation.consumeDispatch(dispatch) {
            dispatch.decisions.filterIsInstance<RuntimeDecision.SelfActivate>().firstOrNull()
                ?.let { decision ->
                    XposedSelfActivation.markIfSelfPackage(
                        decision.packageName,
                        decision.classLoader.value as ClassLoader,
                        "libxposed-package-ready",
                    )
                }
            val appInstall =
                dispatch.decisions.filterIsInstance<RuntimeDecision.InstallAppProcess>()
                    .firstOrNull()?.request
            val packageSupplements =
                dispatch.decisions.filterIsInstance<RuntimeDecision.PackageReadySupplements>()
                    .firstOrNull()?.request
            val store = configuration.store()
            val snapshot = ConfigSnapshotLoader.fromStore(store)
            val systemPolicy = configuration.systemServerPolicy(store, currentProcessName)
            val appProcessPolicy = configuration.hookedPolicy(store)
            DpisLog.setLoggingEnabled(appProcessPolicy.globalLogEnabled)
            diagnostics.log(
                android.util.Log.INFO,
                "DPIS package ready: process=$currentProcessName, package=${param.packageName}",
            )
            if (dispatch.decisions.any { it === RuntimeDecision.FlushDiagnostics }) {
                HookDiagnostics.flushPending()
            }
            dispatch.decisions.filterIsInstance<RuntimeDecision.InstallSystemServer>().firstOrNull()
                ?.let { decision ->
                    installation.maybeInstallSystemServerHooks(
                        store,
                        systemPolicy,
                        decision.request
                    )
                }
            maybeLogFirstPackageReady(param.packageName)
            WechatDpiRouteCoordinator.handlePackageReady(backend, param, currentProcessName)
            if (appInstall != null) {
                coordinator.reportInstallOutcome(
                    RuntimeHost.APP_PROCESS,
                    installation.installAppProcessHooksIfConfigured(
                        store,
                        appProcessPolicy,
                        snapshot,
                        param.packageName,
                        appInstall.sourceTag,
                        param.classLoader,
                    ),
                )
            }
            if (packageSupplements != null) {
                val supplementsClassLoader = packageSupplements.classLoader.value as ClassLoader
                supplements.bindQqManagerMetricsOwner(
                    store = store,
                    processName = packageSupplements.processName,
                    packageName = packageSupplements.packageName,
                    classLoader = supplementsClassLoader,
                    lifecycleSource = QqManagerMetricsRetryLifecycleSource.PACKAGE_READY,
                )
                supplements.installChromiumViewportProbe(
                    packageSupplements.packageName,
                    supplementsClassLoader
                )
                supplements.retryTypefaceHooksWithPackageReady(
                    store = store,
                    snapshot = snapshot,
                    packageName = packageSupplements.packageName,
                    processName = packageSupplements.processName,
                    lifecycleSource = TypefaceRetryLifecycleSource.PACKAGE_READY,
                )
                supplements.retryFlutterHooksWithAppClassLoader(
                    store,
                    snapshot,
                    supplementsClassLoader,
                    packageSupplements.packageName,
                    FlutterRetryLifecycleSource.PACKAGE_READY,
                )
                supplements.retryTypefaceFlutterProbe(
                    snapshot,
                    supplementsClassLoader,
                    packageSupplements.packageName
                )
            }
        }
    }

    @Synchronized
    fun onHotReloading(param: XposedModuleInterface.HotReloadingParam): Boolean =
        reload.onHotReloading(param)

    @Synchronized
    fun onHotReloaded(
        param: XposedModuleInterface.HotReloadedParam,
        oldHandles: List<HookBackend.HookHandle>
    ) {
        reload.onHotReloaded(param, oldHandles) { firstPackageReadyLogged = false }
    }

    private fun resolveProcessName(): String {
        val processName = currentProcessName
        if (RuntimeConfiguration.isKnownProcessName(processName)) {
            return processName
        }
        val runtimeName = RuntimeConfiguration.runtimeProcessName()
        if (RuntimeConfiguration.isKnownProcessName(runtimeName)) {
            return runtimeName!!
        }
        return processName
    }

    private fun host(processName: String): RuntimeHost =
        if (HostProcess.isSystemServer(
                processName,
                ""
            )
        ) RuntimeHost.SYSTEM_SERVER else RuntimeHost.APP_PROCESS

    private fun maybeLogFirstPackageReady(packageName: String) {
        if (firstPackageReadyLogged) {
            return
        }
        synchronized(this) {
            if (firstPackageReadyLogged) {
                return
            }
            DpisLog.i(
                HookDiagnostics.buildPackageReadyStateLog(
                    currentProcessName,
                    packageName,
                    moduleLoadedObserved,
                    systemServerInstallAttempted,
                ),
            )
            firstPackageReadyLogged = true
        }
    }
}
