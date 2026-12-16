package io.github.kwensiu.dpis.runtime.modern

import android.content.pm.ApplicationInfo
import io.github.kwensiu.dpis.wechat.WechatDpiRouteCoordinator
import io.github.kwensiu.dpis.config.ConfigSnapshotLoader
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.runtime.RuntimeApplicationInfoRef
import io.github.kwensiu.dpis.runtime.RuntimeClassLoaderRef
import io.github.kwensiu.dpis.runtime.RuntimeCoordinator
import io.github.kwensiu.dpis.runtime.RuntimeDecision
import io.github.kwensiu.dpis.runtime.RuntimeHost
import io.github.kwensiu.dpis.runtime.RuntimeLifecycleEvent
import io.github.kwensiu.dpis.runtime.RuntimePhase
import io.github.kwensiu.dpis.runtime.RuntimeReplayState
import io.github.kwensiu.dpis.runtime.application.AppProcessHotReloadResetter
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.installation.FlutterRetryLifecycleSource
import io.github.kwensiu.dpis.runtime.installation.QqManagerMetricsRetryLifecycleSource
import io.github.kwensiu.dpis.runtime.installation.PackageReadySupplements
import io.github.kwensiu.dpis.runtime.installation.TypefaceRetryLifecycleSource
import io.github.kwensiu.dpis.runtime.installation.RuntimeConfiguration
import io.github.kwensiu.dpis.runtime.installation.RuntimeHookInstallation
import io.github.kwensiu.dpis.runtime.installation.RuntimeInstallLog
import io.github.kwensiu.dpis.runtime.systemserver.HostProcess
import io.github.libxposed.api.XposedModuleInterface

internal class ModernReloadSession(
    private val backend: HookBackend,
    private val coordinator: RuntimeCoordinator,
    private val configuration: RuntimeConfiguration,
    private val installation: RuntimeHookInstallation,
    private val supplements: PackageReadySupplements,
    private val diagnostics: RuntimeInstallLog,
) {
    private val currentProcessName: String
        get() = coordinator.snapshot().processName ?: "unknown"
    private val moduleLoadedObserved: Boolean
        get() = coordinator.snapshot().moduleLoadedObserved
    private val systemServerInstallAttempted: Boolean
        get() = coordinator.snapshot().systemServerInstallAttempted
    private val appProcessInstallAttempted: Boolean
        get() = coordinator.snapshot().appProcessInstallAttempted

    fun onHotReloading(param: XposedModuleInterface.HotReloadingParam): Boolean {
        hotReloadObservation("onHotReloading")
        diagnostics.log(
            android.util.Log.INFO,
            "DPIS hot reload begin: process=$currentProcessName",
        )
        RuntimeEvents.recordHotReload(
            currentProcessName,
            "runtime",
            "begin",
            "hot reload begin: process=$currentProcessName",
        )
        val replayState = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.HOT_RELOADING,
                sourceTag = "hot-reloading",
                host = host(currentProcessName),
                processName = currentProcessName,
                capabilities = configuration.runtimeCapabilities(),
            ),
        ).decisions.filterIsInstance<RuntimeDecision.CaptureReplayState>().first().state
        param.setSavedInstanceState(
            arrayOf(
                replayState.processName,
                replayState.packageName,
                replayState.packageClassLoader?.value,
                replayState.applicationInfo?.value,
                replayState.systemServerClassLoader?.value,
            ),
        )
        return true
    }

    fun onHotReloaded(
        param: XposedModuleInterface.HotReloadedParam,
        oldHandles: List<HookBackend.HookHandle>,
        resetPackageReadyObservation: () -> Unit,
    ) {
        hotReloadObservation("onHotReloaded.beforeReset", oldHandles)
        val savedState = param.getSavedInstanceState()
        val saved = restoreHotReloadState(savedState)
        val replayProcessName = saved.processName ?: currentProcessName
        val dispatch = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.HOT_RELOADED,
                sourceTag = "hot-reload",
                host = host(replayProcessName),
                processName = replayProcessName,
                capabilities = configuration.runtimeCapabilities(),
                replayState = if (savedState == null) null else RuntimeReplayState(
                    processName = saved.processName,
                    packageName = saved.packageName,
                    packageClassLoader = saved.classLoader?.let(::RuntimeClassLoaderRef),
                    applicationInfo = saved.applicationInfo?.let(::RuntimeApplicationInfoRef),
                    systemServerClassLoader = saved.systemServerClassLoader?.let(::RuntimeClassLoaderRef),
                    moduleLoadedObserved = moduleLoadedObserved || savedState != null,
                ),
                oldHookIds = oldHandles.map(HookBackend.HookHandle::id),
            ),
        )
        installation.consumeDispatch(dispatch) {
            resetPackageReadyObservation()
            val systemServerReconciled = dispatch.decisions.any {
                it is RuntimeDecision.ReconcileSystemServerHooks
            }
            var oldHandlesProcessed = 0
            val store = configuration.store()
            try {
                for (decision in dispatch.decisions) {
                    when (decision) {
                        is RuntimeDecision.CleanupOldGenerationHooks -> {
                            oldHandlesProcessed = installation.removeOldGenerationHooks(oldHandles)
                        }

                        is RuntimeDecision.ReconcileSystemServerHooks -> {
                            oldHandlesProcessed =
                                installation.reconcileSystemServerHooks(store, oldHandles, decision)
                        }

                        RuntimeDecision.ResetAppProcessHooks -> AppProcessHotReloadResetter.resetAll()
                        is RuntimeDecision.InstallSystemServer ->
                            installation.replaySystemServerAfterHotReload(
                                store,
                                currentProcessName,
                                decision.request
                            )

                        is RuntimeDecision.InstallAppProcess ->
                            installation.maybeInstallAppProcessFromModuleLoaded(
                                store,
                                currentProcessName,
                                decision.request
                            )

                        is RuntimeDecision.PackageReadySupplements -> {
                            val request = decision.request
                            replayPackageReadySupplementsAfterHotReload(
                                store,
                                request.processName,
                                request.packageName,
                                request.classLoader.value as? ClassLoader,
                                request.applicationInfo?.value as? ApplicationInfo,
                            )
                        }

                        else -> Unit
                    }
                }
                hotReloadObservation("onHotReloaded.afterReset", oldHandles)
                diagnostics.bridge(
                    "hot reload old generation hooks processed: process=$currentProcessName, " +
                            "reconciled=$systemServerReconciled, handles=$oldHandlesProcessed",
                )
                diagnostics.log(
                    android.util.Log.INFO,
                    "DPIS hot reload replay: process=$currentProcessName, " +
                            "systemServerAttempted=$systemServerInstallAttempted, " +
                            "appAttempted=$appProcessInstallAttempted",
                )
                RuntimeEvents.recordHotReload(
                    currentProcessName,
                    "runtime",
                    "replay",
                    "hot reload replay: process=$currentProcessName, " +
                            "systemServerAttempted=$systemServerInstallAttempted, " +
                            "appAttempted=$appProcessInstallAttempted",
                )
                hotReloadObservation("onHotReloaded.afterInstall", oldHandles)
            } finally {
                diagnostics.log(
                    android.util.Log.INFO,
                    "DPIS hot reload end: process=$currentProcessName",
                )
                RuntimeEvents.recordHotReload(
                    currentProcessName,
                    "runtime",
                    "end",
                    "hot reload end: process=$currentProcessName",
                )
            }
        }
    }

    private fun restoreHotReloadState(savedState: Any?): PackageReadyReplayState {
        if (savedState is Array<*>) {
            val processName = savedState.getOrNull(0) as? String
            val packageName = savedState.getOrNull(1) as? String
            val classLoader = savedState.getOrNull(2) as? ClassLoader
            val applicationInfo = savedState.getOrNull(3) as? ApplicationInfo
            val systemServerClassLoader = savedState.getOrNull(4) as? ClassLoader
            return PackageReadyReplayState(
                processName,
                packageName,
                classLoader,
                applicationInfo,
                systemServerClassLoader,
            )
        }
        return PackageReadyReplayState(savedState as? String, null, null, null)
    }

    private fun host(processName: String): RuntimeHost =
        if (HostProcess.isSystemServer(
                processName,
                ""
            )
        ) RuntimeHost.SYSTEM_SERVER else RuntimeHost.APP_PROCESS

    private fun hotReloadObservation(stage: String, handles: List<HookBackend.HookHandle>? = null) {
        val handleIds = handles?.map(HookBackend.HookHandle::id).orEmpty()
        val detail = "buildId=${io.github.kwensiu.dpis.BuildConfig.DPIS_BUILD_ID},stage=$stage," +
                "process=$currentProcessName,oldHookHandles=${handles?.size ?: -1}," +
                "oldHookIds=${handleIds.joinToString("|").ifEmpty { "unknown" }}"
        DpisLog.i("DPIS_HOT_RELOAD_OBS $detail")
        RuntimeEvents.recordHotReload(currentProcessName, "runtime", stage, detail)
    }

    private fun replayPackageReadySupplementsAfterHotReload(
        store: DpisConfigStore,
        processName: String,
        packageName: String?,
        classLoader: ClassLoader?,
        applicationInfo: ApplicationInfo?,
    ) {
        if (packageName == null || classLoader == null) {
            diagnostics.bridge(
                "package-ready hot reload replay skipped: process=$currentProcessName, " +
                        "package=$packageName, classLoaderMissing=${classLoader == null}",
            )
            return
        }
        if (HostProcess.isSystemServer(processName, packageName)) {
            diagnostics.bridge(
                "package-ready hot reload replay skipped system process: " +
                        "process=$currentProcessName, package=$packageName",
            )
            return
        }
        diagnostics.bridge(
            "package-ready hot reload replay enter: process=$currentProcessName, " +
                    "package=$packageName, classLoader=${classLoader.javaClass.name}",
        )
        val snapshot = ConfigSnapshotLoader.fromStore(store)
        WechatDpiRouteCoordinator.handlePackageReadyReplay(
            backend,
            packageName,
            classLoader,
            applicationInfo,
            currentProcessName,
        )
        supplements.bindQqManagerMetricsOwner(
            store = store,
            processName = processName,
            packageName = packageName,
            classLoader = classLoader,
            lifecycleSource = QqManagerMetricsRetryLifecycleSource.HOT_RELOAD_REPLAY,
        )
        supplements.retryTypefaceHooksWithPackageReady(
            store = store,
            snapshot = snapshot,
            packageName = packageName,
            processName = processName,
            lifecycleSource = TypefaceRetryLifecycleSource.HOT_RELOAD_REPLAY,
        )
        supplements.installChromiumViewportProbe(packageName, classLoader)
        supplements.retryFlutterHooksWithAppClassLoader(
            store,
            snapshot,
            classLoader,
            packageName,
            FlutterRetryLifecycleSource.HOT_RELOAD_REPLAY,
        )
        supplements.retryTypefaceFlutterProbe(snapshot, classLoader, packageName)
    }

    private data class PackageReadyReplayState(
        val processName: String?,
        val packageName: String?,
        val classLoader: ClassLoader?,
        val applicationInfo: ApplicationInfo?,
        val systemServerClassLoader: ClassLoader? = null,
    )
}
