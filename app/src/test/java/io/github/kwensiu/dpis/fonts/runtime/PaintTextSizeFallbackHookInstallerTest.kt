package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.font.PaintTextSizeFallbackHookInstaller
import io.github.kwensiu.dpis.runtime.font.TextSizePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaintTextSizeFallbackHookInstallerTest {
    @Test
    fun explicitDefaultSizeResetsScaledSpUsingDensityButOffLeavesSpUntouched() {
        val pkg = "com.max.xiaoheihe"
        val prefs = FakePrefs()
        prefs.edit().putString("package_config.$pkg.font.mode", FontApplyMode.FIELD_REWRITE).commit()
        val store = DpisConfigStore(prefs).apply { setTargetFontScalePercent(pkg, 100) }

        assertEquals(100, PaintTextSizeFallbackHookInstaller.resolveFieldRewriteTargetPercent(store, pkg))
        assertEquals(20f, TextSizePolicy.unscaledSpTargetPx(10f, density = 2f, incomingPx = 26f), 0.0001f)
        assertEquals(0f, TextSizePolicy.unscaledSpTargetPx(10f, density = 2f, incomingPx = 20f), 0f)
        assertEquals(0f, TextSizePolicy.unscaledSpTargetPx(10f, density = 0f, incomingPx = 26f), 0f)

        prefs.edit().putString("package_config.$pkg.font.mode", FontApplyMode.OFF).commit()
        assertNull(PaintTextSizeFallbackHookInstaller.resolveFieldRewriteTargetPercent(store, pkg))
    }

    @Test
    fun exposesTargetForFieldRewriteMode() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent("com.max.xiaoheihe", 150)
            setTargetFontApplyMode("com.max.xiaoheihe", FontApplyMode.FIELD_REWRITE)
        }

        assertEquals(
            150,
            PaintTextSizeFallbackHookInstaller.resolveFieldRewriteTargetPercent(store, "com.max.xiaoheihe"),
        )
    }

    @Test
    fun leavesSystemEmulationToItsOwnRoutes() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent("com.max.xiaoheihe", 150)
            setTargetFontApplyMode("com.max.xiaoheihe", FontApplyMode.SYSTEM_EMULATION)
        }

        assertNull(PaintTextSizeFallbackHookInstaller.resolveFieldRewriteTargetPercent(store, "com.max.xiaoheihe"))
    }
}
