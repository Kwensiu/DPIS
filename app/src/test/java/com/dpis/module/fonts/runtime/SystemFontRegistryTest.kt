package com.dpis.module.fonts.runtime

import com.dpis.module.fonts.library.model.SystemFontEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemFontRegistryTest {
    @Test
    fun buildsStableShortSystemFontIds() {
        val id = checkNotNull(SystemFontRegistry.buildFontIdForTest("/system/fonts/Roboto-Regular.ttf", 2))

        assertTrue(SystemFontRegistry.isSystemFontId(id))
        assertEquals(id, SystemFontRegistry.buildFontIdForTest("/system/fonts/Roboto-Regular.ttf", 2))
        assertTrue(id.length <= 32)
    }

    @Test
    fun rejectsInvalidSystemFontIds() {
        assertFalse(SystemFontRegistry.isSystemFontId("font_abcd"))
        assertNull(SystemFontRegistry.buildFontIdForTest(null, 0))
        assertNull(SystemFontRegistry.buildFontIdForTest("", 0))
        assertNull(SystemFontRegistry.buildFontIdForTest("/system/fonts/Roboto-Regular.ttf", -1))
    }

    @Test
    fun buildsSystemFamilyIds() {
        val id = SystemFontRegistry.buildFamilyIdForTest("sans-serif-condensed")

        assertEquals("system-family:sans-serif-condensed", id)
        assertTrue(SystemFontRegistry.isSystemFontId(id))
    }

    @Test
    fun recommendedFontsOnlyIncludeDeclaredFamiliesInOrder() {
        val entries: List<SystemFontEntry> = SystemFontRegistry.listRecommendedFontsForTest(
            linkedSetOf("monospace", "sans-serif", "missing", "roboto-flex"),
        )

        assertEquals(3, entries.size)
        assertEquals("system-family:sans-serif", entries[0].id())
        assertEquals("system-family:monospace", entries[1].id())
        assertEquals("system-family:roboto-flex", entries[2].id())
    }
}
