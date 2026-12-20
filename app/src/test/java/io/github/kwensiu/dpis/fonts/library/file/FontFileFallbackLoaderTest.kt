package io.github.kwensiu.dpis.fonts.library.file

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FontFileFallbackLoaderTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun failedCatalogCandidateFallsThroughPublishedFilesAndStopsAtFirstSuccess() {
        val root = temporaryFolder.newFolder("catalog-fallback")
        val privateFonts = File(root, "private").apply { mkdirs() }
        val publishedFonts = File(root, "published").apply { mkdirs() }
        val source = File(root, "source.ttf").apply { writeText("bad") }
        val store = LibraryStore(FakePrefs(), privateFonts)
        val entry = store.registerCopiedFont(source, source.name, 1L)
        val typefaceId = requireNotNull(entry.id)
        val publishedTtf = published(publishedFonts, typefaceId, ".ttf", "")
        val publishedOtf = published(publishedFonts, typefaceId, ".otf", "success")
        published(publishedFonts, typefaceId, ".ttc", "later")
        val attempted = mutableListOf<Pair<File, Int>>()
        val loadedTypeface = Any()

        val loaded =
            FontFileFallbackLoader.load(
                store.resolveFontFile(typefaceId),
                PublishedFontFileResolver.candidatesInDirectory(publishedFonts, typefaceId),
                entry.ttcIndex,
            ) { file, index ->
                attempted += file to index
                if (file.readText() == "success") loadedTypeface else null
            }

        assertSame(loadedTypeface, loaded)
        assertEquals(
            listOf(
                store.resolveFontFile(entry.id) to entry.ttcIndex,
                publishedTtf to entry.ttcIndex,
                publishedOtf to entry.ttcIndex,
            ),
            attempted,
        )
    }

    @Test
    fun missingCatalogPreservesPositiveTtcIndexWhenFaceIsOutOfRange() {
        val directory = temporaryFolder.newFolder("out-of-range")
        val typefaceId = "font_missing_ttc_4"
        val ttf = published(directory, typefaceId, ".ttf", "bad")
        val otf = published(directory, typefaceId, ".otf", "bad")
        val ttc = published(directory, typefaceId, ".ttc", "bad")
        val sharedTtc = published(directory, "font_missing", ".ttc", "bad")
        val attempted = mutableListOf<Pair<File, Int>>()

        val loaded =
            FontFileFallbackLoader.load(
                null,
                PublishedFontFileResolver.candidatesInDirectory(directory, typefaceId),
                4,
            ) { file, index ->
                attempted += file to index
                if (index == 0) Any() else null
            }

        assertNull(loaded)
        assertEquals(listOf(ttf, otf, ttc, sharedTtc).map { it to 4 }, attempted)
        assertTrue(attempted.none { (_, index) -> index == 0 })
    }

    @Test
    fun publishedFallbackLoadsTheSelectedFaceAfterEarlierCollectionIsTooSmall() {
        val directory = temporaryFolder.newFolder("selected-face")
        val typefaceId = "font_collection_ttc_2"
        val shortCollection = published(directory, typefaceId, ".ttc", "1")
        val fullCollection = published(directory, "font_collection", ".ttc", "3")
        val attempted = mutableListOf<Pair<File, Int>>()
        val loadedTypeface = Any()

        val loaded =
            FontFileFallbackLoader.load(
                null,
                PublishedFontFileResolver.candidatesInDirectory(directory, typefaceId),
                2,
            ) { file, index ->
                attempted += file to index
                if (index in 0 until file.readText().toInt()) loadedTypeface else null
            }

        assertSame(loadedTypeface, loaded)
        assertEquals(listOf(shortCollection to 2, fullCollection to 2), attempted)
    }

    @Test
    fun loadedCatalogDoesNotOpenPublishedCandidates() {
        val catalog = temporaryFolder.newFile("catalog.ttf")
        val loadedTypeface = Any()
        val publishedFiles = sequence<File> { error("Published candidates must remain unopened") }

        val loaded = FontFileFallbackLoader.load(catalog, publishedFiles, 0) { _, _ -> loadedTypeface }

        assertSame(loadedTypeface, loaded)
    }

    @Test
    fun unavailableCatalogStillAllowsPublishedFallback() {
        val missing = File(temporaryFolder.root, "missing.ttf")
        val publishedFile = temporaryFolder.newFile("published.otf")
        val loadedTypeface = Any()
        val attempted = mutableListOf<File>()

        val loaded =
            FontFileFallbackLoader.load(missing, sequenceOf(publishedFile), 0) { file, _ ->
                attempted += file
                loadedTypeface
            }

        assertSame(loadedTypeface, loaded)
        assertEquals(listOf(publishedFile), attempted)
    }

    @Test
    fun negativeTtcIndexDoesNotLoadCandidateOrFallbackToFaceZero() {
        val directory = temporaryFolder.newFolder("negative-index")
        val publishedFile = published(directory, "font_negative", ".ttc", "success")
        var attempts = 0

        val loaded =
            FontFileFallbackLoader.load(null, sequenceOf(publishedFile), -1) { _, index ->
                attempts++
                if (index == 0) Any() else null
            }

        assertNull(loaded)
        assertEquals(0, attempts)
    }

    @Test
    fun returnsNullWhenEveryCandidateFails() {
        val directory = temporaryFolder.newFolder("all-failed")
        val bad = published(directory, "font_bad", ".ttf", "bad")
        val empty = File(directory, "empty.otf").apply { createNewFile() }
        var attempts = 0

        val loaded =
            FontFileFallbackLoader.load(null, sequenceOf(bad, empty), 0) { _, _ ->
                attempts++
                null
            }

        assertNull(loaded)
        assertEquals(2, attempts)
    }

    private fun published(
        directory: File,
        id: String,
        extension: String,
        contents: String,
    ): File = File(directory, "dpis_$id$extension").apply { writeText(contents) }
}
