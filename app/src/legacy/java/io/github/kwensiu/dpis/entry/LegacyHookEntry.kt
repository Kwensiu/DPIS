package io.github.kwensiu.dpis.entry
import io.github.kwensiu.dpis.runtime.legacy.Xposed82Runtime

import com.highcapable.yukihookapi.annotation.xposed.YukiHookXposed82Entry
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule

@YukiHookXposed82Entry(
    modulePackageName = "io.github.kwensiu.dpis",
    generateModuleStatus = false,
)
object LegacyHookEntry : YukiHookXposedModule {
    private val runtime by lazy { Xposed82Runtime() }

    @Suppress("DEPRECATION")
    override fun onHook() = encase {
        // ZYGOTE is dispatched inside framework initZygote before the raw framework event.
        // loadSystem excludes this entry type; moving these boot hooks there would delay them past fork.
        loadZygote { runtime.onZygote() }
        loadSystem { runtime.onPackageLoaded(this) }
        loadApp { runtime.onPackageLoaded(this) }
    }
}
