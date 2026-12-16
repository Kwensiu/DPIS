package io.github.kwensiu.dpis.fonts.library.model

import io.github.kwensiu.dpis.fonts.library.model.PublicationStatus
import io.github.kwensiu.dpis.fonts.library.model.LibraryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryEntryTest {
    @Test
    fun normalizesTtcIndexAndUsesLegacyFaceMetadataWhenCollectionFieldsAreMissing() {
        val entry = LibraryEntry(
            "collection_ttc_2",
            "Face 2",
            "faces.ttc",
            "stored.ttc",
            "/fonts/stored.ttc",
            "sha",
            10L,
            -4,
            " ",
            " ",
            null,
        )

        assertEquals(0, entry.ttcIndex)
        assertEquals("collection", entry.collectionId)
        assertEquals("Face 2", entry.collectionDisplayName)
        assertEquals(PublicationStatus.PRIVATE, entry.publicationStatus)
    }

    @Test
    fun equalityIncludesCollectionAndPublicationMetadata() {
        fun entry(status: PublicationStatus) = LibraryEntry(
            "font",
            "Font",
            "font.ttf",
            "stored.ttf",
            "/fonts/stored.ttf",
            "sha",
            10L,
            1,
            "collection",
            "Collection",
            status,
        )

        val privateEntry = entry(PublicationStatus.PRIVATE)
        assertEquals(privateEntry, privateEntry)
        assertEquals(privateEntry, entry(PublicationStatus.PRIVATE))
        assertEquals(privateEntry.hashCode(), entry(PublicationStatus.PRIVATE).hashCode())
        assertNotEquals(privateEntry, entry(PublicationStatus.PUBLISHED))
        assertNotEquals(privateEntry, "not an entry")
        assertTrue(privateEntry.hashCode() != 0)
    }
}
