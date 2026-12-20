package io.github.kwensiu.dpis.runtime.installation

import android.app.Application
import android.os.Build
import android.os.Process
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.RuntimePropertyConfigPreferences
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.SystemScopeCoordinator
import io.github.kwensiu.dpis.runtime.RuntimeCapabilities
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilitiesResolver
import io.github.kwensiu.dpis.runtime.systemserver.HostProcess
import io.github.kwensiu.dpis.runtime.systemserver.PackageUidResolver
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets

class RuntimeConfiguration(
    private val backend: HookBackend,
    private val openConfigStore: () -> DpisConfigStore,
) {
    @Volatile
    private var configStore: DpisConfigStore? = null
    @Volatile
    private var capabilities: HookCapabilities? = null

    fun reloadStore(): DpisConfigStore =
        openConfigStore().also { configStore = it }

    fun store(): DpisConfigStore = configStore ?: reloadStore()

    fun moduleLoadedAppStore(
        fallbackStore: DpisConfigStore,
        packageName: String?,
    ): DpisConfigStore {
        if (packageName.isNullOrBlank()) {
            return fallbackStore
        }
        val userId = checkNotNull(PackageUidResolver.userIdFromUid(Process.myUid())) {
            "Cannot resolve current app-process user"
        }
        return DpisConfigStore(
            RuntimePropertyConfigPreferences(
                packageName,
                RuntimePropertyConfigPreferences.AutoViewportRuntimeRoute.ANY_ENABLED_TARGET,
            ),
            userId,
        )
    }

    fun apiCapabilities(): HookCapabilities {
        val local = capabilities
        if (local != null) {
            return local
        }
        return HookCapabilitiesResolver.fromBackend(backend).also { capabilities = it }
    }

    fun systemServerPolicy(
        store: DpisConfigStore,
        processName: String,
    ): HookRuntimePolicy {
        if (HostProcess.isSystemServer(processName, "")) {
            return HookRuntimePolicy.fromStore(store)
        }
        return HookRuntimePolicy.fromEffectiveSystemHookState(
            store,
            SystemScopeCoordinator.resolveSystemHookEffectiveEnabled(store),
        )
    }

    fun hookedPolicy(store: DpisConfigStore): HookRuntimePolicy {
        // An app-process callback proves that Modern scope was selected. Do not
        // require the UI's XposedService handle to remain available for route planning.
        val effectiveSystemHooks = if (BuildConfig.FLAVOR == "legacy") {
            SystemScopeCoordinator.resolveSystemHookEffectiveEnabled(store)
        } else {
            store.isSystemServerHooksEnabled()
        }
        return HookRuntimePolicy.fromEffectiveSystemHookState(store, effectiveSystemHooks)
    }


    fun runtimeCapabilities(): RuntimeCapabilities {
        val capabilities = apiCapabilities()
        return RuntimeCapabilities(
            apiLevel = capabilities.apiVersion(),
            stableHookIds = capabilities.supportsStableHookIds(),
            hotReloadCallbacks = capabilities.supportsHotReloadCallbacks(),
        )
    }

    companion object {
        fun isKnownProcessName(processName: String?): Boolean =
            !processName.isNullOrBlank() && processName != "unknown"

        fun runtimeProcessName(): String? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val processName = Application.getProcessName()
                if (isKnownProcessName(processName)) {
                    return processName
                }
            }
            return readProcSelfCmdline()
        }

        fun readProcSelfCmdline(): String? {
            return try {
                val bytes = java.nio.file.Files.readAllBytes(File("/proc/self/cmdline").toPath())
                val length = bytes.indexOf(0)
                    .takeIf { it >= 0 }
                    ?: bytes.size
                String(bytes, 0, length, StandardCharsets.UTF_8).trim()
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
    }
}
