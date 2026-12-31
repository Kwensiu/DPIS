package io.github.kwensiu.dpis.diagnostics

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class DiagnosticPackageCache {
    data class Entry(
        val file: File,
        val packageName: String,
        val lastModified: Long,
        val sizeBytes: Long,
        val recordingDate: Long?,
        val durationSeconds: Long?,
    )

    fun list(cacheDirectory: File): List<Entry> {
        val files = cacheDirectory.listFiles() ?: return emptyList()
        return files.mapNotNull(::readEntry).sortedByDescending { it.lastModified }
    }

    internal fun find(cacheDirectory: File, fileName: String): Entry? {
        if ('/' in fileName || '\\' in fileName) return null
        return readEntry(File(cacheDirectory, fileName))
    }

    private fun readEntry(file: File): Entry? {
        val match = FILE_NAME.matchEntire(file.name) ?: return null
        if (!file.isFile) return null
        val (recordingDate, durationSeconds) = parseRecordingMetadata(match)
        return Entry(
            file = file,
            packageName = match.groupValues[1],
            lastModified = file.lastModified(),
            sizeBytes = file.length(),
            recordingDate = recordingDate,
            durationSeconds = durationSeconds,
        )
    }

    private fun parseRecordingMetadata(match: MatchResult): Pair<Long?, Long?> {
        val formatter = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply {
            isLenient = false
        }
        val startedAt = runCatching { formatter.parse(match.groupValues[2])?.time }.getOrNull()
        val finishedAt = runCatching { formatter.parse(match.groupValues[3])?.time }.getOrNull()
        val durationSeconds = if (startedAt != null && finishedAt != null && finishedAt >= startedAt) {
            (finishedAt - startedAt) / 1_000L
        } else {
            null
        }
        return startedAt to durationSeconds
    }

    internal fun delete(cacheDirectory: File, fileName: String): Boolean {
        if ('/' in fileName || '\\' in fileName || !FILE_NAME.matches(fileName)) return false
        return withFileOperations {
            val sourceDeleted = deleteZip(File(cacheDirectory, fileName))
            val sharedDirectory = File(cacheDirectory, SHARED_DIRECTORY_NAME)
            val sharedPath = sharedDirectory.toPath()
            val sharedDeleted = if (Files.isDirectory(sharedPath, NOFOLLOW_LINKS)) {
                deleteZip(File(sharedDirectory, fileName))
            } else {
                Files.notExists(sharedPath, NOFOLLOW_LINKS)
            }
            sourceDeleted && sharedDeleted
        }
    }

    private fun deleteZip(file: File): Boolean {
        val path = file.toPath()
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return Files.notExists(path, NOFOLLOW_LINKS)
        return try {
            Files.deleteIfExists(path)
            true
        } catch (_: IOException) {
            false
        }
    }

    fun deleteExpired(cacheDirectory: File, retentionDays: Int, now: Long = System.currentTimeMillis()): Int {
        if (retentionDays <= 0) return 0
        return withFileOperations {
            val files = cacheDirectory.listFiles { _, name -> FILE_NAME.matches(name) }
                ?: return@withFileOperations 0
            val cutoff = now - retentionDays * 24L * 60L * 60L * 1000L
            val sharedDirectory = File(cacheDirectory, SHARED_DIRECTORY_NAME)
            var deleted = 0
            for (file in files) {
                if (!file.isFile || file.lastModified() >= cutoff) continue
                val shared = File(sharedDirectory, file.name)
                if (shared.exists()) {
                    if (!shared.isFile || shared.lastModified() >= cutoff || !shared.delete()) continue
                }
                if (file.delete()) deleted++
            }
            deleted
        }
    }

    companion object {
        const val FOREVER = 0
        const val DEFAULT_RETENTION_DAYS = 7
        internal const val SHARED_DIRECTORY_NAME = "shared-feedback-diagnostics"
        internal val fileOperationsExecutor: ExecutorService = Executors.newSingleThreadExecutor()
        private val fileOperations = Any()

        internal fun <T> withFileOperations(block: () -> T): T =
            synchronized(fileOperations, block)
        private val FILE_NAME = Regex(
            "^dpis-diagnostic-(.+)-(\\d{8}-\\d{6})-(\\d{8}-\\d{6})(?:-\\d+)?\\.zip$",
        )
    }
}
