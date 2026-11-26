package com.dpis.module.entry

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
        ModernRuntime(currentBackend).also { runtime = it }
    }
}
