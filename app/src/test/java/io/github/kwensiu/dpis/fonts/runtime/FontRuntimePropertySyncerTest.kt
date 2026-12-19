package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.fonts.library.model.SystemFontEntry
import io.github.kwensiu.dpis.runtime.font.FontRuntimePropertySyncer
import io.github.kwensiu.dpis.runtime.font.HyperOsFlutterFontBridge
import org.junit.Assert.assertEquals
import org.junit.Test

class FontRuntimePropertySyncerTest {
    @Test
    fun fieldRewritePublishesForceFontWithoutSystemEmulation() {
        assertEquals(
            FontRuntimePropertySyncer.buildTargetCommandForTest("com.miui.gallery", 200, FontApplyMode.FIELD_REWRITE, false, 0),
            expectedFontCommand("0", "field_rewrite", "200"),
        )
    }

    @Test
    fun systemEmulationPublishesCompatFontAndClearsForceFontWhenNativeHookIsOff() {
        assertEquals(
            FontRuntimePropertySyncer.buildTargetCommandForTest("com.miui.gallery", 200, FontApplyMode.SYSTEM_EMULATION, false, 0),
            expectedFontCommand("200", "system_emulation", "0"),
        )
    }

    @Test
    fun nativeHookPublishesForceFontForEnabledFontModes() {
        assertEquals(
            FontRuntimePropertySyncer.buildTargetCommandForTest("com.miui.gallery", 200, FontApplyMode.SYSTEM_EMULATION, true, 0),
            expectedFontCommand("200", "system_emulation", "200"),
        )
    }

    @Test
    fun clearTargetClearsAllFontRuntimeMirrors() {
        assertEquals(
            FontRuntimePropertySyncer.buildClearTargetCommandForTest("com.miui.gallery", 0),
            expectedClearFontScaleCommand() + "; " + expectedTypefaceCommand("0"),
        )
    }

    @Test
    fun clearFontScaleTargetDoesNotClearTypefaceMirror() {
        assertEquals(
            FontRuntimePropertySyncer.buildClearFontScaleCommandForTest("com.miui.gallery", 0),
            expectedClearFontScaleCommand(),
        )
    }

    @Test
    fun typefacePublishesRuntimeMirror() {
        assertEquals(
            FontRuntimePropertySyncer.buildTypefaceCommandForTest("com.miui.gallery", "font_abcd1234", 0),
            expectedTypefaceCommand("font_abcd1234"),
        )
    }

    @Test
    fun clearTargetClearsPersistentCompatFontMirrors() {
        val assignments = HyperOsFlutterFontBridge.clearTargetAssignmentsForTest("com.miui.gallery", 0)

        assertEquals("debug.dpis.font.0.a55b5fe1", assignments[0])
        assertEquals("0", assignments[1])
        assertEquals("debug.dpis.forcefont.0.a55b5fe1", assignments[2])
        assertEquals("0", assignments[3])
        assertEquals("debug.dpis.compatfont.0.a55b5fe1", assignments[4])
        assertEquals("0", assignments[5])
        assertEquals("debug.dpis.fontmode.0.a55b5fe1", assignments[6])
        assertEquals(FontApplyMode.OFF, assignments[7])
        assertEquals("persist.debug.dpis.forcefont.0.a55b5fe1", assignments[8])
        assertEquals("0", assignments[9])
        assertEquals("persist.debug.dpis.compatfont.0.a55b5fe1", assignments[10])
        assertEquals("0", assignments[11])
        assertEquals("persist.debug.dpis.fontmode.0.a55b5fe1", assignments[12])
        assertEquals(FontApplyMode.OFF, assignments[13])
        assertEquals("debug.dpis.typeface.0.a55b5fe1", assignments[14])
        assertEquals("0", assignments[15])
        assertEquals("persist.debug.dpis.typeface.0.a55b5fe1", assignments[16])
        assertEquals("0", assignments[17])
        assertEquals("debug.dpis.rustbin.0.a55b5fe1", assignments[18])
        assertEquals("0", assignments[19])
    }

    private fun expectedFontCommand(compatFont: String, mode: String, forceFont: String) =
            "setprop 'debug.dpis.compatfont.0.a55b5fe1' '$compatFont'; " +
            "setprop 'persist.debug.dpis.compatfont.0.a55b5fe1' '$compatFont' || true; " +
            "setprop 'debug.dpis.fontmode.0.a55b5fe1' '$mode'; " +
            "setprop 'persist.debug.dpis.fontmode.0.a55b5fe1' '$mode' || true; " +
            "setprop 'debug.dpis.forcefont.0.a55b5fe1' '$forceFont'; " +
            "setprop 'persist.debug.dpis.forcefont.0.a55b5fe1' '$forceFont' || true"

    private fun expectedClearFontScaleCommand() =
        "setprop 'debug.dpis.font.0.a55b5fe1' '0'; " +
            "setprop 'debug.dpis.rustbin.0.a55b5fe1' '0'; " + expectedFontCommand("0", "off", "0")

    private fun expectedTypefaceCommand(typefaceId: String) =
        "setprop 'debug.dpis.typeface.0.a55b5fe1' '$typefaceId'; " +
            "setprop 'persist.debug.dpis.typeface.0.a55b5fe1' '$typefaceId' || true"
}
