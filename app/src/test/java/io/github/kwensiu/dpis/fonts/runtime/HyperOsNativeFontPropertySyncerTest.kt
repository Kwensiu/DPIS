package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.font.CompatFontPropertySyncer
import io.github.kwensiu.dpis.runtime.font.HyperOsNativeFontPropertySyncer
import java.util.LinkedHashSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperOsNativeFontPropertySyncerTest {
    @Test
    fun shellQuoteEscapesSingleQuotes() {
        assertEquals("'test.property'", HyperOsNativeFontPropertySyncer.shellQuoteForTest("test.property"))
        assertEquals("'a'\\''b'", HyperOsNativeFontPropertySyncer.shellQuoteForTest("a'b"))
        assertEquals("''", HyperOsNativeFontPropertySyncer.shellQuoteForTest(""))
    }

    @Test
    fun publishCommandEscapesTheProvidedPropertyAndValue() {
        assertEquals(
            "setprop 'test.property' '300'",
            HyperOsNativeFontPropertySyncer.buildPublishCommandForTest("test.property", 300),
        )
    }

    @Test
    fun compatCommandUsesTheProvidedProperty() {
        assertEquals("setprop 'test.property' '200'", CompatFontPropertySyncer.buildSetCommandForTest("test.property", 200))
    }

    @Test
    fun preservesCompatForceFontForActiveFieldRewriteTarget() {
        val preferences = FakePrefs()
        preferences.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, linkedSetOf("com.miui.gallery"))
            .putInt("font.com.miui.gallery.scale_percent", 200)
            .putString("font.com.miui.gallery.mode", FontApplyMode.FIELD_REWRITE)
            .commit()
        val store = DpisConfigStore(preferences)

        assertTrue(HyperOsNativeFontPropertySyncer.shouldPreserveCompatForceFontForTest(store, "com.miui.gallery"))
    }

    @Test
    fun doesNotPreserveCompatForceFontForSystemEmulationOrDisabledTarget() {
        val systemEmulation = FakePrefs()
        systemEmulation.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, linkedSetOf("com.miui.gallery"))
            .putInt("font.com.miui.gallery.scale_percent", 200)
            .putString("font.com.miui.gallery.mode", FontApplyMode.SYSTEM_EMULATION)
            .commit()
        assertFalse(
            HyperOsNativeFontPropertySyncer.shouldPreserveCompatForceFontForTest(
                DpisConfigStore(systemEmulation), "com.miui.gallery",
            ),
        )

        val disabled = FakePrefs()
        disabled.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, linkedSetOf("com.miui.gallery"))
            .putInt("font.com.miui.gallery.scale_percent", 200)
            .putString("font.com.miui.gallery.mode", FontApplyMode.FIELD_REWRITE)
            .putBoolean("target.com.miui.gallery.dpis_enabled", false)
            .commit()
        assertFalse(
            HyperOsNativeFontPropertySyncer.shouldPreserveCompatForceFontForTest(
                DpisConfigStore(disabled), "com.miui.gallery",
            ),
        )
    }

    @Test
    fun recoveryPublishesFieldRewriteWithoutNativeHookGate() {
        val preferences = FakePrefs().apply {
            edit().putBoolean("font.hyperos_flutter_hook_enabled", false).commit()
        }
        val store = DpisConfigStore(preferences)

        assertTrue(
            HyperOsNativeFontPropertySyncer.shouldPublishForceFontOnRecoveryForTest(
                store, "com.miui.gallery", FontApplyMode.FIELD_REWRITE,
            ),
        )
        assertFalse(
            HyperOsNativeFontPropertySyncer.shouldPublishForceFontOnRecoveryForTest(
                store, "com.miui.gallery", FontApplyMode.OFF,
            ),
        )
        assertFalse(
            HyperOsNativeFontPropertySyncer.shouldPublishForceFontOnRecoveryForTest(
                store, "com.example.app", FontApplyMode.SYSTEM_EMULATION,
            ),
        )
        assertTrue(
            HyperOsNativeFontPropertySyncer.shouldPublishForceFontOnRecoveryForTest(
                store, "com.miui.gallery", FontApplyMode.SYSTEM_EMULATION,
            ),
        )
    }
}
