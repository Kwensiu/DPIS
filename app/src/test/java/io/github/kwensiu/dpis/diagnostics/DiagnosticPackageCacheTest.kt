package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

class DiagnosticPackageCacheTest {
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
    fun restoredSaveFilenameResolvesOnlyAnExistingDiagnosticZip() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val zip = File(directory, "dpis-diagnostic-com.example.app-20231201-010203-20231201-010204.zip")
            zip.writeText("diagnostic package")
            val cache = DiagnosticPackageCache()

            assertEquals(zip, cache.find(directory, zip.name)?.file)
            assertEquals(null, cache.find(directory, "other/${zip.name}"))
            assertEquals(null, cache.find(directory, "other\\${zip.name}"))
            assertTrue(zip.delete())
            assertEquals(null, cache.find(directory, zip.name))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun explicitlyDeletesOnlyTheNamedPackageAndItsSharedCopy() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val zip = File(directory, "dpis-diagnostic-com.example.app-20231201-010203-20231201-010204.zip")
                .apply { writeText("diagnostic package") }
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val copy = zip.copyTo(File(shared, zip.name))
            val other = File(directory, "dpis-diagnostic-other-20231201-010203-20231201-010204.zip")
                .apply { writeText("other package") }
            val otherCopy = other.copyTo(File(shared, other.name))
            val cache = DiagnosticPackageCache()

            assertTrue(cache.delete(directory, zip.name))
            assertFalse(zip.exists())
            assertFalse(copy.exists())
            assertTrue(other.isFile)
            assertTrue(otherCopy.isFile)

            val remainingCopy = File(shared, zip.name).apply { writeText("remaining copy") }
            assertTrue(cache.delete(directory, zip.name))
            assertFalse(remainingCopy.exists())
            assertTrue(cache.delete(directory, zip.name))
        } finally {
            directory.deleteRecursively()
        }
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

            assertFalse(cache.delete(directory, "nested/${zip.name}"))
            assertFalse(cache.delete(directory, "nested\\${zip.name}"))
            assertFalse(cache.delete(directory, unrelated.name))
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

            assertFalse(cache.delete(directory, source.name))
            assertFalse(cache.delete(directory, zip.name))
            assertTrue(source.isDirectory)
            assertTrue(copy.isDirectory)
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
