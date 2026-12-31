package io.github.kwensiu.dpis.runtime

enum class RuntimePhase { MODULE_LOADED, SYSTEM_SERVER_STARTING, PACKAGE_LOADED, PACKAGE_READY, HOT_RELOADING, HOT_RELOADED }
enum class RuntimeHost { SYSTEM_SERVER, APP_PROCESS }
enum class RuntimeResetReason { HOT_RELOAD, PROCESS_END, MANUAL }

data class RuntimeCapabilities(
    val apiLevel: Int = 102,
    val stableHookIds: Boolean = false,
    val hotReloadCallbacks: Boolean = false,
) {
    fun supportsStableIdReplacement(): Boolean =
        apiLevel >= 102 && stableHookIds && hotReloadCallbacks
}

data class RuntimeLifecycleEvent(
    val phase: RuntimePhase,
    val host: RuntimeHost,
    val processName: String,
    val packageName: String? = null,
    val sourceTag: String = phase.name.lowercase(),
    val classLoader: RuntimeClassLoaderRef? = null,
    val applicationInfo: RuntimeApplicationInfoRef? = null,
    val capabilities: RuntimeCapabilities = RuntimeCapabilities(),
    val replayState: RuntimeReplayState? = null,
    val oldHookIds: List<String> = emptyList(),
)

data class SystemServerInstallRequest(
    val processName: String,
    val packageName: String = "android",
    val sourceTag: String,
    val classLoader: RuntimeClassLoaderRef?,
    val retry: Boolean,
    val capabilities: RuntimeCapabilities,
)

data class AppProcessInstallRequest(
    val packageName: String,
    val processName: String,
    val sourceTag: String,
    val allowStoreFallback: Boolean,
    val capabilities: RuntimeCapabilities,
)

data class PackageReadySupplementsRequest(
    val packageName: String,
    val processName: String,
    val classLoader: RuntimeClassLoaderRef,
    val applicationInfo: RuntimeApplicationInfoRef?,
    val sourceTag: String,
)

sealed interface RuntimeDecision {
    data object Ignore : RuntimeDecision
    data class InstallSystemServer(val request: SystemServerInstallRequest) : RuntimeDecision
    data class InstallAppProcess(val request: AppProcessInstallRequest) : RuntimeDecision
    data class SelfActivate(val packageName: String, val classLoader: RuntimeClassLoaderRef) :
        RuntimeDecision

    data object FlushDiagnostics : RuntimeDecision
    data class PackageReadySupplements(val request: PackageReadySupplementsRequest) :
        RuntimeDecision

    data class CaptureReplayState(val state: RuntimeReplayState) : RuntimeDecision
    data class CleanupOldGenerationHooks(val oldHookIds: List<String>) : RuntimeDecision
    data class ReconcileSystemServerHooks(
        val oldHookIds: List<String>,
        val classLoader: RuntimeClassLoaderRef?
    ) : RuntimeDecision

    data object ResetAppProcessHooks : RuntimeDecision
}

data class RuntimeDispatch(
    val decisions: List<RuntimeDecision>,
    val replayState: RuntimeReplayState
) {
    val primaryDecision: RuntimeDecision get() = decisions.firstOrNull() ?: RuntimeDecision.Ignore
}

enum class RuntimeInstallOutcome { COMPLETE, RETRYABLE_FAILURE, SKIPPED }

/** Framework-neutral lifecycle ordering and process-local replay state. */
class RuntimeCoordinator {
    private val lock = Any()
    private var state = RuntimeReplayState()

    // A later package in the same process may be inspected and skipped. Its loader must
    // not replace the package that actually installed the hooks we are about to remove.
    private var installedApp: RuntimeReplayState? = null

    fun handle(event: RuntimeLifecycleEvent): RuntimeDispatch = synchronized(lock) {
        if (event.processName.isNotBlank()) state = state.copy(processName = event.processName)
        if (event.host == RuntimeHost.APP_PROCESS &&
            (event.phase == RuntimePhase.MODULE_LOADED ||
                    event.phase == RuntimePhase.PACKAGE_LOADED ||
                    event.phase == RuntimePhase.PACKAGE_READY)
        ) {
            invalidateAppProcessContextIfTransitioned(event)
        }
        when (event.phase) {
            RuntimePhase.MODULE_LOADED -> {
                state = state.copy(moduleLoadedObserved = true)
                if (event.host == RuntimeHost.SYSTEM_SERVER) {
                    dispatch(mutableListOf<RuntimeDecision>().also {
                        addSystemServer(
                            it,
                            event,
                            false
                        )
                    })
                } else {
                    dispatch(mutableListOf<RuntimeDecision>().also {
                        addAppProcess(
                            it,
                            event,
                            true
                        )
                    })
                }
            }

            RuntimePhase.SYSTEM_SERVER_STARTING -> {
                event.classLoader?.let { state = state.copy(systemServerClassLoader = it) }
                dispatch(mutableListOf<RuntimeDecision>().also {
                    addSystemServer(
                        it,
                        event,
                        false
                    )
                })
            }

            RuntimePhase.PACKAGE_LOADED -> {
                dispatch(mutableListOf<RuntimeDecision>().also {
                    if (event.host == RuntimeHost.APP_PROCESS) addAppProcess(it, event, false)
                })
            }

            RuntimePhase.PACKAGE_READY -> packageReady(event)
            RuntimePhase.HOT_RELOADING -> {
                val replay = installedApp?.takeIf {
                    event.host == RuntimeHost.APP_PROCESS && it.processName == event.processName
                } ?: state
                RuntimeDispatch(listOf(RuntimeDecision.CaptureReplayState(replay)), replay)
            }

            RuntimePhase.HOT_RELOADED -> hotReloaded(event)
        }
    }

    fun snapshot(): RuntimeReplayState = synchronized(lock) { state }

    fun reportInstallOutcome(host: RuntimeHost, outcome: RuntimeInstallOutcome) =
        synchronized(lock) {
            val complete = outcome == RuntimeInstallOutcome.COMPLETE
            state = if (host == RuntimeHost.SYSTEM_SERVER) {
                state.copy(
                    systemServerInstallAttempted = complete,
                    systemServerReconciliationPending = false,
                )
            } else {
                state.copy(appProcessInstallAttempted = complete).also {
                    if (complete) installedApp = it
                }
            }
        }

    fun reset(reason: RuntimeResetReason) = synchronized(lock) {
        installedApp = null
        state = if (reason == RuntimeResetReason.HOT_RELOAD) {
            state.copy(appProcessInstallAttempted = false)
        } else {
            RuntimeReplayState()
        }
    }

    /**
     * A different package or a different application class loader inside one process is a new
     * route context, not a supplement to the previous install. The earlier attempt is void, so
     * the next lifecycle event must dispatch a fresh install instead of being treated as an
     * already-satisfied duplicate. A repeated event for the same package and the same loader
     * stays a no-op supplement path.
     */
    private fun invalidateAppProcessContextIfTransitioned(event: RuntimeLifecycleEvent) {
        val packageChanged = event.packageName != null &&
                state.packageName != null &&
                event.packageName != state.packageName
        val loaderChanged = event.classLoader != null &&
                state.packageClassLoader != null &&
                event.classLoader != state.packageClassLoader
        if (!packageChanged && !loaderChanged) return
        val retainedSystemServerLoader = state.systemServerClassLoader
        state = RuntimeReplayState(
            processName = state.processName,
            systemServerClassLoader = retainedSystemServerLoader,
            moduleLoadedObserved = state.moduleLoadedObserved,
            systemServerInstallAttempted = state.systemServerInstallAttempted,
            systemServerReconciliationPending = state.systemServerReconciliationPending,
        )
    }

    private fun packageReady(event: RuntimeLifecycleEvent): RuntimeDispatch {
        if (event.packageName != null && event.classLoader != null) {
            state = state.copy(
                packageName = event.packageName,
                packageClassLoader = event.classLoader,
                applicationInfo = event.applicationInfo
            )
            // Installation can finish at module-loaded, before the app loader exists.
            // A replacement loader must earn its own successful install.
            val owner = installedApp
            if (event.host == RuntimeHost.APP_PROCESS && state.appProcessInstallAttempted &&
                owner != null && owner.processName == event.processName && owner.packageName == event.packageName &&
                (owner.packageClassLoader == null || owner.packageClassLoader == event.classLoader)
            ) {
                installedApp = owner.copy(
                    packageClassLoader = event.classLoader,
                    applicationInfo = event.applicationInfo ?: owner.applicationInfo,
                )
            }
        }
        val decisions = mutableListOf<RuntimeDecision>()
        if (event.packageName != null && event.classLoader != null) {
            decisions += RuntimeDecision.SelfActivate(event.packageName, event.classLoader)
        }
        decisions += RuntimeDecision.FlushDiagnostics
        if (event.host == RuntimeHost.SYSTEM_SERVER) {
            addSystemServer(decisions, event, true)
        } else {
            addAppProcess(decisions, event, false)
            if (event.packageName != null && event.classLoader != null) {
                decisions += RuntimeDecision.PackageReadySupplements(
                    PackageReadySupplementsRequest(
                        event.packageName,
                        state.processName ?: event.processName,
                        event.classLoader,
                        event.applicationInfo,
                        event.sourceTag
                    ),
                )
            }
        }
        return dispatch(decisions)
    }

    private fun hotReloaded(event: RuntimeLifecycleEvent): RuntimeDispatch {
        installedApp = null
        event.replayState?.let { restored ->
            state = restored.copy(
                processName = restored.processName ?: state.processName,
                systemServerClassLoader = restored.systemServerClassLoader
                    ?: state.systemServerClassLoader,
                moduleLoadedObserved = state.moduleLoadedObserved || restored.moduleLoadedObserved,
                appProcessInstallAttempted = false,
                systemServerReconciliationPending = false,
            )
        }
        state = state.copy(appProcessInstallAttempted = false)
        val decisions = mutableListOf<RuntimeDecision>()
        if (event.host == RuntimeHost.SYSTEM_SERVER && event.capabilities.supportsStableIdReplacement()) {
            state = state.copy(
                systemServerInstallAttempted = false,
                systemServerReconciliationPending = true,
            )
            decisions += RuntimeDecision.ReconcileSystemServerHooks(
                event.oldHookIds,
                state.systemServerClassLoader,
            )
            decisions += RuntimeDecision.ResetAppProcessHooks
        } else {
            state = state.copy(systemServerReconciliationPending = false)
            decisions += RuntimeDecision.CleanupOldGenerationHooks(event.oldHookIds)
            decisions += RuntimeDecision.ResetAppProcessHooks
            if (event.host == RuntimeHost.SYSTEM_SERVER) {
                state = state.copy(systemServerInstallAttempted = false)
                addSystemServer(decisions, event, true)
            } else {
                addAppProcess(decisions, event, false)
            }
        }
        if (event.host == RuntimeHost.APP_PROCESS && state.packageName != null && state.packageClassLoader != null) {
            decisions += RuntimeDecision.PackageReadySupplements(
                PackageReadySupplementsRequest(
                    state.packageName!!,
                    state.processName ?: event.processName,
                    state.packageClassLoader!!,
                    state.applicationInfo,
                    "hot-reload"
                ),
            )
        }
        return dispatch(decisions)
    }

    private fun addSystemServer(
        decisions: MutableList<RuntimeDecision>,
        event: RuntimeLifecycleEvent,
        retry: Boolean
    ) {
        if (state.systemServerInstallAttempted || state.systemServerReconciliationPending) return
        state = state.copy(systemServerInstallAttempted = true)
        decisions += RuntimeDecision.InstallSystemServer(
            SystemServerInstallRequest(
                state.processName ?: event.processName,
                event.packageName ?: "android",
                event.sourceTag,
                state.systemServerClassLoader ?: event.classLoader,
                retry,
                event.capabilities
            ),
        )
    }

    private fun addAppProcess(
        decisions: MutableList<RuntimeDecision>,
        event: RuntimeLifecycleEvent,
        allowFallback: Boolean
    ) {
        if (state.appProcessInstallAttempted) return
        val packageName = event.packageName ?: state.packageName ?: (state.processName
            ?: event.processName).substringBefore(':').takeIf { it.isNotBlank() } ?: return
        state = state.copy(appProcessInstallAttempted = true, packageName = packageName)
        decisions += RuntimeDecision.InstallAppProcess(
            AppProcessInstallRequest(
                packageName,
                state.processName ?: event.processName,
                event.sourceTag,
                allowFallback,
                event.capabilities
            ),
        )
    }

    private fun dispatch(decisions: List<RuntimeDecision>): RuntimeDispatch =
        RuntimeDispatch(
            if (decisions.isEmpty()) listOf(RuntimeDecision.Ignore) else decisions,
            state
        )
}
