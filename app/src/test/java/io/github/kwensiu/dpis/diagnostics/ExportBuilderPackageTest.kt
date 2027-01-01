package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.time.Instant
import java.util.TimeZone
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ExportBuilderPackageTest {
    @Test
    fun historyOrdersRecordingsAndShowsElapsedSecondsAcrossTheRepeatedDaylightSavingHour() {
        val builder = ExportBuilderFixtures.builder()
        val base = ExportBuilderFixtures.result()
        val directory = Files.createTempDirectory("dpis-export-fallback").toFile()
        val originalZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val startedAt = Instant.parse("2024-11-03T05:59:55Z").toEpochMilli()
            val finishedAt = Instant.parse("2024-11-03T06:00:05Z").toEpochMilli()
            val result = Coordinator.Result(
                base.request, startedAt, finishedAt, finishedAt - startedAt, true, base.rootAccess,
                true, base.summary, emptyList(),
            )
            val file = File(directory, builder.buildFileName(result))
            assertTrue(file.name.endsWith("-20241103-015955-20241103-010005.zip"))
            file.writeBytes(builder.buildZip(result))

            val laterStart = Instant.parse("2024-11-03T06:05:00Z").toEpochMilli()
            val later = Coordinator.Result(
                base.request, laterStart, laterStart + 5_000, 5_000L, true, base.rootAccess,
                true, base.summary, emptyList(),
            )
            val laterFile = File(directory, builder.buildFileName(later))
            laterFile.writeBytes(builder.buildZip(later))

            val group = groupDiagnosticPackages(DiagnosticPackageCache().list(directory)).single()
            val history = group.recordingsByDay(TimeZone.getDefault().toZoneId()).values.single()
            assertEquals(listOf(laterFile, file), history.map { it.file })
            assertEquals(listOf(laterStart, startedAt), history.map { it.recordingDate })
            assertEquals(listOf(5L, 10L), history.map { it.durationSeconds })
        } finally {
            TimeZone.setDefault(originalZone)
            directory.deleteRecursively()
        }
    }

    @Test
    fun publisherPreservesExistingPackagesAndRetriesNameCollisions() {
        val directory = Files.createTempDirectory("dpis-export-no-clobber").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val result = ExportBuilderFixtures.result()
            val base = File(directory, builder.buildFileName(result)).apply { writeText("base") }
            val firstSuffix = File(
                directory,
                "${base.name.removeSuffix(".zip")}-1.zip",
            ).apply { writeText("suffix one") }

            val published = builder.buildPackage(result)

            assertEquals("${base.name.removeSuffix(".zip")}-2.zip", published.fileName)
            val cache = DiagnosticPackageCache()
            val selected = cache.list(directory).single { it.file == published.zipFile }.selection
            assertEquals(published.zipFile, cache.find(directory, selected))
            assertEquals(published.zipFile, cache.find(directory, published.selection))
            assertEquals("base", base.readText())
            assertEquals("suffix one", firstSuffix.readText())
            published.zipFile?.let { file ->
                ZipFile(file).use { assertTrue(it.getEntry("diagnostic.txt") != null) }
            }
            published.deleteZipFile()
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aReusedNameDoesNotLetAnOldResultReadOrDeleteTheNewPackage() {
        val directory = Files.createTempDirectory("dpis-export-reuse").toFile()
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val cache = DiagnosticPackageCache()
            val result = ExportBuilderFixtures.result()
            val original = builder.buildPackage(result)
            val history = cache.list(directory).single()
            assertTrue(cache.delete(directory, history.selection))

            val replacement = builder.buildPackage(result)
            val file = checkNotNull(replacement.zipFile)
            assertEquals(history.file, file)
            assertEquals(history.sizeBytes, file.length())
            assertTrue(file.setLastModified(history.lastModified))
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val copy = file.copyTo(File(shared, file.name))

            assertNull(cache.find(directory, original.selection))
            assertFalse(cache.delete(directory, history.selection))
            original.deleteZipFile()
            assertEquals(file, cache.find(directory, replacement.selection))
            assertTrue(copy.isFile)

            assertTrue(file.delete())
            assertFalse(cache.delete(directory, history.selection))
            assertTrue(copy.isFile)
            assertTrue(cache.delete(directory, replacement.selection))
            assertFalse(copy.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun cachePublishesOnlyAfterArchiveCloses() {
        val directory = Files.createTempDirectory("dpis-export-cache").toFile()
        val builder = ExportBuilderFixtures.cacheBuilder(directory) {
            assertTrue(DiagnosticPackageCache().list(directory).isEmpty())
        }

        val diagnosticPackage = builder.buildPackage(ExportBuilderFixtures.result())
        val entries = DiagnosticPackageCache().list(directory)
        assertEquals(1, entries.size)
        assertEquals(diagnosticPackage.zipFile, entries.single().file)
        diagnosticPackage.zipFile?.let { file ->
            ZipFile(file).use { assertTrue(it.getEntry("diagnostic.txt") != null) }
        }
        diagnosticPackage.deleteZipFile()
        directory.deleteRecursively()
    }

    @Test
    fun failureBeforeOpeningTheZipReleasesOnlyTheTraceForThisExport() {
        val directory = Files.createTempDirectory("dpis-export-no-directory").toFile()
        try {
            val trace = DiagnosticPackageCache.traceDestination(directory).apply { writeText("finished") }
            val recording = DiagnosticPackageCache.traceDestination(directory).apply { writeText("recording") }
            val blockedCache = File(directory, "cache").apply { writeText("occupied") }
            val builder = ExportBuilderFixtures.cacheBuilder(blockedCache)

            assertThrows(IOException::class.java) {
                builder.buildPackage(ExportBuilderFixtures.result(perfettoTrace = trace))
            }

            assertFalse(trace.exists())
            assertEquals("recording", recording.readText())
            assertEquals("occupied", blockedCache.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun failedArchiveBuildRemovesUnpublishedTemporaryFile() {
        val directory = Files.createTempDirectory("dpis-export-cache-failure").toFile()
        val builder = ExportBuilderFixtures.cacheBuilder(directory)

        Thread.currentThread().interrupt()
        try {
            builder.buildPackage(ExportBuilderFixtures.result())
            fail("Interrupted packaging should fail")
        } catch (_: IOException) {
            // Expected cancellation path.
        } finally {
            Thread.interrupted()
        }
        assertTrue(directory.listFiles().isNullOrEmpty())
        directory.deleteRecursively()
    }
    @Test
    fun zipContainsTheDistinctDiagnosticLogEntries() {
        val appLog = DpisLogEntry(
            ExportBuilderFixtures.sessionStart + 100L,
            "11-14 22:13:20",
            "I",
            "DPIS",
            "io.github.kwensiu.dpis",
            "io.github.kwensiu.dpis",
            "DPIS",
            "dpis app line",
            false,
        )
        val rawLog = "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                "(com.example.app)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                "DPIS DPIS_DIAG_HOTPATH route=font stage=begin routeName=text_appearance " +
                "package=com.example.app detail=view=android.widget.TextView,percent=120"

        val entries = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder(listOf(appLog), rawLog)
                .buildZip(ExportBuilderFixtures.result()),
        )

        assertEquals(
            setOf(
                "diagnostic.txt",
                "timeline.tsv",
                "module-effects.tsv",
                "dpis-log.txt",
                "lsposed-log.txt"
            ),
            entries.keys,
        )
        assertTrue(entries.getValue("diagnostic.txt").contains("[manifest]"))
        assertTrue(entries.getValue("diagnostic.txt").contains("[runtime-timeline]"))
        assertTrue(entries.getValue("dpis-log.txt").contains("dpis app line"))
        assertTrue(entries.getValue("lsposed-log.txt").contains("DPIS DPIS_DIAG_HOTPATH"))
        assertTrue(entries.getValue("timeline.tsv").contains("text_appearance"))
    }

    @Test
    fun perfettoBytesBecomeAnAdditionalBinaryEntry() {
        val result = ExportBuilderFixtures.result()
        val resultWithTrace = Coordinator.Result(
            result.request,
            result.startedAtMillis,
            result.finishedAtMillis,
            result.durationMs,
            result.targetLaunchStarted,
            result.rootAccess,
            result.systemHooksEnabled,
            result.summary,
            result.timelineEvents,
            result.performanceSnapshot,
            true,
            3L,
            false,
            "",
            "abc".toByteArray(StandardCharsets.UTF_8),
        )

        val packageResult = ExportBuilderFixtures.builder().buildPackage(resultWithTrace)

        assertTrue(packageResult.entries.any { it.name == ExportBuilder.PERFETTO_TRACE_ENTRY_NAME })
        assertTrue(packageResult.zipFile?.isFile == true)
        assertTrue(packageResult.zipSizeBytes > 0L)
        packageResult.deleteZipFile()
    }

    @Test
    fun packagesA230MiBTraceFromFileWithoutKeepingTraceBytes() {
        val traceFile = File.createTempFile("dpis-large-trace", ".pftrace")
        RandomAccessFile(traceFile, "rw").use { it.setLength(230L * 1024L * 1024L) }
        val base = ExportBuilderFixtures.result()
        val result = Coordinator.Result(
            base.request,
            base.startedAtMillis,
            base.finishedAtMillis,
            base.durationMs,
            base.targetLaunchStarted,
            base.rootAccess,
            base.systemHooksEnabled,
            base.summary,
            base.timelineEvents,
            base.performanceSnapshot,
            true,
            traceFile.length(),
            false,
            "trace exported with diagnostic package",
            ByteArray(0),
            traceFile.absolutePath,
        )

        val packageResult = ExportBuilderFixtures.builder().buildPackage(result)

        assertTrue(packageResult.entries.any { it.name == ExportBuilder.PERFETTO_TRACE_ENTRY_NAME })
        assertTrue(packageResult.zipSizeBytes > 0L)
        assertFalse(traceFile.exists())
        packageResult.deleteZipFile()
    }

    @Test
    fun traceFromFileIsStoredSoPackagingDoesNotReflateHundredsOfMegabytes() {
        val traceBytes = "perfetto-payload".repeat(1_000).toByteArray(StandardCharsets.UTF_8)
        val traceFile = File.createTempFile("dpis-stored-trace", ".pftrace")
        traceFile.writeBytes(traceBytes)
        try {
            val base = ExportBuilderFixtures.result()
            val result = Coordinator.Result(
                base.request,
                base.startedAtMillis,
                base.finishedAtMillis,
                base.durationMs,
                base.targetLaunchStarted,
                base.rootAccess,
                base.systemHooksEnabled,
                base.summary,
                base.timelineEvents,
                base.performanceSnapshot,
                true,
                traceFile.length(),
                false,
                "trace exported with diagnostic package",
                ByteArray(0),
                traceFile.absolutePath,
            )

            val packageResult = ExportBuilderFixtures.builder().buildPackage(result)
            try {
                val traceEntry = ZipFile(packageResult.zipFile).use { zip ->
                    zip.getEntry(ExportBuilder.PERFETTO_TRACE_ENTRY_NAME)
                }

                assertEquals(ZipEntry.STORED, traceEntry.method)
                assertEquals(traceBytes.size.toLong(), traceEntry.size)
                assertEquals(traceBytes.size.toLong(), traceEntry.compressedSize)
                assertEquals(expectedCrc32(traceBytes), traceEntry.crc)
            } finally {
                packageResult.deleteZipFile()
            }
        } finally {
            traceFile.delete()
        }
    }

    private fun expectedCrc32(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

    @Test
    fun emptyLogEntriesUseExplicitPlaceholders() {
        val entries = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(ExportBuilderFixtures.result()),
        )

        assertTrue(entries.getValue("dpis-log.txt").contains("No DPIS app log entries available."))
        assertTrue(
            entries.getValue("lsposed-log.txt")
                .contains("LSPosed filtered log unavailable or empty")
        )
    }

    @Test
    fun fileNameUsesZipExtensionAndTargetIdentity() {
        val fileName = ExportBuilderFixtures.builder().buildFileName(ExportBuilderFixtures.result())

        assertTrue(fileName.startsWith("dpis-diagnostic-com.example.app-"))
        assertTrue(fileName.matches(Regex("dpis-diagnostic-com\\.example\\.app-\\d{8}-\\d{6}-\\d{8}-\\d{6}\\.zip")))
        assertTrue(fileName.endsWith(".zip"))
    }

    @Test
    fun diagnosticPackageExposesTheZipMimeType() {
        assertEquals("application/zip", ExportBuilder.MIME_TYPE)
    }

    @Test
    fun dpisLogsPreferEntriesInsideTheDiagnosticWindow() {
        val logs = listOf(
            ExportBuilderFixtures.appLog(
                "window line",
                ExportBuilderFixtures.sessionStart + 5_000L
            ),
            ExportBuilderFixtures.appLog("stale line", ExportBuilderFixtures.sessionEnd + 60_000L),
        )
        val entries = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder(logs).buildZip(ExportBuilderFixtures.result()),
        )
        val dpisLog = entries.getValue("dpis-log.txt")

        assertTrue(dpisLog.contains("scope: diagnostic-window"))
        assertTrue(dpisLog.contains("window line"))
        assertFalse(dpisLog.contains("stale line"))
    }

    @Test
    fun dpisLogsUseRecentFallbackWhenTheWindowIsEmpty() {
        val logs = (0 until 105).map { index ->
            ExportBuilderFixtures.appLog(
                "entry-${index.toString().padStart(3, '0')}",
                ExportBuilderFixtures.sessionEnd + 30_000L + index
            )
        }
        val dpisLog = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder(logs).buildZip(ExportBuilderFixtures.result()),
        ).getValue("dpis-log.txt")

        assertTrue(dpisLog.contains("scope: recent-fallback"))
        assertTrue(dpisLog.contains("limit: 100"))
        assertFalse(dpisLog.contains("entry-000"))
        assertTrue(dpisLog.contains("entry-104"))
    }
}
