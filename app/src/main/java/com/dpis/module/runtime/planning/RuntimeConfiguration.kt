package com.dpis.module.runtime.planning

import android.app.Application
import android.os.Build
import android.os.Process
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.RuntimePropertyConfigPreferences
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.SystemScopeCoordinator
import com.dpis.module.runtime.ConfigStoreFactory
import com.dpis.module.runtime.RuntimeCapabilities
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.HookCapabilities
import com.dpis.module.runtime.hooks.HookCapabilitiesResolver
import com.dpis.module.runtime.systemserver.HostProcess
import com.dpis.module.runtime.systemserver.PackageUidResolver
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets

class RuntimeConfiguration(private val backend: HookBackend) {
    @Volatile
    private var configStore: DpisConfigStore? = null
    @Volatile
    private var capabilities: HookCapabilities? = null

    fun reloadStore(): DpisConfigStore =
        ConfigStoreFactory.createForXposedHost(backend).also { configStore = it }

    fun store(): DpisConfigStore {
        val local = configStore
        if (local != null) {
            return local
        }
        return ConfigStoreFactory.createForXposedHost(backend).also { configStore = it }
    }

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
        // App-process route ownership follows the actual system scope, not the stored request.
        // AUTO must resolve to COMPAT when this package is not selected in system scope.
        return HookRuntimePolicy.fromEffectiveSystemHookState(
            store,
            SystemScopeCoordinator.resolveSystemHookEffectiveEnabled(store),
        )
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
