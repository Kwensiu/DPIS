package io.github.kwensiu.dpis.runtime.font

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import kotlin.concurrent.Volatile

/** Shared field-rewrite target selection for the app-process hook installers. */
object PaintTextSizeFallbackHookInstaller {
    @Volatile
    private var installedPid = -1

    @JvmStatic
    fun resetForHotReload() {
        installedPid = -1
    }

    internal fun resolveFieldRewriteTargetPercent(store: DpisConfigStore?, packageName: String): Int? {
        if (store == null || store.getTargetFontApplyMode(packageName) != FontApplyMode.FIELD_REWRITE) {
            return null
        }
        return store.getTargetFontScalePercent(packageName)?.takeIf {
            it > 0 && store.isTargetDpisEnabled(packageName)
        }
    }
}
