package io.github.kwensiu.dpis.fonts.library.file

import io.github.kwensiu.dpis.fonts.library.file.Import
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportTest {
    @Test
    fun acceptsFontFileNamesAndMimeTypes() {
        assertTrue(Import.isPotentialInput("Noto.ttf", null))
        assertTrue(Import.isPotentialInput("Noto.OTF", "application/octet-stream"))
        assertTrue(Import.isPotentialInput("faces.ttc", null))
        assertTrue(Import.isPotentialInput("unknown.bin", "font/ttf"))
        assertTrue(Import.isPotentialInput("unknown.bin", "font/collection"))
        assertFalse(Import.isPotentialInput("notes.txt", "text/plain"))
        assertFalse(Import.isPotentialInput(null, null))
    }

    @Test
    fun tempExtensionFollowsNameThenMime() {
        assertEquals(".ttc", Import.tempExtension("pack.ttc", null))
        assertEquals(".ttc", Import.tempExtension("pack.bin", "font/ttc"))
        assertEquals(".otf", Import.tempExtension("Display.otf", null))
        assertEquals(".otf", Import.tempExtension("font.bin", "application/vnd.ms-opentype"))
        assertEquals(".ttf", Import.tempExtension("font.bin", "font/ttf"))
        assertEquals(".ttf", Import.tempExtension(null, null))
    }

    @Test
    fun hasSpaceAllowsUnknownSizeAndRejectsTightDisk() {
        assertTrue(Import.hasSpace(-1L, 0L, 0L))
        assertFalse(Import.hasSpace(10L, 1000L, 1000L))
        assertFalse(
            Import.hasSpace(
                Import.LARGE_WARNING_BYTES,
                Import.LARGE_WARNING_BYTES,
                Import.LARGE_WARNING_BYTES,
            ),
        )
        val required = 10L * 3L + Import.FREE_SPACE_MARGIN_BYTES
        assertTrue(Import.hasSpace(10L, required, required))
        assertFalse(Import.hasSpace(10L, required - 1L, required))
        assertFalse(Import.hasSpace(10L, required, required - 1L))
    }
}
