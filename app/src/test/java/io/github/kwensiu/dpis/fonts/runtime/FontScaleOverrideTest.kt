package io.github.kwensiu.dpis.fonts.runtime

import android.util.TypedValue
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import org.junit.Assert.assertEquals
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FontScaleOverrideTest {
    @Test
    fun resolveFallsBackToOriginalWhenTargetMissing() {
        val store = DpisConfigStore(FakePrefs())

        val result = FontScaleOverride.resolve(store, "com.max.xiaoheihe", 1.25f)

        assertEquals(1.25f, result.original, 0.0001f)
        assertEquals(1.25f, result.effective, 0.0001f)
        assertFalse(result.changed)
    }

    @Test
    fun resolveAppliesTargetPercentWhenConfigured() {
        val prefs = FakePrefs()
        prefs.edit().putInt("font.com.max.xiaoheihe.scale_percent", 150).commit()
        val store = DpisConfigStore(prefs).apply { setSystemServerHooksEnabled(true) }

        val result = FontScaleOverride.resolve(store, "com.max.xiaoheihe", 1.0f)

        assertEquals(150, result.targetPercent)
        assertEquals(1.5f, result.effective, 0.0001f)
        assertTrue(result.changed)
    }

    @Test
    fun resolveAppliesFieldRewritePercentForResourcesFontDomain() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setSystemServerHooksEnabled(true)
            setTargetFontScalePercent("com.example.flutterapp", 300)
            setTargetFontApplyMode("com.example.flutterapp", FontApplyMode.FIELD_REWRITE)
        }

        val result = FontScaleOverride.resolve(store, "com.example.flutterapp", 1.0f)

        assertEquals(300, result.targetPercent)
        assertEquals(3.0f, result.effective, 0.0001f)
        assertTrue(result.changed)
    }

    @Test
    fun resolveSkipsEmulationWhenSystemHookOff() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setSystemServerHooksEnabled(false)
            setTargetFontScalePercent("com.max.xiaoheihe", 150)
            setTargetFontApplyMode("com.max.xiaoheihe", FontApplyMode.SYSTEM_EMULATION)
        }

        val result = FontScaleOverride.resolve(store, "com.max.xiaoheihe", 1.0f)

        assertEquals(1.0f, result.effective, 0.0001f)
        assertFalse(result.changed)
    }

    @Test
    fun identifiesUnitsThatNeedForceScaling() {
        assertTrue(FontScaleOverride.shouldForceTextUnit(TypedValue.COMPLEX_UNIT_PX))
        assertTrue(FontScaleOverride.shouldForceTextUnit(TypedValue.COMPLEX_UNIT_DIP))
        assertFalse(FontScaleOverride.shouldForceTextUnit(TypedValue.COMPLEX_UNIT_SP))
    }
}
