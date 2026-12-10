package com.dpis.module.fonts.library.file

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PublishedFontFileResolverTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun resolvesPublishedTtfByTypefaceId() {
        val directory = temporaryFolder.newFolder("fonts")
        val font = File(directory, "dpis_font_abcd1234.ttf")
        assertTrue(font.createNewFile())

        assertEquals(font, PublishedFontFileResolver.resolveInDirectory(directory, "font_abcd1234"))
    }

    @Test
    fun resolvesPublishedOtfWhenTtfMissing() {
        val directory = temporaryFolder.newFolder("fonts")
        val font = File(directory, "dpis_font_abcd1234.otf")
        assertTrue(font.createNewFile())

        assertEquals(font, PublishedFontFileResolver.resolveInDirectory(directory, "font_abcd1234"))
    }

    @Test
    fun resolvesPublishedTtcWhenOtherFormatsMissing() {
        val directory = temporaryFolder.newFolder("fonts")
        val font = File(directory, "dpis_font_abcd1234.ttc")
        assertTrue(font.createNewFile())

        assertEquals(font, PublishedFontFileResolver.resolveInDirectory(directory, "font_abcd1234"))
    }

    @Test
    fun resolvesSharedPublishedTtcForFaceTypefaceId() {
        val directory = temporaryFolder.newFolder("fonts")
        val font = File(directory, "dpis_font_abcd1234.ttc")
        assertTrue(font.createNewFile())

        assertEquals(font, PublishedFontFileResolver.resolveInDirectory(directory, "font_abcd1234_ttc_2"))
    }

    @Test
    fun returnsNullForMissingOrBlankTypefaceId() {
        val directory = temporaryFolder.newFolder("fonts")

        assertNull(PublishedFontFileResolver.resolveInDirectory(directory, null))
        assertNull(PublishedFontFileResolver.resolveInDirectory(directory, " "))
        assertNull(PublishedFontFileResolver.resolveInDirectory(directory, "font_missing"))
    }
}
