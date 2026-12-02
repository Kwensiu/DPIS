package com.dpis.module.applist

import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.PackageIdentity
import com.dpis.module.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppListItemPersistedConfigTest {
    @Test
    fun withPersistedConfigReloadsScopedRelativeViewportAfterRestart() {
        val packageName = "com.tencent.mobileqq"
        val identity = PackageIdentity(packageName, 0)
        val prefs = FakePrefs().apply {
            edit()
                .putString(identity.packageConfigKey("viewport.target_type"), "relative_scale")
                .putInt(identity.packageConfigKey("viewport.scale_milli_percent"), 110000)
                .putString(identity.packageConfigKey("viewport.mode"), "compat")
                .commit()
        }
        val item = AppListItem(
            label = "QQ",
            packageName = packageName,
            inScope = true,
            scopeKnown = true,
            viewportWidthDp = null,
            viewportScaleMilliPercent = null,
            viewportMode = "compat",
            viewportTargetType = "relative_scale",
            viewportTargetSpec = ViewportTargetSpec.off(),
            fontScalePercent = null,
            fontMode = "off",
            typefaceId = null,
            appSpecificConfigActive = false,
            wechatDpi = null,
            dpisEnabled = true,
            configured = true,
            installed = true,
            systemApp = false,
            hyperOsNativeProxyCandidate = false,
            icon = null,
        )

        val refreshed = item.withPersistedConfig(DpisConfigStore(prefs, 0))

        assertEquals(110000, refreshed.viewportScaleMilliPercent)
        assertEquals("relative_scale", refreshed.viewportTargetType)
        assertEquals("compat", refreshed.viewportMode)
        assertTrue(refreshed.viewportTargetSpec.isRelativeScale)
    }
}
