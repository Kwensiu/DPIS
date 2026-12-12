package com.dpis.module.runtime.font

import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.runtime.FontApplyMode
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
