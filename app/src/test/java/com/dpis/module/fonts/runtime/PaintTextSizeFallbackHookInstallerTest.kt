package com.dpis.module.fonts.runtime

import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.runtime.font.PaintTextSizeFallbackHookInstaller
import org.junit.Assert.assertEquals
import org.junit.Test

class PaintTextSizeFallbackHookInstallerTest {
    @Test
    fun returnsFactorForFieldRewriteMode() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent("com.max.xiaoheihe", 150)
            setTargetFontApplyMode("com.max.xiaoheihe", FontApplyMode.FIELD_REWRITE)
        }

        assertEquals(1.5f, PaintTextSizeFallbackHookInstaller.resolveFieldRewriteFactor(store, "com.max.xiaoheihe"), 0.0001f)
    }

    @Test
    fun returnsIdentityFactorForSystemEmulationMode() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent("com.max.xiaoheihe", 150)
            setTargetFontApplyMode("com.max.xiaoheihe", FontApplyMode.SYSTEM_EMULATION)
        }

        assertEquals(1.0f, PaintTextSizeFallbackHookInstaller.resolveFieldRewriteFactor(store, "com.max.xiaoheihe"), 0.0001f)
    }
}
