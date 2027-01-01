package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DiagnosticPackageCacheTest {
    @Test
    fun acceptedSaveCopiesTheSelectedPackageBeforeALaterDeletion() {
        val directory = Files.createTempDirectory("dpis-save").toFile()
        try {
            val file = File(directory, "dpis-diagnostic-example-20231201-010203-20231201-010204.zip")
            file.writeText("selected package")
            val cache = DiagnosticPackageCache()
            val selection = cache.list(directory).single().selection
            val destination = ByteArrayOutputStream()
            val saved = CompletableFuture<Boolean>()
            val deletion = DiagnosticPackageCache.withFileOperations {
                cache.save(directory, selection, { destination }) { saved.complete(it) }
                DiagnosticPackageCache.fileOperationsExecutor.submit<Boolean> { cache.delete(directory, selection) }
            }

            assertTrue(deletion.get(5, TimeUnit.SECONDS))
            assertFalse(file.exists())
            assertTrue(saved.get(5, TimeUnit.SECONDS))
            assertEquals("selected package", destination.toString("UTF-8"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun saveRechecksTheSelectionAfterEarlierQueuedCleanupAndRepublication() {
        val directory = Files.createTempDirectory("dpis-save-queued").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val result = ExportBuilderFixtures.result()
            val original = builder.buildPackage(result)
            val saved = CompletableFuture<Boolean>()
            var opened = false
            val replacement = DiagnosticPackageCache.withFileOperations {
                val queued = DiagnosticPackageCache.fileOperationsExecutor.submit<ExportBuilder.DiagnosticPackage> {
                    check(cache.delete(directory, original.selection))
                    builder.buildPackage(result)
                }
                cache.save(directory, original.selection, {
                    opened = true
                    ByteArrayOutputStream()
                }) { saved.complete(it) }
                queued
            }
            assertEquals(original.fileName, replacement.get(5, TimeUnit.SECONDS).fileName)
            assertFalse(saved.get(5, TimeUnit.SECONDS))
            assertFalse(opened)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aLegacyZipCanStillBeSavedButItsSelectionCannotSaveANewPublication() {
        val directory = Files.createTempDirectory("dpis-save-legacy").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val result = ExportBuilderFixtures.result()
            val file = File(directory, builder.buildFileName(result))
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("diagnostic.txt"))
                zip.write("[manifest]\ndurationMs: 15000\n".toByteArray())
            }
            val history = cache.list(directory).single()
            assertEquals(15L, history.durationSeconds)
            val selected = checkNotNull(DiagnosticPackageCache.Selection.restore(history.selection.savedState()))
            val destination = ByteArrayOutputStream()
            val saved = CompletableFuture<Boolean>()
            cache.save(directory, selected, { destination }) { saved.complete(it) }
            assertTrue(saved.get(5, TimeUnit.SECONDS))
            assertTrue(file.readBytes().contentEquals(destination.toByteArray()))

            assertTrue(cache.delete(directory, selected))
            val replacement = builder.buildPackage(result)
            assertEquals(file, replacement.zipFile)
            assertNull(cache.find(directory, selected))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun missingOrEmptyPackageDoesNotTruncateTheSaveDestination() {
        val directory = Files.createTempDirectory("dpis-save").toFile()
        try {
            val file = File(directory, "dpis-diagnostic-example-20231201-010203-20231201-010204.zip")
            val cache = DiagnosticPackageCache()
            file.writeText("selected package")
            val selected = cache.list(directory).single().selection
            assertTrue(file.delete())
            for (empty in listOf(false, true)) {
                if (empty) file.createNewFile()
                val saved = CompletableFuture<Boolean>()
                var opened = false
                cache.save(
                    directory,
                    if (empty) cache.list(directory).single().selection else selected,
                    openDestination = {
                        opened = true
                        ByteArrayOutputStream()
                    },
                ) { saved.complete(it) }
                assertFalse(saved.get(5, TimeUnit.SECONDS))
                assertFalse(opened)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun listsValidPackagesNewestFirstAndIgnoresInvalidFiles() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val older = File(
                directory,
                "dpis-diagnostic-com.example-my_app-20231201-010203-20231201-010204.zip",
            ).apply { writeText("older") }
            val newer = File(
                directory,
                "dpis-diagnostic-org.example-tool-20231202-010203-20231202-010204.zip",
            ).apply { writeText("newer-content") }
            val duplicateTimestamp = File(
                directory,
                "dpis-diagnostic-org.example-tool-20231202-010203-20231202-010204-1.zip",
            ).apply { writeText("retained duplicate") }
            File(directory, "unrelated.zip").writeText("ignored")
            File(directory, "dpis-diagnostic-com.example-20231201-010203.zip").writeText("ignored")
            File(directory, "dpis-diagnostic-com.example-invalid-2023-01-01-20231201-010203.zip")
                .writeText("ignored")
            File(directory, "dpis-diagnostic-com.example-20231201-010203-20231201-010204.zip.tmp")
                .writeText("ignored")
            File(directory, "dpis-diagnostic-dir-20231201-010203-20231201-010204.zip")
                .mkdir()

            older.setLastModified(1_000L)
            newer.setLastModified(2_000L)
            duplicateTimestamp.setLastModified(3_000L)

            val entries = DiagnosticPackageCache().list(directory)

            assertEquals(listOf(duplicateTimestamp, newer, older), entries.map { it.file })
            assertEquals(
                listOf("org.example-tool", "org.example-tool", "com.example-my_app"),
                entries.map { it.packageName },
            )
            assertEquals(listOf(3_000L, 2_000L, 1_000L), entries.map { it.lastModified })
            assertEquals(listOf(1L, 1L, 1L), entries.map { it.durationSeconds })
            val expectedDate = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .parse("20231202-010203")!!.time
            assertEquals(expectedDate, entries[0].recordingDate)
            assertEquals(
                listOf(duplicateTimestamp.length(), newer.length(), older.length()),
                entries.map { it.sizeBytes },
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun invalidOrReverseRecordingWindowsKeepMetadataSafe() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val invalid = File(
                directory,
                "dpis-diagnostic-invalid-20230230-010203-20230230-010204.zip",
            ).apply { writeText("invalid date") }
            val reverse = File(
                directory,
                "dpis-diagnostic-reverse-20231202-010204-20231202-010203.zip",
            ).apply { writeText("reverse window") }

            val entries = DiagnosticPackageCache().list(directory).associateBy { it.file.name }

            assertEquals(2, entries.size)
            assertNull(entries.getValue(invalid.name).recordingDate)
            assertNull(entries.getValue(invalid.name).durationSeconds)
            assertTrue(entries.getValue(reverse.name).recordingDate != null)
            assertNull(entries.getValue(reverse.name).durationSeconds)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun manifestTimesFallBackToFilenameIndependently() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val reports = listOf(
                "[manifest]\nstartedAtEpochMs: -1\ndurationMs: -1\n",
                "[manifest]\nstartedAtEpochMs: 999999999999999999999\ndurationMs: 999999999999999999999\n",
                "[manifest]\npackage: example\n\n[events]\nstartedAtEpochMs: 1\ndurationMs: 90000\n",
                "[manifest]\nstartedAtEpochMs: 1701392523123\n",
                "[manifest]\ndurationMs: 15000\n",
            )
            reports.forEachIndexed { index, report ->
                val file = File(directory, "dpis-diagnostic-app-20231201-010203-20231201-010208-$index.zip")
                ZipOutputStream(file.outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry("diagnostic.txt"))
                    zip.write(report.toByteArray())
                }
            }

            val entries = DiagnosticPackageCache().list(directory).sortedBy { it.file.name }
            val fileStart = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse("20231201-010203")!!.time
            assertEquals(
                listOf(fileStart, fileStart, fileStart, 1_701_392_523_123L, fileStart),
                entries.map { it.recordingDate },
            )
            assertEquals(listOf(5L, 5L, 5L, 5L, 15L), entries.map { it.durationSeconds })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun restoredSaveSelectionResolvesOnlyAnExistingDiagnosticZip() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val zip = File(directory, "dpis-diagnostic-com.example.app-20231201-010203-20231201-010204.zip")
            zip.writeText("diagnostic package")
            val cache = DiagnosticPackageCache()

            val state = cache.list(directory).single().selection.savedState()
            val selection = checkNotNull(DiagnosticPackageCache.Selection.restore(state))
            assertNull(DiagnosticPackageCache.Selection.restore(arrayOf(zip.name)))
            assertNull(DiagnosticPackageCache.Selection.restore(arrayOf(zip.name, "")))
            assertEquals(zip, cache.find(directory, selection))
            assertNull(cache.find(directory, selection.copy(fileName = "other/${zip.name}")))
            assertNull(cache.find(directory, selection.copy(fileName = "other\\${zip.name}")))
            assertTrue(zip.delete())
            assertNull(cache.find(directory, selection))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun preparingThePathBeforeSharingPublishesOneReusableCopyWithTheRealFilename() {
        val directory = Files.createTempDirectory("dpis-copy-path").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            builder.buildPackage(ExportBuilderFixtures.result())
            val result = builder.buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME)
            val entry = cache.list(directory).single { it.file == result.zipFile }
            assertFalse(shared.exists())

            val copy = checkNotNull(cache.prepareSharedCopy(directory, result.selection))
            assertEquals(File(shared, "v2/id-${result.selection.version}/${result.fileName}"), copy)
            assertArrayEquals(entry.file.readBytes(), copy.readBytes())
            assertTrue(copy.setLastModified(1_000L))

            assertEquals(copy, cache.prepareSharedCopy(directory, entry.selection))
            assertTrue(copy.lastModified() > 1_000L)
            assertEquals(listOf(copy), shared.walkTopDown().filter { it.isFile }.toList())
            assertEquals(2, cache.list(directory).size)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aReusedFilenameCannotRedirectAnIssuedPathOrOverwriteAnOldFlatCopy() {
        val directory = Files.createTempDirectory("dpis-share-reuse").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val first = builder.buildPackage(ExportBuilderFixtures.result())
            val original = checkNotNull(first.zipFile)
            val bytes = original.readBytes()
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val flat = original.copyTo(File(shared, first.fileName))
            val issued = checkNotNull(cache.prepareSharedCopy(directory, first.selection))
            first.deleteZipFile()
            val second = builder.buildPackage(ExportBuilderFixtures.result(timelineEvents = listOf("replacement")))
            assertEquals(first.fileName, second.fileName)

            assertNull(cache.prepareSharedCopy(directory, first.selection))
            val current = checkNotNull(cache.prepareSharedCopy(directory, second.selection))
            assertTrue(current != issued)
            assertArrayEquals(checkNotNull(second.zipFile).readBytes(), current.readBytes())
            assertArrayEquals(bytes, issued.readBytes())
            assertArrayEquals(bytes, flat.readBytes())
            assertFalse(cache.delete(directory, first.selection))
            assertTrue(cache.delete(directory, second.selection))
            assertFalse(current.parentFile!!.exists())
            assertArrayEquals(bytes, issued.readBytes())
            assertArrayEquals(bytes, flat.readBytes())

            assertTrue(cache.delete(directory, first.selection))
            assertFalse(shared.exists())
            val third = builder.buildPackage(ExportBuilderFixtures.result())
            assertEquals(first.fileName, third.fileName)
            assertTrue(checkNotNull(cache.prepareSharedCopy(directory, third.selection)).isFile)
            assertFalse(issued.exists())
            assertFalse(flat.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aConflictingCopyIsNeverOverwrittenOrUsedAsAFallback() {
        val directory = Files.createTempDirectory("dpis-share-conflict").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val first = builder.buildPackage(ExportBuilderFixtures.result())
            val copy = checkNotNull(cache.prepareSharedCopy(directory, first.selection))
            val other = builder.buildPackage(ExportBuilderFixtures.result())
            val conflict = checkNotNull(other.zipFile).readBytes()
            copy.writeBytes(conflict)

            assertNull(cache.prepareSharedCopy(directory, first.selection))
            assertArrayEquals(conflict, copy.readBytes())
            assertFalse(File(directory, "${DiagnosticPackageCache.SHARED_DIRECTORY_NAME}/${first.fileName}").exists())
            assertTrue(cache.delete(directory, first.selection))
            assertArrayEquals(conflict, copy.readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun untrustedCommentsAndMatchingLegacyMetadataCannotAliasDifferentLogContents() {
        val directory = Files.createTempDirectory("dpis-share-legacy").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val comment = "../../untrusted"
            val source = legacyPackage(directory, "old", comment)
            val selection = cache.list(directory).single().selection
            val modified = source.lastModified()
            val oldBytes = source.readBytes()
            val old = checkNotNull(cache.prepareSharedCopy(directory, selection))
            assertTrue(Regex("sha256-[0-9a-f]{64}").matches(old.parentFile!!.name))
            assertEquals(File(directory, "${DiagnosticPackageCache.SHARED_DIRECTORY_NAME}/v2"), old.parentFile!!.parentFile)
            legacyPackage(directory, "new", comment)
            assertTrue(source.setLastModified(modified))
            assertEquals(oldBytes.size.toLong(), source.length())
            assertNull(cache.find(directory, selection))
            assertNull(cache.prepareSharedCopy(directory, selection))

            val replacement = cache.list(directory).single().selection
            val current = checkNotNull(cache.prepareSharedCopy(directory, replacement))
            assertTrue(old != current)
            assertArrayEquals(oldBytes, old.readBytes())
            assertFalse(cache.delete(directory, selection))
            assertArrayEquals(source.readBytes(), current.readBytes())
            assertTrue(cache.delete(directory, replacement))
            assertFalse(source.exists())
            assertFalse(current.exists())
            assertFalse(cache.delete(directory, selection))
            assertArrayEquals(oldBytes, old.readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun restoredSelectionWithANoncanonicalCommentCannotSaveAReplacementEvenBeforeFirstShare() {
        val directory = Files.createTempDirectory("dpis-save-comment").toFile()
        try {
            val cache = DiagnosticPackageCache()
            for (comment in listOf("AAAAAAAA-AAAA-AAAA-AAAA-AAAAAAAAAAAA", "sha256-" + "a".repeat(64), " ")) {
                val file = legacyPackage(directory, "first", comment)
                val state = cache.list(directory).single().selection.savedState()
                val selected = checkNotNull(DiagnosticPackageCache.Selection.restore(state))
                assertEquals(file, cache.find(directory, selected))
                legacyPackage(directory, "replacement with different logs", comment)
                val saved = CompletableFuture<Boolean>()
                var opened = false
                cache.save(directory, selected, {
                    opened = true
                    ByteArrayOutputStream()
                }) { saved.complete(it) }

                assertFalse(saved.get(5, TimeUnit.SECONDS))
                assertFalse(opened)
                assertFalse(cache.delete(directory, selected))
                val current = cache.list(directory).single().selection
                val copy = checkNotNull(cache.prepareSharedCopy(directory, current))
                assertArrayEquals(file.readBytes(), copy.readBytes())
                assertTrue(cache.delete(directory, current))
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun matchingLegacyCopiesAcrossLayoutsWaitForEachOtherAndDeleteTogether() {
        val directory = Files.createTempDirectory("dpis-legacy-layouts").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val source = legacyPackage(directory, "log")
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val flat = source.copyTo(File(shared, source.name))
            val copy = checkNotNull(cache.prepareSharedCopy(directory, cache.list(directory).single().selection))
            val now = TimeUnit.DAYS.toMillis(10)
            val cutoff = now - TimeUnit.DAYS.toMillis(3)
            val files = listOf(source, flat, copy)
            for (fresh in files) {
                files.forEach { assertTrue(it.setLastModified(if (it == fresh) cutoff else cutoff - 1000)) }
                assertEquals(0, cache.deleteExpired(directory, 3, now))
                assertTrue(files.all { it.isFile })
            }

            assertTrue(cache.delete(directory, cache.list(directory).single().selection))
            assertTrue(files.none { it.exists() })
            assertFalse(shared.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aFailedFlatOrV2DeletionKeepsTheLegacyPackageListedForRetry() {
        val directory = Files.createTempDirectory("dpis-delete-retry").toFile()
        try {
            val cache = DiagnosticPackageCache()
            for (failFlat in listOf(true, false)) {
                val source = legacyPackage(directory, "log")
                val selection = cache.list(directory).single().selection
                val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
                val flat = source.copyTo(File(shared, source.name))
                val v2 = checkNotNull(cache.prepareSharedCopy(directory, selection))
                val (blocked, removed) = if (failFlat) flat to v2 else v2 to flat

                assertFalse(cache.delete(directory, selection) { copy -> copy != blocked && copy.delete() })
                assertFalse(removed.exists())
                assertArrayEquals(source.readBytes(), blocked.readBytes())
                val retry = cache.list(directory).single().selection
                assertEquals(selection, retry)

                assertTrue(cache.delete(directory, retry))
                assertFalse(source.exists())
                assertFalse(shared.exists())
                assertTrue(cache.delete(directory, selection))
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aLegacyDeletionRetryRejectsAMissingOrReplacedOriginal() {
        val directory = Files.createTempDirectory("dpis-delete-replaced").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val source = legacyPackage(directory, "old")
            val selection = cache.list(directory).single().selection
            val bytes = source.readBytes()
            val copy = checkNotNull(cache.prepareSharedCopy(directory, selection))
            assertFalse(cache.delete(directory, selection) { false })

            assertTrue(source.delete())
            assertFalse(cache.delete(directory, selection))
            assertArrayEquals(bytes, copy.readBytes())

            val replacement = legacyPackage(directory, "replacement logs")
            val current = cache.list(directory).single().selection
            val newCopy = checkNotNull(cache.prepareSharedCopy(directory, current))
            assertFalse(cache.delete(directory, selection))
            assertArrayEquals(replacement.readBytes(), newCopy.readBytes())
            assertArrayEquals(bytes, copy.readBytes())
            assertTrue(cache.delete(directory, current))
            assertFalse(newCopy.exists())
            assertArrayEquals(bytes, copy.readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun expiryFailureProtectsTheMatchingArchiveButDoesNotBlockAReusedName() {
        val directory = Files.createTempDirectory("dpis-expiry-failure").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val cache = DiagnosticPackageCache()
            val first = builder.buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val flat = checkNotNull(first.zipFile).copyTo(File(shared, first.fileName))
            val previousCopy = checkNotNull(cache.prepareSharedCopy(directory, first.selection))
            first.deleteZipFile()
            val replacement = builder.buildPackage(ExportBuilderFixtures.result())
            val source = checkNotNull(replacement.zipFile)
            val copy = checkNotNull(cache.prepareSharedCopy(directory, replacement.selection))
            assertEquals(flat.name, source.name)
            for (file in listOf(flat, previousCopy, copy, source)) assertTrue(file.setLastModified(1_000L))

            // The counter tracks completely cleared filenames, including on a partial failure.
            assertEquals(0, cache.deleteExpired(directory, 3) { it != flat && it.delete() })
            assertTrue(flat.isFile)
            assertTrue(previousCopy.isFile)
            assertFalse(source.exists())
            assertFalse(copy.exists())
            assertEquals(1, cache.deleteExpired(directory, 3))
            assertFalse(shared.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun orphanedCopiesExpireTogetherWithoutExtendingTheLifeOfASameNamedReplacement() {
        val directory = Files.createTempDirectory("dpis-share-expiry").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val first = builder.buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val flat = checkNotNull(first.zipFile).copyTo(File(shared, first.fileName))
            val old = checkNotNull(cache.prepareSharedCopy(directory, first.selection))
            first.deleteZipFile()
            val replacement = builder.buildPackage(ExportBuilderFixtures.result())
            val source = checkNotNull(replacement.zipFile)
            val recent = checkNotNull(cache.prepareSharedCopy(directory, replacement.selection))
            val now = TimeUnit.DAYS.toMillis(10)
            val cutoff = now - TimeUnit.DAYS.toMillis(3)
            for (file in listOf(flat, source, recent)) assertTrue(file.setLastModified(cutoff - 1000))
            assertTrue(old.setLastModified(cutoff))

            assertEquals(0, cache.deleteExpired(directory, DiagnosticPackageCache.FOREVER, now))
            assertTrue(listOf(flat, old, source, recent).all { it.isFile })
            assertEquals(1, cache.deleteExpired(directory, 3, now))
            assertFalse(source.exists())
            assertFalse(recent.parentFile!!.exists())
            assertTrue(old.isFile)
            assertTrue(flat.isFile)
            assertEquals(1, cache.deleteExpired(directory, 3, now + 1_000))
            assertFalse(shared.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun maintenanceOnlyVisitsDiagnosticFilesAtRecognizedShareDepths() {
        val directory = Files.createTempDirectory("dpis-share-depth").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val result = ExportBuilderFixtures.cacheBuilder(directory).buildPackage(ExportBuilderFixtures.result())
            val copy = checkNotNull(cache.prepareSharedCopy(directory, result.selection))
            val key = checkNotNull(copy.parentFile)
            val layout = checkNotNull(key.parentFile)
            val unrelated = listOf(
                copy.copyTo(File(layout, copy.name)),
                copy.copyTo(File(layout, "id-invalid/${copy.name}")),
                copy.copyTo(File(key, "nested/${copy.name}")),
                copy.copyTo(File(key, "unrelated.zip")),
            )
            unrelated.forEach { assertTrue(it.setLastModified(1_000L)) }
            assertTrue(copy.setLastModified(1_000L))
            result.deleteZipFile()

            assertEquals(1, cache.deleteExpired(directory, 3))
            assertFalse(copy.exists())
            assertTrue(cache.delete(directory, result.selection))
            assertTrue(unrelated.all { it.isFile })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun explicitlyDeletesTheMatchingLegacyCopyEvenIfItsModificationTimeDiffers() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val zip = legacyPackage(directory, "log")
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val copy = zip.copyTo(File(shared, zip.name))
            assertTrue(copy.setLastModified(1_000L))
            val other = File(directory, "dpis-diagnostic-other-20231201-010203-20231201-010204.zip")
                .apply { writeText("other package") }
            val otherCopy = other.copyTo(File(shared, other.name))
            val cache = DiagnosticPackageCache()

            val selection = cache.list(directory).single { it.file == zip }.selection
            assertTrue(cache.delete(directory, selection))
            assertFalse(zip.exists())
            assertFalse(copy.exists())
            assertTrue(other.isFile)
            assertTrue(otherCopy.isFile)

            assertTrue(cache.delete(directory, selection))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun deletingAReplacementPreservesThePreviousSharedArchiveForItsOwnSelection() {
        val directory = Files.createTempDirectory("dpis-delete-reused").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val result = ExportBuilderFixtures.result()
            val first = builder.buildPackage(result)
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val copy = checkNotNull(first.zipFile).copyTo(File(shared, first.fileName))
            first.deleteZipFile()
            val replacement = builder.buildPackage(result)
            assertEquals(first.fileName, replacement.fileName)

            val cache = DiagnosticPackageCache()
            assertTrue(cache.delete(directory, replacement.selection))
            assertFalse(checkNotNull(replacement.zipFile).exists())
            assertTrue(copy.isFile)
            assertTrue(cache.delete(directory, first.selection))
            assertFalse(copy.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun legacyDeletionPreservesDifferentLogsEvenWithIdenticalSelectionMetadata() {
        val directory = Files.createTempDirectory("dpis-delete-legacy").toFile()
        try {
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val source = legacyPackage(directory, "new")
            val cache = DiagnosticPackageCache()
            val selection = cache.list(directory).single().selection
            source.copyTo(File(shared, source.name))
            assertFalse(cache.delete(directory, selection) { false })

            // The failed copy was replaced before retry, even though its selection metadata still matches.
            val copy = legacyPackage(shared, "old")
            assertTrue(copy.setLastModified(source.lastModified()))
            assertEquals(selection, cache.list(shared).single().selection)

            assertTrue(cache.delete(directory, selection))
            assertFalse(source.exists())
            assertTrue(copy.isFile)
            // With the original gone, even matching legacy metadata cannot prove ownership.
            assertFalse(cache.delete(directory, selection))
            assertTrue(copy.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun legacyPackage(directory: File, log: String, comment: String? = null): File {
        val file = File(directory, "dpis-diagnostic-app-20231201-010203-20231201-010208.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            if (comment != null) zip.setComment(comment)
            zip.putNextEntry(ZipEntry("diagnostic.txt"))
            zip.write("same report".toByteArray())
            zip.putNextEntry(ZipEntry("dpis-log.txt"))
            zip.write(log.toByteArray())
        }
        return file
    }

    @Test
    fun explicitDeletionRejectsPathsAndNonDiagnosticFiles() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val nested = File(directory, "nested").apply { mkdir() }
            val zip = File(nested, "dpis-diagnostic-com.example.app-20231201-010203-20231201-010204.zip")
                .apply { writeText("diagnostic package") }
            val unrelated = File(directory, "unrelated.zip").apply { writeText("unrelated") }
            val cache = DiagnosticPackageCache()

            val selection = cache.list(nested).single().selection
            assertFalse(cache.delete(directory, selection.copy(fileName = "nested/${zip.name}")))
            assertFalse(cache.delete(directory, selection.copy(fileName = "nested\\${zip.name}")))
            assertFalse(cache.delete(directory, selection.copy(fileName = unrelated.name)))
            assertTrue(zip.isFile)
            assertTrue(unrelated.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun explicitDeletionReportsFailureWithoutRemovingDirectoriesNamedLikeZipFiles() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val source = File(directory, "dpis-diagnostic-source-20231201-010203-20231201-010204.zip")
                .apply { assertTrue(mkdir()) }
            val zip = File(directory, "dpis-diagnostic-copy-20231201-010203-20231201-010204.zip")
                .apply { writeText("diagnostic package") }
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val copy = File(shared, zip.name).apply { assertTrue(mkdir()) }
            val cache = DiagnosticPackageCache()

            val selection = cache.list(directory).single().selection
            assertFalse(cache.delete(directory, selection.copy(fileName = source.name)))
            assertFalse(cache.delete(directory, selection))
            assertTrue(source.isDirectory)
            assertTrue(copy.isDirectory)
            assertEquals(zip, cache.find(directory, selection))
            assertTrue(copy.delete())
            assertTrue(cache.delete(directory, selection))
            assertFalse(zip.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun removesOnlyExpiredDiagnosticPackagesAndTheirSharedCopies() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val now = TimeUnit.DAYS.toMillis(10)
            val cutoff = now - TimeUnit.DAYS.toMillis(3)
            val expired = File(directory, "dpis-diagnostic-expired-20231201-010203-20231201-010204.zip").apply {
                writeText("expired")
                assertTrue(setLastModified(cutoff - TimeUnit.HOURS.toMillis(1)))
            }
            val atCutoff = File(directory, "dpis-diagnostic-valid-20231201-010203-20231201-010204.zip").apply {
                writeText("valid")
                assertTrue(setLastModified(cutoff))
            }
            val unrelated = File(directory, "unrelated.zip").apply {
                writeText("unrelated")
                assertTrue(setLastModified(expired.lastModified()))
            }
            val matchingDirectory = File(directory, "dpis-diagnostic-dir-20231201-010203-20231201-010204.zip").apply {
                assertTrue(mkdir())
                assertTrue(setLastModified(expired.lastModified()))
            }
            val shared = File(directory, "shared-feedback-diagnostics").apply { mkdir() }
            val expiredCopy = expired.copyTo(File(shared, expired.name))
            assertTrue(expiredCopy.setLastModified(expired.lastModified()))
            val currentCopy = atCutoff.copyTo(File(shared, atCutoff.name))

            assertEquals(1, DiagnosticPackageCache().deleteExpired(directory, retentionDays = 3, now = now))
            assertFalse(expired.exists())
            assertFalse(expiredCopy.exists())
            assertTrue(atCutoff.exists())
            assertTrue(currentCopy.exists())
            assertTrue(unrelated.exists())
            assertTrue(matchingDirectory.isDirectory)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aFreshReplacementDoesNotKeepThePreviousSharedArchiveAlive() {
        val directory = Files.createTempDirectory("dpis-expire-reused").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val result = ExportBuilderFixtures.result()
            val first = builder.buildPackage(result)
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val copy = checkNotNull(first.zipFile).copyTo(File(shared, first.fileName))
            assertTrue(copy.setLastModified(1_000L))
            first.deleteZipFile()
            val replacement = builder.buildPackage(result)
            assertEquals(first.fileName, replacement.fileName)

            assertEquals(1, DiagnosticPackageCache().deleteExpired(directory, retentionDays = 3))
            assertFalse(copy.exists())
            assertTrue(checkNotNull(replacement.zipFile).isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aRecentUnrelatedLegacyCopyDoesNotExtendRetentionOfAnExpiredOriginal() {
        val directory = Files.createTempDirectory("dpis-expire-legacy").toFile()
        try {
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val source = legacyPackage(directory, "new")
            val copy = legacyPackage(shared, "old")
            val cutoff = TimeUnit.DAYS.toMillis(7)
            assertTrue(source.setLastModified(cutoff - 1_000L))
            assertTrue(copy.setLastModified(cutoff))

            val cache = DiagnosticPackageCache()
            assertEquals(1, cache.deleteExpired(directory, retentionDays = 3, now = TimeUnit.DAYS.toMillis(10)))
            assertFalse(source.exists())
            assertTrue(copy.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun keepsAnExpiredPackageUntilItsRecentlySharedCopyAlsoExpires() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val now = TimeUnit.DAYS.toMillis(10)
            val retentionDays = 3
            val cutoff = now - TimeUnit.DAYS.toMillis(retentionDays.toLong())
            val packageZip = File(directory, "dpis-diagnostic-shared-20231201-010203-20231201-010204.zip")
            packageZip.writeText("diagnostic package")
            assertTrue(packageZip.setLastModified(cutoff - TimeUnit.HOURS.toMillis(1)))
            val shared = File(directory, "shared-feedback-diagnostics").apply { mkdir() }
            val copy = packageZip.copyTo(File(shared, packageZip.name))
            assertTrue(copy.setLastModified(cutoff))

            val cache = DiagnosticPackageCache()
            assertEquals(0, cache.deleteExpired(directory, retentionDays, now))
            assertTrue(packageZip.isFile)
            assertTrue(copy.isFile)

            assertEquals(1, cache.deleteExpired(directory, retentionDays, now + TimeUnit.HOURS.toMillis(1)))
            assertFalse(packageZip.exists())
            assertFalse(copy.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun orphanedSharedPackagesExpireByTheirOwnAgeUnlessRetentionIsForever() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val now = TimeUnit.DAYS.toMillis(10)
            val cutoff = now - TimeUnit.DAYS.toMillis(3)
            fun copy(name: String, modified: Long): File = File(shared, name).apply {
                writeText("shared")
                assertTrue(setLastModified(modified))
            }
            val old = copy("dpis-diagnostic-orphan-20231201-010203-20231201-010208-1.zip", cutoff - 1000)
            val fresh = copy("dpis-diagnostic-other-20231201-010203-20231201-010208.zip", cutoff)
            val unrelated = copy("unrelated.zip", cutoff - 1000)
            val folder = File(shared, "dpis-diagnostic-dir-20231201-010203-20231201-010208.zip")
            assertTrue(folder.mkdir())
            assertTrue(folder.setLastModified(cutoff - 1000))
            val cache = DiagnosticPackageCache()

            assertTrue(cache.list(directory).isEmpty())
            assertEquals(0, cache.deleteExpired(directory, DiagnosticPackageCache.FOREVER, now))
            assertTrue(old.isFile)
            assertEquals(1, cache.deleteExpired(directory, 3, now))
            assertFalse(old.exists())
            assertTrue(fresh.isFile)
            assertTrue(unrelated.isFile)
            assertTrue(folder.isDirectory)
            assertEquals(0, cache.deleteExpired(directory, 3, now))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun expiredSharedCopyIsRetainedWhileTheOriginalIsFresh() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val original = checkNotNull(builder.buildPackage(ExportBuilderFixtures.result()).zipFile)
            val copy = original.copyTo(File(shared, original.name))
            assertTrue(copy.setLastModified(1_000L))

            assertEquals(0, DiagnosticPackageCache().deleteExpired(directory, 3))
            assertTrue(original.isFile)
            assertTrue(copy.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun foreverKeepsOldDiagnosticPackagesAndTheirSharedCopies() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val expired = File(directory, "dpis-diagnostic-expired-20231201-010203-20231201-010204.zip").apply {
                writeText("expired")
                assertTrue(setLastModified(1_000L))
            }
            val shared = File(directory, "shared-feedback-diagnostics").apply { mkdir() }
            val copy = expired.copyTo(File(shared, expired.name))
            assertTrue(copy.setLastModified(expired.lastModified()))

            assertEquals(0, DiagnosticPackageCache().deleteExpired(directory, DiagnosticPackageCache.FOREVER))
            assertTrue(expired.exists())
            assertTrue(copy.exists())
        } finally {
            directory.deleteRecursively()
        }
    }
}
