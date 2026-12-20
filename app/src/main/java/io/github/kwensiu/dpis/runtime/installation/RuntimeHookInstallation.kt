package io.github.kwensiu.dpis.runtime.installation

import io.github.kwensiu.dpis.config.ModulePackagePlan
import io.github.kwensiu.dpis.config.ConfigSnapshot
import io.github.kwensiu.dpis.config.ConfigSnapshotLoader
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.RuntimeInstallPlanner
import io.github.kwensiu.dpis.runtime.AppProcessInstallRequest
import io.github.kwensiu.dpis.runtime.RuntimeCoordinator
import io.github.kwensiu.dpis.runtime.RuntimeDecision
import io.github.kwensiu.dpis.runtime.RuntimeDispatch
import io.github.kwensiu.dpis.runtime.RuntimeHost
import io.github.kwensiu.dpis.runtime.RuntimeInstallOutcome
import io.github.kwensiu.dpis.runtime.SystemServerInstallRequest
import io.github.kwensiu.dpis.runtime.application.AppProcessHookInstaller
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.InstallAttemptAwareHookBackend
import io.github.kwensiu.dpis.runtime.systemserver.HookInstaller
import io.github.kwensiu.dpis.runtime.systemserver.HostProcess
import io.github.kwensiu.dpis.runtime.systemserver.MutationPolicy

class RuntimeHookInstallation(
    private val backend: HookBackend,
    private val coordinator: RuntimeCoordinator,
    private val configuration: RuntimeConfiguration,
    private val diagnostics: RuntimeInstallLog,
    private val openConfigStore: () -> DpisConfigStore,
    private val openFontLibrary: () -> LibraryStore,
) {
    private val currentProcessName: String
        get() = coordinator.snapshot().processName ?: "unknown"

    fun maybeInstallAppProcessFromModuleLoaded(
        store: DpisConfigStore,
        processName: String,
        request: AppProcessInstallRequest,
    ) {
        var outcome = RuntimeInstallOutcome.SKIPPED
        try {
            diagnostics.raw("module-loaded app hook install enter: process=$processName")
            if (HostProcess.isSystemServer(processName, "")) {
                diagnostics.raw("module-loaded app hook install skipped system process: process=$processName")
                return
            }
            val packageName = request.packageName
            var runtimeStore = configuration.moduleLoadedAppStore(store, packageName)
            var snapshot = ConfigSnapshotLoader.fromStore(runtimeStore)
            var source = "module-loaded"
            if (!snapshot.isConfigured(packageName, runtimeStore.packageConfigOwnerUserId())) {
                val fallbackSnapshot = ConfigSnapshotLoader.fromStore(store)
                if (!fallbackSnapshot.isConfigured(packageName, store.packageConfigOwnerUserId())) {
                    diagnostics.raw(
                        "module-loaded app config unavailable: process=$processName, package=$packageName, " +
                                "propertyPackages=${snapshot.getConfiguredPackages()}, " +
                                "fallbackPackages=${fallbackSnapshot.getConfiguredPackages()}",
                    )
                    return
                }
                runtimeStore = store
                snapshot = fallbackSnapshot
                source = "module-loaded-fallback"
                diagnostics.raw(
                    "module-loaded app config fallback: process=$processName, package=$packageName, " +
                            "packages=${snapshot.getConfiguredPackages()}",
                )
            }
            val policy = configuration.hookedPolicy(store)
            DpisLog.setLoggingEnabled(policy.globalLogEnabled)
            outcome = installAppProcessHooksIfConfigured(
                runtimeStore,
                policy,
                snapshot,
                packageName,
                source,
            )
        } catch (throwable: Throwable) {
            outcome = RuntimeInstallOutcome.RETRYABLE_FAILURE
            DpisLog.e("module-loaded app hook install failed: process=$processName", throwable)
        } finally {
            coordinator.reportInstallOutcome(RuntimeHost.APP_PROCESS, outcome)
        }
    }

    fun maybeInstallAppProcessFromPackageLoaded(
        store: DpisConfigStore,
        processName: String,
        packageName: String,
        request: AppProcessInstallRequest,
        classLoader: ClassLoader? = null,
    ) {
        var outcome = RuntimeInstallOutcome.SKIPPED
        try {
            diagnostics.raw("package-loaded app hook install enter: process=$processName, package=$packageName")
            if (HostProcess.isSystemServer(processName, packageName)) {
                diagnostics.raw("package-loaded app hook install skipped system process: process=$processName, package=$packageName")
                return
            }
            val snapshot = ConfigSnapshotLoader.fromStore(store)
            val policy = configuration.hookedPolicy(store)
            DpisLog.setLoggingEnabled(policy.globalLogEnabled)
            outcome = installAppProcessHooksIfConfigured(
                store,
                policy,
                snapshot,
                packageName,
                request.sourceTag,
                classLoader,
            )
        } catch (throwable: Throwable) {
            outcome = RuntimeInstallOutcome.RETRYABLE_FAILURE
            DpisLog.e(
                "package-loaded app hook install failed: process=$processName, package=$packageName",
                throwable
            )
        } finally {
            coordinator.reportInstallOutcome(RuntimeHost.APP_PROCESS, outcome)
        }
    }

    fun installAppProcessHooksIfConfigured(
        store: DpisConfigStore,
        policy: HookRuntimePolicy,
        snapshot: ConfigSnapshot,
        requestedPackageName: String?,
        source: String,
        classLoader: ClassLoader? = null,
    ): RuntimeInstallOutcome {
        val packagePlan = ModulePackagePlan.resolve(snapshot, requestedPackageName)
        val debugOverride = AppProcessHookInstaller.resolveDebugFontOverrideForPackage(packagePlan.packageName)
        val initialExecutionPlan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
                policy = policy,
                packageName = packagePlan.packageName,
                viewportConfigured = packagePlan.viewportConfigured,
                viewportMode = packagePlan.targetViewportMode,
                fontScaleActive = packagePlan.fontScaleActive,
                fontMode = packagePlan.targetFontMode,
                flutterSettingsFontEnabled = packagePlan.flutterSettingsFontEnabled,
                hyperOsNativeFlutterEnabled = packagePlan.hyperOsNativeFlutterFontEnabled,
                hookDomainOverride = packagePlan.hookDomainOverride,
                debugOverride = debugOverride,
            ),
        )
        val plan = RuntimeInstallPlanner.appProcessPlan(
            snapshot,
            packagePlan,
            store.packageConfigOwnerUserId(),
            currentProcessName,
            effectiveViewportEnabled = initialExecutionPlan.viewportEnabled,
        )
        val finalPackagePlan = plan.packagePlan
        val executionPlan = if (plan.secondaryViewportSuppressed) {
            HookExecutionPlanner.buildPlan(
                HookExecutionPlanner.BuildRequest(
                    policy = policy,
                    packageName = finalPackagePlan.packageName,
                    viewportConfigured = finalPackagePlan.viewportConfigured,
                    viewportMode = finalPackagePlan.targetViewportMode,
                    fontScaleActive = finalPackagePlan.fontScaleActive,
                    fontMode = finalPackagePlan.targetFontMode,
                    flutterSettingsFontEnabled = finalPackagePlan.flutterSettingsFontEnabled,
                    hyperOsNativeFlutterEnabled = finalPackagePlan.hyperOsNativeFlutterFontEnabled,
                    hookDomainOverride = finalPackagePlan.hookDomainOverride,
                    debugOverride = debugOverride,
                ),
            )
        } else {
            initialExecutionPlan
        }
        val packageName = finalPackagePlan.packageName
        if (plan.secondaryViewportSuppressed) {
            DpisLog.i(
                "secondary process viewport route suppressed: process=$currentProcessName, " +
                        "package=$packageName, viewportMode=${plan.suppressedViewportMode}",
            )
        }
        when (plan.skipReason) {
            RuntimeInstallPlanner.SkipReason.UNCONFIGURED -> return RuntimeInstallOutcome.SKIPPED
            RuntimeInstallPlanner.SkipReason.DPIS_DISABLED -> DpisLog.i("target app disabled by dpis toggle: package=$packageName")

            null -> Unit
        }
        if (plan.skipReason != null) return RuntimeInstallOutcome.SKIPPED
        if (!finalPackagePlan.shouldInstallHooks(executionPlan)) {
            DpisLog.i("target app disabled: package=$packageName")
            return RuntimeInstallOutcome.SKIPPED
        }
        DpisLog.i(
            "target app matched: package=$packageName, source=$source, " +
                    "targetViewportSpec=${packagePlan.targetViewportSpec}, " +
                    "targetViewportMode=${packagePlan.targetViewportMode}, " +
                    "targetFontScalePercent=${packagePlan.targetFontScalePercent}, " +
                    "targetFontMode=${packagePlan.targetFontMode}, typefaceActive=${packagePlan.typefaceActive}, " +
                    "targetTypefaceId=${packagePlan.targetTypefaceId}, " +
                    "flutterSettingsFont=${packagePlan.flutterSettingsFontEnabled}, " +
                    "hyperOsNativeFlutterFont=${packagePlan.hyperOsNativeFlutterFontEnabled}",
        )
        RuntimeHotPathEvents.probe(
            packageName,
            "process_entry",
            "process-entry source=$source, process=$currentProcessName",
        )
        RuntimeBridgeEvents.setBridgeSink { message ->
            diagnostics.log(
                android.util.Log.INFO,
                message
            )
        }
        RuntimeBridgeEvents.emitSessionDiscovery(packageName, currentProcessName)
        val viewportInstallIntent = ViewportInstallIntent.modern(executionPlan, packageName)
        val registrationAttempt = RuntimeBridgeEvents.emitViewportInstallIntent(
            packageName = packageName,
            ownerUserId = store.packageConfigOwnerUserId(),
            processName = currentProcessName,
            source = source,
            packagePlan = finalPackagePlan,
            executionPlan = executionPlan,
            viewportInstallIntent = viewportInstallIntent,
        )
        val attemptBackend = registrationAttempt?.let { attempt ->
            (backend as? InstallAttemptAwareHookBackend)?.forInstallAttempt(attempt)
        } ?: backend
        return try {
            AppProcessHookInstaller.install(
                attemptBackend,
                store,
                policy,
                finalPackagePlan,
                executionPlan,
                viewportInstallIntent,
                configuration.apiCapabilities(),
                classLoader,
                openFontLibrary,
            )
            RuntimeInstallOutcome.COMPLETE
        } catch (throwable: Throwable) {
            DpisLog.e("failed to install app process hooks", throwable)
            RuntimeInstallOutcome.RETRYABLE_FAILURE
        }
    }

    fun maybeInstallSystemServerHooks(
        store: DpisConfigStore,
        policy: HookRuntimePolicy,
        request: SystemServerInstallRequest,
    ) {
        var outcome = RuntimeInstallOutcome.SKIPPED
        try {
            if (!MutationPolicy.shouldInstallSystemServerHooks(
                    request.processName,
                    request.packageName,
                    policy
                )
            ) {
                return
            }
            val result = HookInstaller.install(
                backend,
                store,
                configuration.apiCapabilities(),
                request.classLoader?.value as? ClassLoader,
                openConfigStore,
            )
            outcome = if (result.isComplete()) {
                RuntimeInstallOutcome.COMPLETE
            } else {
                RuntimeInstallOutcome.RETRYABLE_FAILURE
            }
            val message =
                "system_server installer ${if (result.hasInstalledHooks()) "ready" else "no-hooks"}: " +
                        "source=${request.sourceTag}, process=${request.processName}, package=${request.packageName}, " +
                        "installed=${result.installedCount}, missing=${result.missingCount}, " +
                        "alreadyInstalled=${result.alreadyInstalled}, installedEntries=${result.installedEntries}, " +
                        "missingEntries=${result.missingEntries}"
            diagnostics.bridge(message)
            if (request.sourceTag == "hot-reload") {
                diagnostics.bridge(
                    "system_server hot reload replay ${if (result.hasInstalledHooks()) "ready" else "no-hooks"}: " +
                            "process=${request.processName}, package=${request.packageName}, installed=${result.installedCount}, " +
                            "missing=${result.missingCount}, alreadyInstalled=${result.alreadyInstalled}, " +
                            "installedEntries=${result.installedEntries}, missingEntries=${result.missingEntries}",
                )
            }
        } catch (throwable: Throwable) {
            outcome = RuntimeInstallOutcome.RETRYABLE_FAILURE
            DpisLog.e("system_server installer failed", throwable)
            diagnostics.raw(
                "system_server installer failed: source=${request.sourceTag}, " +
                        "error=${throwable.javaClass.name}: ${throwable.message}",
            )
            if (request.sourceTag == "hot-reload") {
                diagnostics.bridge(
                    "system_server hot reload replay failed: process=${request.processName}, " +
                            "error=${throwable.javaClass.name}: ${throwable.message}",
                )
            }
        } finally {
            coordinator.reportInstallOutcome(RuntimeHost.SYSTEM_SERVER, outcome)
        }
    }

    inline fun consumeDispatch(dispatch: RuntimeDispatch, action: () -> Unit) {
        try {
            action()
        } catch (throwable: Throwable) {
            releaseInstallRequests(dispatch)
            throw throwable
        }
    }

    fun releaseInstallRequests(dispatch: RuntimeDispatch) {
        for (decision in dispatch.decisions) {
            when (decision) {
                is RuntimeDecision.InstallSystemServer,
                is RuntimeDecision.ReconcileSystemServerHooks -> coordinator.reportInstallOutcome(
                    RuntimeHost.SYSTEM_SERVER,
                    RuntimeInstallOutcome.RETRYABLE_FAILURE,
                )

                is RuntimeDecision.InstallAppProcess -> coordinator.reportInstallOutcome(
                    RuntimeHost.APP_PROCESS,
                    RuntimeInstallOutcome.RETRYABLE_FAILURE,
                )

                else -> Unit
            }
        }
    }

    fun replaySystemServerAfterHotReload(
        store: DpisConfigStore,
        processName: String,
        request: SystemServerInstallRequest,
    ) {
        diagnostics.bridge("system_server hot reload replay enter: process=$processName")
        val unhooked = HookInstaller.unhookAllForHotReload()
        diagnostics.bridge("system_server hot reload unhooked: process=$processName, handles=$unhooked")
        HookInstaller.resetForHotReload()
        val policy = configuration.systemServerPolicy(store, processName)
        maybeInstallSystemServerHooks(store, policy, request)
    }

    fun removeOldGenerationHooks(handles: List<HookBackend.HookHandle>): Int {
        var removed = 0
        for (handle in handles) {
            try {
                handle.unhook()
                removed++
            } catch (throwable: Throwable) {
                DpisLog.e("DPIS_HOT_RELOAD unhook failed: ${throwable.javaClass.name}", throwable)
            }
        }
        return removed
    }

    fun reconcileSystemServerHooks(
        store: DpisConfigStore,
        oldHandles: List<HookBackend.HookHandle>,
        decision: RuntimeDecision.ReconcileSystemServerHooks,
    ): Int {
        var replaced = 0
        try {
            replaced = HookInstaller.replaceOldGenerationHooks(
                openConfigStore,
                configuration.apiCapabilities(),
                oldHandles,
            )
            maybeInstallSystemServerHooks(
                store,
                configuration.systemServerPolicy(store, currentProcessName),
                SystemServerInstallRequest(
                    processName = currentProcessName,
                    sourceTag = "hot-reload",
                    classLoader = decision.classLoader,
                    retry = true,
                    capabilities = configuration.runtimeCapabilities(),
                ),
            )
            diagnostics.bridge("system_server hot reload hooks replaced in place: process=$currentProcessName, replaced=$replaced")
        } catch (throwable: Throwable) {
            coordinator.reportInstallOutcome(
                RuntimeHost.SYSTEM_SERVER,
                RuntimeInstallOutcome.RETRYABLE_FAILURE
            )
            DpisLog.e("system_server hot reload replacement failed", throwable)
        }
        return replaced
    }

}
