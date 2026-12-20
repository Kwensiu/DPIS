package io.github.kwensiu.dpis.fonts.library.file

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.library.model.FileKind
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryArchiveCodecTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun roundTripsFontLibraryWithoutPerAppConfig() {
        val source = temporaryFolder.newFile("Example.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
        val sourceStore = LibraryStore(FakePrefs(), temporaryFolder.newFolder("source-fonts"))
        sourceStore.registerCopiedFont(source, "Example.ttf", "Example", 1234L, FileKind.TTF)

        val archive = ByteArrayOutputStream()
        LibraryArchiveCodec.writeArchive(archive, sourceStore)

        val restoredStore = LibraryStore(FakePrefs(), temporaryFolder.newFolder("restored-fonts"))
        val result = LibraryArchiveCodec.restoreArchive(
            ByteArrayInputStream(archive.toByteArray()),
            restoredStore,
            temporaryFolder.newFolder("temporary"),
        ) { _, _ -> true }

        assertEquals(1, result.collectionCount)
        assertEquals(1, result.faceCount)
        assertEquals(0, result.failureCount)
        val restored = restoredStore.listFonts()
        assertEquals(1, restored.size)
        assertEquals("Example", restored[0].collectionDisplayName)
        assertTrue(checkNotNull(restoredStore.resolveFontFile(restored[0].id)).isFile)
    }

    @Test
    fun skipsCollectionWhenFacePreflightFails() {
        val source = temporaryFolder.newFile("Example.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
        val sourceStore = LibraryStore(FakePrefs(), temporaryFolder.newFolder("source-fonts"))
        sourceStore.registerCopiedFont(source, "Example.ttf", "Example", 1234L, FileKind.TTF)
        val archive = ByteArrayOutputStream()
        LibraryArchiveCodec.writeArchive(archive, sourceStore)

        val restoredStore = LibraryStore(FakePrefs(), temporaryFolder.newFolder("restored-fonts"))
        val result = LibraryArchiveCodec.restoreArchive(
            ByteArrayInputStream(archive.toByteArray()),
            restoredStore,
            temporaryFolder.newFolder("temporary"),
        ) { _, _ -> false }

        assertEquals(0, result.collectionCount)
        assertEquals(0, result.faceCount)
        assertEquals(1, result.failureCount)
        assertTrue(restoredStore.listFonts().isEmpty())
    }

    @Test
    fun rejectsOversizedManifestBeforeItCanExhaustMemory() {
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive, StandardCharsets.UTF_8).use { zip ->
            zip.putNextEntry(ZipEntry("font-library.tsv"))
            zip.write(ByteArray(1024 * 1024 + 1))
            zip.closeEntry()
        }

        val restoredStore = LibraryStore(FakePrefs(), temporaryFolder.newFolder("restored-fonts"))
        try {
            LibraryArchiveCodec.restoreArchive(
                ByteArrayInputStream(archive.toByteArray()),
                restoredStore,
                temporaryFolder.newFolder("temporary"),
            ) { _, _ -> true }
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("manifest is too large"))
            return
        }
        throw AssertionError("Expected oversized manifest rejection")
    }
}
