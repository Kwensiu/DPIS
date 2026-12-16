package io.github.kwensiu.dpis.fonts.library.store

import io.github.kwensiu.dpis.fonts.library.store.CatalogCodec

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogCodecTest {
    @Test
    fun decodeAcceptsEscapedStringsAndUnquotedNumbers() {
        val entries = CatalogCodec.decode(
            "[{\"id\":\"font_1\",\"displayName\":\"A\\nB\",\"ttcIndex\":2}]"
        )

        assertEquals("font_1", entries?.single()?.get("id"))
        assertEquals("A\nB", entries?.single()?.get("displayName"))
        assertEquals("2", entries?.single()?.get("ttcIndex"))
    }

    @Test
    fun decodeRejectsMalformedStructureAndInvalidEscapes() {
        assertNull(CatalogCodec.decode("{"))
        assertNull(CatalogCodec.decode("[{\"id\":\"font_1\"}"))
        assertNull(CatalogCodec.decode("[{\"id\":\"bad\\q\"}]"))
        assertNull(CatalogCodec.decode("[{\"id\":\"bad\\u12\"}]"))
        assertNull(CatalogCodec.decode("[{\"id\":\"font_1\"}] trailing"))
    }
}
