package io.github.kwensiu.dpis.fonts.library.store

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.library.model.Face
import io.github.kwensiu.dpis.fonts.library.model.FileKind
import io.github.kwensiu.dpis.fonts.library.model.LibraryEntry
import io.github.kwensiu.dpis.fonts.library.model.PublicationStatus
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun registersImportedFontMetadataFromCopiedFile() {
        val prefs = FakePrefs()
        val directory = temporaryFolder.newFolder("fonts")
        val store = LibraryStore(prefs, directory)
        val source = writeFile("Example.ttf", "fake-font-data")
        val entry = checkNotNull(store.registerCopiedFont(source, "Example.ttf", 1234L))

        val entryId = checkNotNull(entry.id)
        val storedFileName = checkNotNull(entry.storedFileName)
        val storedPath = checkNotNull(entry.storedPath)
        val sha256 = checkNotNull(entry.sha256)
        assertTrue(entryId.startsWith("font_"))
        assertEquals("Example.ttf", entry.displayName)
        assertEquals("Example.ttf", entry.sourceFileName)
        assertTrue(storedFileName.startsWith(entryId))
        assertTrue(storedFileName.endsWith(".ttf"))
        assertEquals(File(directory, storedFileName).absolutePath, storedPath)
        assertEquals(64, sha256.length)
        assertEquals(1234L, entry.importedAtEpochMs)
        assertTrue(File(storedPath).isFile)
        assertEquals(listOf(entry), store.listFonts())
    }

    @Test
    fun reusesExistingFontForDuplicateHash() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val first = writeFile("First.ttf", "same-font-data")
        val second = writeFile("Second.otf", "same-font-data")

        val firstEntry = store.registerCopiedFont(first, "First.ttf", 1000L)
        val secondEntry = store.registerCopiedFont(second, "Second.otf", 2000L)

        assertEquals(firstEntry, secondEntry)
        assertEquals(1, store.listFonts().size)
    }

    @Test
    fun keepsPrivateFontWhenRootPublicationFails() {
        val prefs = FakePrefs()
        val privateDirectory = temporaryFolder.newFolder("private-fonts")
        val unavailablePublicDirectory = File(privateDirectory, "missing/public-fonts")
        val store = LibraryStore(prefs, privateDirectory, unavailablePublicDirectory, null) { false }

        val entry = checkNotNull(
            store.registerCopiedFont(writeFile("Example.ttf", "private-font-data"), "Example.ttf", 1234L),
        )

        assertSame(PublicationStatus.PUBLISH_FAILED, entry.publicationStatus)
        assertEquals(entry.id, entry.collectionId)
        assertTrue(File(checkNotNull(entry.storedPath)).isFile)
        assertEquals(entry.storedPath, checkNotNull(store.resolveFontFile(checkNotNull(entry.id))).absolutePath)
    }

    @Test
    fun rebuildsCatalogForAuthoritativePrivateFontWhenCatalogWasOverwritten() {
        val prefs = FakePrefs()
        val directory = temporaryFolder.newFolder("fonts")
        val originalStore = LibraryStore(prefs, directory)
        val source = temporaryFolder.newFile("Example.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
        val original = checkNotNull(originalStore.registerCopiedFont(source, "Example.ttf", 1234L))
        prefs.edit().remove("font.library.entries").commit()

        val result = LibraryStore(prefs, directory).recoverMissingCatalogEntries()

        assertTrue(result.catalogUpdated)
        assertEquals(1, result.recoveredEntryCount)
        val originalId = checkNotNull(original.id)
        val recovered = checkNotNull(LibraryStore(prefs, directory).findById(originalId))
        assertEquals(original.storedPath, recovered.storedPath)
        assertEquals(original.sha256, recovered.sha256)
    }

    @Test
    fun migratesLegacyCatalogIntoDedicatedLocalPreferencesExactlyOnce() {
        val dedicatedPrefs = FakePrefs()
        val legacyPrefs = FakePrefs()
        legacyPrefs.edit().putString("font.library.entries", "[]").commit()

        LibraryStore(dedicatedPrefs, temporaryFolder.newFolder("fonts"), null, legacyPrefs)

        assertEquals("[]", dedicatedPrefs.getString("font.library.entries", null))
        assertFalse(legacyPrefs.contains("font.library.entries"))
    }

    @Test
    fun writesPublicationStatusWithCatalogEntry() {
        val prefs = FakePrefs()
        val store = LibraryStore(prefs, temporaryFolder.newFolder("fonts"))
        store.registerCopiedFont(writeFile("Example.ttf", "font-data"), "Example.ttf", 1234L)

        val catalog = prefs.getString("font.library.entries", "")
        assertTrue(checkNotNull(catalog).contains("publicationStatus"))
        assertTrue(checkNotNull(catalog).contains("collectionId"))
    }

    @Test
    fun derivesCollectionAndFaceFromLegacyTtcId() {
        val face = checkNotNull(Face.fromLegacyId("font_abcdef_ttc_7"))

        assertEquals("font_abcdef", face.collectionId)
        assertEquals(7, face.ttcIndex)
        assertEquals("font_abcdef_ttc_7", face.toLegacyId())
    }

    @Test
    fun preservesLegacyTtcFaceZeroId() {
        val face = checkNotNull(Face.fromLegacyId("font_abcdef_ttc_0"))

        assertEquals(0, face.ttcIndex)
        assertTrue(face.collectionFace)
        assertEquals("font_abcdef_ttc_0", face.toLegacyId())
    }

    @Test
    fun deletesAllFacesWhenDeletingOneTtcFace() {
        val prefs = FakePrefs()
        val store = LibraryStore(prefs, temporaryFolder.newFolder("fonts"))
        val faces = store.registerCopiedFontFaces(
            writeFile("Collection.ttc", "ttc-data"),
            "Collection.ttc",
            "Collection",
            FileKind.TTC,
            listOf(0, 1),
            1234L,
        )

        assertSame(LibraryStore.DeleteResult.DELETED, store.deleteFont(checkNotNull(faces[0].id)) { false })
        assertTrue(store.listFonts().isEmpty())
    }

    @Test
    fun healthReportSeparatesMissingAndOrphanedPrivateFiles() {
        val directory = temporaryFolder.newFolder("fonts")
        val store = LibraryStore(FakePrefs(), directory)
        val entry = store.registerCopiedFont(writeFile("Example.ttf", "font-data"), "Example.ttf", 1234L)
        assertTrue(File(checkNotNull(entry.storedPath)).delete())
        writeFileIn(directory, "orphan.ttf", "orphan-data")

        val health = store.inspectHealth()
        assertEquals(1, health.catalogEntryCount)
        assertEquals(1, health.missingPrivateFileCount)
        assertEquals(0, health.missingPublishedFallbackCount)
        assertEquals(1, health.orphanedPrivateFileCount)
    }

    @Test
    fun healthReportTreatsHashMismatchedPublishedFallbackAsMissing() {
        val prefs = FakePrefs()
        val privateDirectory = temporaryFolder.newFolder("private-fonts")
        val publicDirectory = temporaryFolder.newFolder("public-fonts")
        val store = LibraryStore(prefs, privateDirectory, publicDirectory, null) { false }
        val entry = store.registerCopiedFont(
            writeFile("Example.ttf", "private-font-data"), "Example.ttf", 1234L,
        )
        writeFileIn(publicDirectory, "dpis_${checkNotNull(entry.storedFileName)}", "different-public-data")
        val catalog = checkNotNull(prefs.getString("font.library.entries", ""))
            .replace("PUBLISH_FAILED", "PUBLISHED")
            .replace("PRIVATE", "PUBLISHED")
        prefs.edit().putString("font.library.entries", catalog).commit()

        assertEquals(1, store.inspectHealth().missingPublishedFallbackCount)
    }

    @Test
    fun replacesStaleDuplicateHashWhenStoredFileIsMissing() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val first = writeFile("First.ttf", "same-font-data")
        val second = writeFile("Second.otf", "same-font-data")
        val staleEntry = store.registerCopiedFont(first, "First.ttf", 1000L)
        assertTrue(File(checkNotNull(staleEntry.storedPath)).delete())

        val replacement = store.registerCopiedFont(second, "Second.otf", 2000L)

        assertEquals(staleEntry.id, replacement.id)
        assertEquals("Second.otf", replacement.sourceFileName)
        assertTrue(checkNotNull(replacement.storedFileName).endsWith(".otf"))
        assertTrue(File(checkNotNull(replacement.storedPath)).isFile)
        assertEquals(1, store.listFonts().size)
        assertEquals(replacement, store.findById(checkNotNull(replacement.id)))
    }

    @Test
    fun deletesUnusedFont() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(
            writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L,
        )

        val result = store.deleteFont(checkNotNull(entry.id)) { false }

        assertSame(LibraryStore.DeleteResult.DELETED, result)
        assertNull(store.findById(checkNotNull(entry.id)))
        assertFalse(File(checkNotNull(entry.storedPath)).exists())
        assertTrue(store.listFonts().isEmpty())
    }

    @Test
    fun deleteFailureToWriteMetadataKeepsFileAndEntry() {
        val prefs = FakePrefs()
        val store = LibraryStore(prefs, temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(
            writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L,
        )
        prefs.setCommitResult(false)

        val result = store.deleteFont(checkNotNull(entry.id)) { false }

        assertSame(LibraryStore.DeleteResult.DELETE_FAILED, result)
        assertEquals(entry, store.findById(checkNotNull(entry.id)))
        assertTrue(File(checkNotNull(entry.storedPath)).isFile)
    }

    @Test
    fun fileDeletionFailureRestoresMetadata() {
        val prefs = FakePrefs()
        val store = LibraryStore(prefs, temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(
            writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L,
        )
        val storedFile = File(checkNotNull(entry.storedPath))
        assertTrue(storedFile.delete())
        assertTrue(storedFile.mkdir())
        assertTrue(File(storedFile, "child").createNewFile())

        val result = store.deleteFont(checkNotNull(entry.id)) { false }

        assertSame(LibraryStore.DeleteResult.DELETE_FAILED, result)
        assertEquals(entry, store.findById(checkNotNull(entry.id)))
        assertTrue(storedFile.isDirectory)
    }

    @Test
    fun importFailureToWriteMetadataDeletesCopiedFile() {
        val prefs = FakePrefs()
        val directory = temporaryFolder.newFolder("fonts")
        val store = LibraryStore(prefs, directory)
        prefs.setCommitResult(false)

        try {
            store.registerCopiedFont(writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L)
        } catch (expected: java.io.IOException) {
            assertEquals(0, checkNotNull(directory.listFiles()).size)
            return
        }

        throw AssertionError("Expected metadata write failure")
    }

    @Test
    fun refusesDeleteWhenFontIsReferenced() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(
            writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L,
        )
        val result = store.deleteFont(checkNotNull(entry.id)) { fontId -> fontId == entry.id }

        assertSame(LibraryStore.DeleteResult.IN_USE, result)
        assertEquals(entry, store.findById(checkNotNull(entry.id)))
        assertTrue(File(checkNotNull(entry.storedPath)).isFile)
    }

    @Test
    fun resolvesExistingFontFile() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(
            writeFile("Example.otf", "fake-font-data"), "Example.otf", 1234L,
        )

        val resolved = checkNotNull(store.resolveFontFile(checkNotNull(entry.id)))

        assertEquals(File(checkNotNull(entry.storedPath)), resolved)
        assertTrue(resolved.isFile)
    }

    @Test
    fun malformedJsonReturnsEmptyList() {
        val prefs = FakePrefs()
        prefs.edit().putString("font.library.entries", "{not-json").commit()

        assertTrue(LibraryStore(prefs, temporaryFolder.newFolder("fonts")).listFonts().isEmpty())
    }

    @Test
    fun deletesPrivateFontWhenPublishedFallbackCleanupCannotUseRoot() {
        val prefs = FakePrefs()
        val privateDirectory = temporaryFolder.newFolder("private-fonts")
        val store = LibraryStore(
            prefs, privateDirectory, temporaryFolder.newFolder("public-fonts"), null,
        ) { false }
        val entry = store.registerCopiedFont(
            writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L,
        )
        val catalog = checkNotNull(prefs.getString("font.library.entries", ""))
            .replace("PUBLISH_FAILED", "PUBLISHED")
        prefs.edit().putString("font.library.entries", catalog).commit()

        val result = store.deleteFont(checkNotNull(entry.id)) { false }

        assertSame(LibraryStore.DeleteResult.DELETED, result)
        assertFalse(File(checkNotNull(entry.storedPath)).exists())
        assertTrue(store.listFonts().isEmpty())
    }

    @Test
    fun purgeKeepsFontFilesWhenCatalogIsUnreadable() {
        val prefs = FakePrefs()
        val directory = temporaryFolder.newFolder("fonts")
        val fontFile = writeFileIn(directory, "font_preserve.ttf", "font-data")
        val stagingFile = writeFileIn(directory, "font_import_stale.ttf", "temporary-data")
        prefs.edit().putString("font.library.entries", "{not-json").commit()

        LibraryStore(prefs, directory).purgeOrphanedFiles()

        assertTrue(fontFile.isFile)
        assertFalse(stagingFile.exists())
    }

    @Test
    fun invalidEntriesAreIgnored() {
        val prefs = FakePrefs()
        prefs.edit().putString("font.library.entries", "[{\"id\":\"font_missing_fields\"}]").commit()

        assertTrue(LibraryStore(prefs, temporaryFolder.newFolder("fonts")).listFonts().isEmpty())
    }

    @Test
    fun blankRequiredFieldEntriesAreIgnored() {
        val prefs = FakePrefs()
        val metadata = """[{"id":"   ","displayName":"Example.ttf","sourceFileName":"Example.ttf","storedFileName":"font_bad.ttf","storedPath":"   ","sha256":"abc","importedAtEpochMs":1234}]"""
        prefs.edit().putString("font.library.entries", metadata).commit()

        assertTrue(LibraryStore(prefs, temporaryFolder.newFolder("fonts")).listFonts().isEmpty())
    }

    @Test
    fun quotedAndBackslashSourceFileNameRoundTrips() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val sourceFileName = "Quote \"Mono\\One\".ttf"
        val entry = store.registerCopiedFont(writeFile("Source.ttf", "fake-font-data"), sourceFileName, 1234L)

        val roundTripped = checkNotNull(store.findById(checkNotNull(entry.id)))
        assertEquals(sourceFileName, roundTripped.displayName)
        assertEquals(sourceFileName, roundTripped.sourceFileName)
        assertEquals(entry, roundTripped)
    }

    @Test
    fun leadingAndTrailingSpacesInSourceFileNameRoundTrip() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val sourceFileName = "  Display Font.ttf  "
        val entry = store.registerCopiedFont(writeFile("Source.ttf", "fake-font-data"), sourceFileName, 1234L)

        val roundTripped = checkNotNull(store.findById(checkNotNull(entry.id)))
        assertEquals("Display Font.ttf", roundTripped.displayName)
        assertEquals(sourceFileName, roundTripped.sourceFileName)
    }
    @Test
    fun registersImportedFontWithCustomDisplayName() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))

        val entry = store.registerCopiedFont(
            writeFile("Source.ttf", "fake-font-data"), "Source.ttf", "Friendly Name", 1234L,
        )

        assertEquals("Friendly Name", entry.displayName)
        assertEquals("Source.ttf", entry.sourceFileName)
    }

    @Test
    fun importedDisplayNamesAreUnique() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        store.registerCopiedFont(writeFile("One.ttf", "one"), "One.ttf", "Friendly", 1L)

        val second = store.registerCopiedFont(writeFile("Two.ttf", "two"), "Two.ttf", "friendly", 2L)

        assertEquals("friendly (2)", second.displayName)
    }

    @Test
    fun renamesImportedFontWhenNameIsUnique() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L)

        assertSame(LibraryStore.RenameResult.RENAMED, store.renameFont(checkNotNull(entry.id), "Display Name"))
        val renamed = checkNotNull(store.findById(checkNotNull(entry.id)))
        assertEquals("Display Name", renamed.displayName)
        assertEquals("Display Name", renamed.collectionDisplayName)
    }

    @Test
    fun renamesTtcCollectionWithoutOverwritingFaceLabels() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val faces = store.registerCopiedFontFaces(
            writeFile("Collection.ttc", "same-ttc-data"),
            "Collection.ttc",
            "Collection.ttc",
            FileKind.TTC,
            listOf(0, 1),
            1234L,
        )
        val firstFaceLabel = faces[0].displayName
        val secondFaceLabel = faces[1].displayName

        assertSame(
            LibraryStore.RenameResult.RENAMED,
            store.renameFont(checkNotNull(faces[0].id), "Collection Alias"),
        )

        assertEquals(firstFaceLabel, checkNotNull(store.findById(checkNotNull(faces[0].id))).displayName)
        assertEquals(secondFaceLabel, checkNotNull(store.findById(checkNotNull(faces[1].id))).displayName)
        assertEquals("Collection Alias", checkNotNull(store.findById(checkNotNull(faces[0].id))).collectionDisplayName)
        assertEquals("Collection Alias", checkNotNull(store.findById(checkNotNull(faces[1].id))).collectionDisplayName)
    }

    @Test
    fun disambiguatesTtcCollectionAliasesAcrossDifferentFiles() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val first = store.registerCopiedFontFaces(
            writeFile("First.ttc", "first-ttc-data"), "First.ttc", "Shared collection",
            FileKind.TTC, listOf(0), 1234L,
        )
        val second = store.registerCopiedFontFaces(
            writeFile("Second.ttc", "second-ttc-data"), "Second.ttc", "Shared collection",
            FileKind.TTC, listOf(0), 1235L,
        )

        assertEquals("Shared collection", first[0].collectionDisplayName)
        assertEquals("Shared collection (2)", second[0].collectionDisplayName)
    }

    @Test
    fun renameRejectsDuplicateDisplayName() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        store.registerCopiedFont(writeFile("One.ttf", "one"), "One.ttf", "One", 1L)
        val second = store.registerCopiedFont(writeFile("Two.ttf", "two"), "Two.ttf", "Two", 2L)

        val result = store.renameFont(checkNotNull(second.id), "one")

        assertSame(LibraryStore.RenameResult.DUPLICATE_NAME, result)
        assertEquals("Two", checkNotNull(store.findById(checkNotNull(second.id))).displayName)
    }

    @Test
    fun renameRejectsBlankDisplayName() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L)

        val result = store.renameFont(checkNotNull(entry.id), " \n ")

        assertSame(LibraryStore.RenameResult.INVALID_NAME, result)
    }

    @Test
    fun malformedEscapedMetadataReturnsEmptyList() {
        val prefs = FakePrefs()
        prefs.edit()
            .putString(
                "font.library.entries",
                "[{\"id\":\"font_bad\",\"displayName\":\"bad\\q\",\"sourceFileName\":\"bad.ttf\"," +
                    "\"storedFileName\":\"font_bad.ttf\",\"storedPath\":\"missing.ttf\"," +
                    "\"sha256\":\"abc\",\"importedAtEpochMs\":1234}]",
            )
            .commit()

        assertTrue(LibraryStore(prefs, temporaryFolder.newFolder("fonts")).listFonts().isEmpty())
    }

    @Test
    fun oldMetadataDefaultsTtcIndexToZero() {
        val prefs = FakePrefs()
        val directory = temporaryFolder.newFolder("fonts")
        val stored = File(directory, "font_old.ttf")
        assertTrue(stored.createNewFile())
        val storedPath = stored.absolutePath.replace("\\", "\\\\")
        prefs.edit()
            .putString(
                "font.library.entries",
                "[{\"id\":\"font_old\",\"displayName\":\"Old\",\"sourceFileName\":\"Old.ttf\"," +
                    "\"storedFileName\":\"font_old.ttf\",\"storedPath\":\"$storedPath\"," +
                    "\"sha256\":\"abcdef\",\"importedAtEpochMs\":1234}]",
            )
            .commit()

        assertEquals(0, checkNotNull(LibraryStore(prefs, directory).findById("font_old")).ttcIndex)
    }

    @Test
    fun registersMultipleTtcFacesAgainstOneStoredFile() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entries = store.registerCopiedFontFaces(
            writeFile("Collection.ttc", "same-ttc-data"), "Collection.ttc", "Collection",
            FileKind.TTC, listOf(0, 2), 1234L,
        )

        assertEquals(2, entries.size)
        assertTrue(checkNotNull(entries[0].id).endsWith("_ttc_0"))
        assertTrue(checkNotNull(entries[1].id).endsWith("_ttc_2"))
        assertEquals(0, entries[0].ttcIndex)
        assertEquals(2, entries[1].ttcIndex)
        assertEquals(entries[0].storedPath, entries[1].storedPath)
        assertTrue(checkNotNull(entries[0].storedFileName).endsWith(".ttc"))
        assertEquals(2, store.listFonts().size)
    }

    @Test
    fun reusesExistingTtcFaceByHashAndIndex() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val first = writeFile("First.ttc", "same-ttc-data")
        val second = writeFile("Second.ttc", "same-ttc-data")

        val firstEntries = store.registerCopiedFontFaces(first, "First.ttc", "First", FileKind.TTC, listOf(1), 1000L)
        val secondEntries = store.registerCopiedFontFaces(second, "Second.ttc", "Second", FileKind.TTC, listOf(1), 2000L)

        assertEquals(firstEntries[0], secondEntries[0])
        assertEquals(1, store.listFonts().size)
    }

    @Test
    fun deletingOneTtcFaceDeletesTheWholeCollection() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entries = store.registerCopiedFontFaces(
            writeFile("Collection.ttc", "same-ttc-data"), "Collection.ttc", "Collection",
            FileKind.TTC, listOf(0, 1), 1234L,
        )
        val sharedFile = File(checkNotNull(entries[0].storedPath))

        assertSame(LibraryStore.DeleteResult.DELETED, store.deleteFont(checkNotNull(entries[0].id)) { false })
        assertNull(store.findById(checkNotNull(entries[0].id)))
        assertNull(store.findById(checkNotNull(entries[1].id)))
        assertFalse(sharedFile.exists())
    }

    @Test
    fun deletingACollectionTwiceReportsNotFound() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entries = store.registerCopiedFontFaces(
            writeFile("Collection.ttc", "same-ttc-data"), "Collection.ttc", "Collection",
            FileKind.TTC, listOf(0, 1), 1234L,
        )
        val sharedFile = File(checkNotNull(entries[0].storedPath))
        assertSame(LibraryStore.DeleteResult.DELETED, store.deleteFont(checkNotNull(entries[0].id)) { false })

        val result = store.deleteFont(checkNotNull(entries[1].id)) { false }

        assertSame(LibraryStore.DeleteResult.NOT_FOUND, result)
        assertFalse(sharedFile.exists())
    }

    @Test
    fun ttcBatchCommitFailureLeavesNoStoredFiles() {
        val prefs = FakePrefs()
        val directory = temporaryFolder.newFolder("fonts")
        val store = LibraryStore(prefs, directory)
        prefs.setCommitResult(false)

        try {
            store.registerCopiedFontFaces(
                writeFile("Collection.ttc", "same-ttc-data"), "Collection.ttc", "Collection",
                FileKind.TTC, listOf(0, 1), 1234L,
            )
        } catch (expected: java.io.IOException) {
            assertEquals(0, checkNotNull(directory.listFiles()).size)
            return
        }

        throw AssertionError("Expected metadata write failure")
    }

    private fun writeFile(name: String, content: String): File =
        writeFile(temporaryFolder.newFile(name), content)

    private fun writeFileIn(directory: File, name: String, content: String): File =
        writeFile(File(directory, name), content)

    private fun writeFile(file: File, content: String): File {
        file.outputStream().use { it.write(content.toByteArray(StandardCharsets.UTF_8)) }
        return file
    }
}
