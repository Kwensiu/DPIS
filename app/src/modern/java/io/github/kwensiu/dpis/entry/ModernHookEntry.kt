package io.github.kwensiu.dpis.entry
import io.github.kwensiu.dpis.runtime.modern.ModernHookBackend
import io.github.kwensiu.dpis.runtime.modern.ModernRuntime

import android.content.SharedPreferences
import android.os.Process
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.runtime.systemserver.PackageUidResolver
import com.highcapable.yukihookapi.annotation.xposed.YukiHookLibXposedEntry
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule
import com.highcapable.yukihookapi.hook.xposed.bridge.event.registerFrameworkEvents
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onModuleLoaded
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onPackageLoaded
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onPackageReady
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onSystemServerStarting
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v102.onHotReloaded
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v102.onHotReloading
import io.github.libxposed.api.XposedInterface

@YukiHookLibXposedEntry(
    minApiVersion = 102,
    targetApiVersion = 102,
    scope = ["system"],
    staticScope = false,
    hotReload = YukiHookLibXposedEntry.HotReload.AUTO,
)
object ModernHookEntry : YukiHookXposedModule {
    private var runtime: ModernRuntime? = null
    private var backend: ModernHookBackend? = null

    override fun onInit() {
        registerFrameworkEvents {
            onModuleLoaded { param -> currentRuntime(this).onModuleLoaded(param) }
            onSystemServerStarting { param -> currentRuntime(this).onSystemServerStarting(param) }
            onPackageLoaded { param -> currentRuntime(this).onPackageLoaded(param) }
            onPackageReady { param -> currentRuntime(this).onPackageReady(param) }
            onHotReloading { param -> currentRuntime(this).onHotReloading(param) }
            onHotReloaded { param ->
                val current = currentRuntime(this)
                current.onHotReloaded(param, checkNotNull(backend).adoptOldHandles(param))
            }
        }
    }

    // Lifecycle events above own installation timing; public DSL has no synchronous registration receipt.
    override fun onHook() = Unit

    private fun currentRuntime(api: XposedInterface): ModernRuntime = runtime ?: run {
        val currentBackend = ModernHookBackend(api)
        backend = currentBackend
        ModernRuntime(
            currentBackend,
            openConfigStore = { openConfigStore(api) },
            openFontLibrary = { openFontLibrary(api) },
        ).also { runtime = it }
    }

    internal fun openConfigStore(api: XposedInterface): DpisConfigStore {
        val preferences = readRuntimePreferences(api)
        val userId = PackageUidResolver.userIdFromUid(Process.myUid())
            ?: throw UnsupportedOperationException("Cannot resolve runtime archive owner")
        return DpisConfigStore(preferences ?: remotePreferencesUnavailable(), userId)
    }

    internal fun openFontLibrary(api: XposedInterface): LibraryStore =
        LibraryStore(readRuntimePreferences(api) ?: remotePreferencesUnavailable(), null)

    private fun readRuntimePreferences(api: XposedInterface): SharedPreferences? = try {
        api.getRemotePreferences(DpisConfigStore.GROUP)
    } catch (_: Throwable) {
        null
    }

    private fun remotePreferencesUnavailable(): Nothing =
        throw UnsupportedOperationException("Modern runtime requires libxposed remote preferences")
}
