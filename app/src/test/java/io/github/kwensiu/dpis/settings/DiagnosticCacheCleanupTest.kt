package io.github.kwensiu.dpis.settings

import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.DiagnosticSavePicker
import io.github.kwensiu.dpis.diagnostics.ExportBuilder
import io.github.kwensiu.dpis.diagnostics.ExportBuilderFixtures
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticCacheCleanupTest {
    @Test
    fun clearingBothLayoutsDoesNotReissueEitherPathToASameNamedArchive() {
        val directory = Files.createTempDirectory("dpis-clear-shares").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val cache = DiagnosticPackageCache()
            val first = builder.buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val flat = checkNotNull(first.zipFile).copyTo(File(shared, first.fileName))
            val copy = checkNotNull(cache.prepareSharedCopy(directory, first.selection))

            DiagnosticPackageCache.withFileOperations { SafeCacheCleaner.deleteChildren(directory) }
            assertFalse(shared.exists())
            val next = builder.buildPackage(ExportBuilderFixtures.result())
            assertEquals(first.fileName, next.fileName)
            val current = checkNotNull(cache.prepareSharedCopy(directory, next.selection))
            assertArrayEquals(checkNotNull(next.zipFile).readBytes(), current.readBytes())
            assertFalse(flat.exists())
            assertFalse(copy.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun clearAndRepublishWhilePickerIsOpenRejectsTheRestoredSaveBeforeOpeningItsDestination() {
        val directory = Files.createTempDirectory("dpis-clear-during-save").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val cache = DiagnosticPackageCache()
            val original = builder.buildPackage(ExportBuilderFixtures.result())
            val picker = DiagnosticSavePicker<DiagnosticPackageCache.Selection>(42) { true }
            picker.launch(original.selection)
            val pending = picker.pending?.savedState()
            val history = cache.list(directory).single().selection.savedState()
            DiagnosticPackageCache.withFileOperations { SafeCacheCleaner.deleteChildren(directory) }
            val replacement = builder.buildPackage(ExportBuilderFixtures.result(timelineEvents = listOf("new capture")))
            assertEquals(original.fileName, replacement.fileName)

            for (state in listOf(pending, history)) {
                val selection = checkNotNull(DiagnosticPackageCache.Selection.restore(state))
                val restored = DiagnosticSavePicker(42, selection) { error("must not relaunch") }
                val saved = CompletableFuture<Boolean>()
                var opened = false
                assertTrue(restored.handleResult(42) { selected ->
                    cache.save(directory, checkNotNull(selected), {
                        opened = true
                        ByteArrayOutputStream()
                    }) { saved.complete(it) }
                })
                assertFalse(saved.get(5, TimeUnit.SECONDS))
                assertFalse(opened)
            }

            val destination = ByteArrayOutputStream()
            val retried = CompletableFuture<Boolean>()
            cache.save(directory, cache.list(directory).single().selection, { destination }) { retried.complete(it) }
            assertTrue(retried.get(5, TimeUnit.SECONDS))
            assertArrayEquals(replacement.zipFile!!.readBytes(), destination.toByteArray())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun clearDuringPackagingRetainsTheTraceAndPublishesAReadableArchive() {
        val directory = Files.createTempDirectory("dpis-clear-during-export").toFile()
        try {
            val trace = DiagnosticPackageCache.traceDestination(directory).apply { writeText("trace data") }
            val previous = File(directory, ".dpis-capture-abandoned.tmp").apply { writeText("old") }
            val builder = ExportBuilderFixtures.cacheBuilder(directory) {
                DiagnosticPackageCache.withFileOperations { SafeCacheCleaner.deleteChildren(directory) }
                assertFalse(previous.exists())
                assertTrue(trace.isFile)
            }
            val result = ExportBuilderFixtures.result(perfettoTrace = trace)
            val published = builder.buildPackage(result)
            ZipFile(published.zipFile).use { zip ->
                val entry = zip.getEntry(ExportBuilder.PERFETTO_TRACE_ENTRY_NAME)
                assertEquals("trace data", zip.getInputStream(entry).bufferedReader().use { it.readText() })
            }
            assertFalse(trace.exists())
            assertEquals(published.zipFile, directory.listFiles()!!.single())
            SafeCacheCleaner.deleteChildren(directory)
            assertFalse(published.zipFile!!.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun explicitCleanupRemovesShareTemporaryFilesButPreservesUnknownShareContent() {
        val directory = Files.createTempDirectory("dpis-clear-share-temp").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val packageResult = builder.buildPackage(ExportBuilderFixtures.result())
            val cache = DiagnosticPackageCache()
            val copy = checkNotNull(cache.prepareSharedCopy(directory, packageResult.selection))
            val temporary = File(copy.parentFile, "diagnostic-share-abandoned.tmp").apply {
                writeText("partial share")
            }
            val unknown = File(copy.parentFile, "keep-for-unknown-owner.bin").apply {
                writeText("do not remove")
            }

            assertTrue(SafeCacheCleaner.deleteChildren(directory))
            assertFalse(packageResult.zipFile!!.exists())
            assertFalse(copy.exists())
            assertFalse(temporary.exists())
            assertTrue(unknown.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun explicitCleanupPreservesPackagesWhenTheShareKeyDirectoryIsNotAReadableDirectory() {
        val directory = Files.createTempDirectory("dpis-clear-share-invalid").toFile()
        try {
            val result = ExportBuilderFixtures.cacheBuilder(directory).buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val layout = File(shared, "v2").apply { mkdir() }
            File(layout, "id-${result.selection.version}").writeText("unknown owner")

            val otherCache = File(directory, "ordinary-cache").apply { writeText("discard") }
            assertFalse(SafeCacheCleaner.deleteChildren(directory))
            assertFalse(otherCache.exists())
            assertTrue(result.zipFile!!.isFile)
            assertTrue(File(layout, "id-${result.selection.version}").isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun expiredPackagesCanBeProcessedWhenTheShareRootIsAFile() {
        val directory = Files.createTempDirectory("dpis-expired-share-file").toFile()
        try {
            val result = ExportBuilderFixtures.cacheBuilder(directory).buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME)
            shared.writeText("unrelated cache content")
            assertTrue(shared.isFile)
            val now = TimeUnit.DAYS.toMillis(10)
            val source = checkNotNull(result.zipFile)
            assertTrue(source.setLastModified(now - TimeUnit.DAYS.toMillis(4)))

            assertEquals(1, DiagnosticPackageCache().deleteExpired(directory, 3, now))
            assertFalse(source.exists())
            assertTrue(shared.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun blockedV2LayoutDoesNotPreventExpiryOfAnOlderFlatCopy() {
        val directory = Files.createTempDirectory("dpis-expiry-flat").toFile()
        try {
            val result = ExportBuilderFixtures.cacheBuilder(directory).buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val layout = File(shared, "v2").apply { writeText("unknown owner") }
            val flat = checkNotNull(result.zipFile).copyTo(File(shared, result.fileName))
            result.deleteZipFile()
            assertTrue(flat.setLastModified(1_000L))

            assertEquals(1, DiagnosticPackageCache().deleteExpired(directory, 3))
            assertFalse(flat.exists())
            assertEquals("unknown owner", layout.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun expiryOnlyReclaimsTemporaryFilesInRecognizedShareDirectories() {
        val directory = Files.createTempDirectory("dpis-share-temp-expiry").toFile()
        try {
            val cache = DiagnosticPackageCache()
            val result = ExportBuilderFixtures.cacheBuilder(directory).buildPackage(ExportBuilderFixtures.result())
            val copy = checkNotNull(cache.prepareSharedCopy(directory, result.selection))
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME)
            val key = checkNotNull(copy.parentFile)
            fun temporary(parent: File) = File(parent, "diagnostic-share-abandoned.tmp").apply {
                writeText("partial")
                assertTrue(setLastModified(1_000L))
            }
            val abandoned = listOf(temporary(shared), temporary(key))
            val unowned = listOf(
                temporary(directory),
                temporary(File(shared, "v2/id-invalid").apply { mkdir() }),
                temporary(File(key, "nested").apply { mkdir() }),
            )

            assertEquals(0, cache.deleteExpired(directory, DiagnosticPackageCache.FOREVER))
            assertTrue(abandoned.all { it.isFile })
            assertEquals(0, cache.deleteExpired(directory, 3))
            assertTrue(abandoned.none { it.exists() })
            assertTrue(unowned.all { it.isFile })
            assertTrue(copy.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun blockedShareKeyProtectsOnlyItsArchiveWhenTheFilenameIsReused() {
        val directory = Files.createTempDirectory("dpis-expiry-blocked-key").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val first = builder.buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val flat = checkNotNull(first.zipFile).copyTo(File(shared, first.fileName))
            val layout = File(shared, "v2").apply { mkdir() }
            val blocked = File(layout, "id-${first.selection.version}").apply { writeText("unknown owner") }
            first.deleteZipFile()
            val replacement = builder.buildPackage(ExportBuilderFixtures.result())
            val source = checkNotNull(replacement.zipFile)
            assertEquals(flat.name, source.name)
            assertTrue(flat.setLastModified(1_000L))
            assertTrue(source.setLastModified(1_000L))

            assertEquals(1, DiagnosticPackageCache().deleteExpired(directory, 3))
            assertFalse(source.exists())
            assertTrue(flat.isFile)
            assertEquals("unknown owner", blocked.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun explicitCleanupReportsProtectedInProgressFilesAsIncomplete() {
        val directory = Files.createTempDirectory("dpis-clear-working").toFile()
        try {
            val trace = DiagnosticPackageCache.traceDestination(directory).apply { writeText("recording") }
            val archive = DiagnosticPackageCache.newArchive(directory).apply { writeText("writing") }

            assertFalse(SafeCacheCleaner.deleteChildren(directory))
            assertEquals("recording", trace.readText())
            assertEquals("writing", archive.readText())
        } finally {
            directory.deleteRecursively()
        }
    }
}
