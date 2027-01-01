package io.github.kwensiu.dpis.diagnostics

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class DiagnosticPackageCache {
    internal data class Selection(val fileName: String, val version: String) {
        fun savedState() = arrayOf(fileName, version)

        fun matches(file: File): Boolean =
            file.name == fileName && Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) &&
                readArchive(file, readMetadata = false).selectionVersion(file) == version

        companion object {
            fun restore(state: Array<String>?): Selection? {
                if (state == null || state.size != 2 || state[1].isBlank()) return null
                return Selection(state[0], state[1])
            }
        }
    }

    data class Entry(
        val file: File,
        val packageName: String,
        val lastModified: Long,
        val sizeBytes: Long,
        val recordingDate: Long?,
        val durationSeconds: Long?,
        internal val version: String,
    ) {
        internal val selection get() = Selection(file.name, version)
    }

    fun list(cacheDirectory: File): List<Entry> {
        val files = cacheDirectory.listFiles() ?: throw IOException("Cannot list diagnostic cache")
        return files.mapNotNull(::readEntry).sortedByDescending { it.lastModified }
    }

    internal fun find(cacheDirectory: File, selection: Selection): File? {
        if (!isDiagnosticFileName(selection.fileName)) return null
        val file = File(cacheDirectory, selection.fileName)
        return file.takeIf { selection.matches(it) && it.length() > 0L }
    }

    internal fun save(
        cacheDirectory: File,
        selection: Selection,
        openDestination: () -> OutputStream?,
        onComplete: (Boolean) -> Unit,
    ) {
        // Resolve and copy in one queue slot, before any later clear or delete.
        fileOperationsExecutor.execute {
            val saved = try {
                withFileOperations {
                    val source = find(cacheDirectory, selection) ?: return@withFileOperations false
                    source.inputStream().use { input ->
                        val output = openDestination() ?: return@withFileOperations false
                        output.use { input.copyTo(it) }
                    }
                    true
                }
            } catch (failure: IOException) {
                DpisLog.e("diagnostic cache save failed", failure)
                false
            } catch (failure: RuntimeException) {
                DpisLog.e("diagnostic cache save failed", failure)
                false
            }
            onComplete(saved)
        }
    }

    private fun readEntry(file: File): Entry? {
        val match = FILE_NAME.matchEntire(file.name) ?: return null
        if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) return null
        val archive = readArchive(file)
        val (recordingDate, durationSeconds) = parseRecordingMetadata(match, archive.manifest)
        return Entry(
            file = file,
            packageName = match.groupValues[1],
            lastModified = file.lastModified(),
            sizeBytes = file.length(),
            recordingDate = recordingDate,
            durationSeconds = durationSeconds,
            version = archive.selectionVersion(file) ?: return null,
        )
    }

    private fun parseRecordingMetadata(match: MatchResult, manifest: String?): Pair<Long?, Long?> {
        fun manifestMillis(field: Regex) = manifest?.let { field.find(it)?.groupValues?.get(1)?.toLongOrNull() }
        val manifestStart = manifestMillis(MANIFEST_START)
        val duration = manifestMillis(MANIFEST_DURATION)?.div(1_000L)
        if (manifestStart != null && duration != null) return manifestStart to duration

        // Legacy filenames have no offset. Use both filename times together for the duration fallback.
        val formatter = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply {
            isLenient = false
        }
        fun parseTime(value: String): Long? = try {
            formatter.parse(value)?.time
        } catch (_: ParseException) {
            null
        }
        val fileStart = parseTime(match.groupValues[2])
        val recordingDate = manifestStart ?: fileStart
        if (duration != null) return recordingDate to duration
        val fileEnd = parseTime(match.groupValues[3])
        val durationSeconds = if (fileStart != null && fileEnd != null && fileEnd >= fileStart) {
            (fileEnd - fileStart) / 1_000L
        } else {
            null
        }
        return recordingDate to durationSeconds
    }

    internal fun prepareSharedCopy(cacheDirectory: File, selection: Selection): File? = withFileOperations {
        if (!Files.isDirectory(cacheDirectory.toPath(), NOFOLLOW_LINKS)) return@withFileOperations null
        val source = find(cacheDirectory, selection) ?: return@withFileOperations null
        val key = archiveKey(source, selection.version)
        val shared = ensureDirectory(cacheDirectory, SHARED_DIRECTORY_NAME)
        val layout = ensureDirectory(shared, SHARE_LAYOUT)
        val directory = ensureDirectory(layout, key)
        val copy = File(directory, source.name)
        if (!Files.notExists(copy.toPath(), NOFOLLOW_LINKS)) {
            // A granted URI can outlive the chooser. Never replace its contents.
            if (!Files.isRegularFile(copy.toPath(), NOFOLLOW_LINKS) ||
                copy.length() != source.length() || archiveKey(copy) != key
            ) return@withFileOperations null
            return@withFileOperations copy.takeIf { it.setLastModified(System.currentTimeMillis()) }
        }
        val temporary = File.createTempFile(SHARE_TEMP_PREFIX, SHARE_TEMP_SUFFIX, directory)
        try {
            source.inputStream().use { input ->
                temporary.outputStream().use { input.copyTo(it) }
            }
            Files.move(temporary.toPath(), copy.toPath())
            copy
        } finally {
            temporary.delete()
        }
    }

    private fun ensureDirectory(parent: File, name: String): File {
        val directory = File(parent, name)
        if (!directory.mkdir() && !Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS)) {
            throw IOException("Diagnostic share directory is unavailable")
        }
        return directory
    }

    private fun archiveKey(file: File, version: String? = readArchive(file, readMetadata = false).version): String =
        when {
            version != null && ARCHIVE_ID.matches(version) -> "id-$version"
            version != null && CONTENT_KEY.matches(version) -> version
            else -> contentKey(file)
        }

    internal fun delete(
        cacheDirectory: File,
        selection: Selection,
        deleteCopy: (File) -> Boolean = ::deleteZip,
    ): Boolean {
        if (!isDiagnosticFileName(selection.fileName)) return false
        return withFileOperations {
            if (!Files.isDirectory(cacheDirectory.toPath(), NOFOLLOW_LINKS)) {
                return@withFileOperations Files.notExists(cacheDirectory.toPath(), NOFOLLOW_LINKS)
            }
            val source = File(cacheDirectory, selection.fileName)
            val missing = Files.notExists(source.toPath(), NOFOLLOW_LINKS)
            if (!missing && !selection.matches(source)) return@withFileOperations false
            try {
                val directories = shareDirectories(cacheDirectory)
                val candidates = directories.map { File(it, source.name) }
                    .filterNot { Files.notExists(it.toPath(), NOFOLLOW_LINKS) }
                if (candidates.isEmpty()) return@withFileOperations deleteZip(source)

                // Resolve every match before deleting anything. A legacy orphan has no provable owner.
                if (missing && !ARCHIVE_ID.matches(selection.version)) return@withFileOperations false
                val regular = candidates.filter { Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }
                val copies = if (ARCHIVE_ID.matches(selection.version)) {
                    regular.filter { readArchive(it, readMetadata = false).version == selection.version }
                } else {
                    val key by lazy { archiveKey(source, selection.version) }
                    regular.filter { it.length() == source.length() && archiveKey(it) == key }
                }
                if (missing && copies.isEmpty()) return@withFileOperations false
                var copiesDeleted = regular.size == candidates.size
                for (copy in copies) {
                    if (!deleteCopy(copy)) copiesDeleted = false
                }
                removeEmptyDirectories(cacheDirectory, copies.mapNotNull { it.parentFile })
                // Keep the entry listed and the original available to verify legacy copies on retry.
                copiesDeleted && deleteZip(source)
            } catch (failure: IOException) {
                DpisLog.e("diagnostic cache copy comparison failed", failure)
                false
            }
        }
    }

    /**
     * Removes diagnostic cache files whose ownership and location are known.
     * Unknown entries inside the share tree are deliberately left in place.
     */
    fun clearOwnedFiles(cacheDirectory: File): Boolean = withFileOperations {
        val cachePath = cacheDirectory.toPath()
        if (Files.notExists(cachePath, NOFOLLOW_LINKS)) return@withFileOperations true
        if (!Files.isDirectory(cachePath, NOFOLLOW_LINKS)) return@withFileOperations false
        val shared = File(cacheDirectory, SHARED_DIRECTORY_NAME)
        if (!validateOwnedShareTree(shared)) return@withFileOperations false
        val children = cacheDirectory.listFiles() ?: return@withFileOperations false
        var success = true
        for (child in children) {
            when {
                isWorkingFile(child) -> success = false
                isDiagnosticFileName(child.name) -> {
                    if (Files.isRegularFile(child.toPath(), NOFOLLOW_LINKS)) {
                        if (!deleteZip(child)) success = false
                    } else {
                        // A matching directory or link is not a package we can own safely.
                        success = false
                    }
                }
                child.name == SHARED_DIRECTORY_NAME -> {
                    if (!clearOwnedShareFiles(child)) success = false
                }
            }
        }
        success
    }

    // Only the original flat directory and immediate, well-formed v2 archive directories are owned.
    private fun shareDirectories(cacheDirectory: File): List<File> {
        val shared = File(cacheDirectory, SHARED_DIRECTORY_NAME)
        if (Files.notExists(shared.toPath(), NOFOLLOW_LINKS)) return emptyList()
        if (!Files.isDirectory(shared.toPath(), NOFOLLOW_LINKS)) throw IOException("Invalid share directory")
        val layout = File(shared, SHARE_LAYOUT)
        if (Files.notExists(layout.toPath(), NOFOLLOW_LINKS)) return listOf(shared)
        if (!Files.isDirectory(layout.toPath(), NOFOLLOW_LINKS)) throw IOException("Invalid share layout")
        val children = layout.listFiles() ?: throw IOException("Cannot list diagnostic shares")
        return listOf(shared) + children.filter {
            SHARE_KEY.matches(it.name) && Files.isDirectory(it.toPath(), NOFOLLOW_LINKS)
        }
    }

    private fun removeEmptyDirectories(cacheDirectory: File, directories: List<File>) {
        if (directories.isEmpty()) return
        val shared = File(cacheDirectory, SHARED_DIRECTORY_NAME)
        for (directory in directories) {
            if (directory != shared) directory.delete()
        }
        // File.delete on a directory only succeeds if it is empty.
        val layout = File(shared, SHARE_LAYOUT)
        if (Files.isDirectory(layout.toPath(), NOFOLLOW_LINKS)) layout.delete()
        shared.delete()
    }

    private fun clearOwnedShareFiles(shared: File): Boolean {
        val sharedPath = shared.toPath()
        if (Files.notExists(sharedPath, NOFOLLOW_LINKS)) return true
        if (!Files.isDirectory(sharedPath, NOFOLLOW_LINKS)) return false
        val children = shared.listFiles() ?: return false
        var success = true
        for (child in children) {
            when {
                isDiagnosticFileName(child.name) || isShareTemporaryFile(child.name) -> {
                    if (Files.isRegularFile(child.toPath(), NOFOLLOW_LINKS)) {
                        if (!deleteZip(child)) success = false
                    } else {
                        success = false
                    }
                }
                child.name == SHARE_LAYOUT -> {
                    if (!clearOwnedV2ShareFiles(child)) success = false
                }
            }
        }
        return removeIfEmpty(shared) && success
    }

    private fun removeIfEmpty(directory: File): Boolean {
        // Unrecognized entries must stay. Only a failed listing or empty-directory removal is a failure.
        val remaining = directory.list() ?: return false
        return remaining.isNotEmpty() || directory.delete()
    }

    private fun validateOwnedShareTree(shared: File): Boolean {
        val sharedPath = shared.toPath()
        if (Files.notExists(sharedPath, NOFOLLOW_LINKS)) return true
        if (!Files.isDirectory(sharedPath, NOFOLLOW_LINKS)) return false
        val children = shared.listFiles() ?: return false
        val layout = children.firstOrNull { it.name == SHARE_LAYOUT } ?: return true
        if (!Files.isDirectory(layout.toPath(), NOFOLLOW_LINKS)) return false
        val keys = layout.listFiles() ?: return false
        return keys.filter { SHARE_KEY.matches(it.name) }.all {
            Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) && it.listFiles() != null
        }
    }

    private fun clearOwnedV2ShareFiles(layout: File): Boolean {
        val layoutPath = layout.toPath()
        if (!Files.isDirectory(layoutPath, NOFOLLOW_LINKS)) return false
        val children = layout.listFiles() ?: return false
        var success = true
        for (directory in children) {
            if (!SHARE_KEY.matches(directory.name)) continue
            if (!Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS)) {
                success = false
                continue
            }
            val files = directory.listFiles()
            if (files == null) {
                success = false
                continue
            }
            for (file in files) {
                if (!isDiagnosticFileName(file.name) && !isShareTemporaryFile(file.name)) continue
                if (Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) {
                    if (!deleteZip(file)) success = false
                } else {
                    success = false
                }
            }
            if (!removeIfEmpty(directory)) success = false
        }
        return removeIfEmpty(layout) && success
    }

    private fun deleteZip(file: File): Boolean {
        val path = file.toPath()
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return Files.notExists(path, NOFOLLOW_LINKS)
        return try {
            Files.deleteIfExists(path)
            true
        } catch (failure: IOException) {
            DpisLog.e("diagnostic cache ZIP deletion failed", failure)
            false
        }
    }

    internal fun deleteExpired(
        cacheDirectory: File,
        retentionDays: Int,
        now: Long = System.currentTimeMillis(),
        deleteFile: (File) -> Boolean = ::deleteZip,
    ): Int {
        if (retentionDays <= 0) return 0
        return withFileOperations {
            if (!Files.isDirectory(cacheDirectory.toPath(), NOFOLLOW_LINKS)) return@withFileOperations 0
            val scan = scanShareDirectories(cacheDirectory)
            if (scan.blockedAll) {
                DpisLog.e("diagnostic cache scan failed", IOException("Invalid diagnostic share directory"))
                return@withFileOperations 0
            }
            val directories = scan.directories
            val byName = mutableMapOf<String, MutableList<File>>()
            for (directory in directories + cacheDirectory) {
                val files = directory.listFiles()
                if (files == null) {
                    DpisLog.e("diagnostic cache scan failed", IOException("Cannot list diagnostic shares"))
                    // A missing root listing can hide any archive. A v2 directory hides only its own key.
                    if (directory == cacheDirectory || isDiagnosticShareDirectory(directory)) {
                        return@withFileOperations 0
                    }
                    scan.blockedKeys += directory.name
                    continue
                }
                for (file in files) {
                    if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) continue
                    if (directory != cacheDirectory && isShareTemporaryFile(file.name)) {
                        if (file.lastModified() < now) deleteFile(file)
                    } else if (isDiagnosticFileName(file.name)) {
                        byName.getOrPut(file.name) { mutableListOf() }.add(file)
                    }
                }
            }
            val cutoff = now - retentionDays * 24L * 60L * 60L * 1000L
            var deleted = 0
            for (files in byName.values) {
                val (expired, fresh) = files.partition { it.lastModified() < cutoff }
                if (expired.isEmpty()) continue
                // A blocked key protects its archive, even if another archive has reused the filename.
                try {
                    val removable = if (fresh.isEmpty() && scan.blockedKeys.isEmpty()) expired else {
                        val retained = fresh.mapTo(mutableSetOf()) { archiveKey(it) }
                        expired.filterNot { file ->
                            val key = archiveKey(file)
                            key in retained || key in scan.blockedKeys
                        }
                    }
                    if (removable.isNotEmpty() && deleteExpiredFiles(removable, deleteFile)) deleted++
                } catch (failure: IOException) {
                    DpisLog.e("diagnostic cache copy comparison failed", failure)
                }
            }
            removeEmptyDirectories(cacheDirectory, directories)
            deleted
        }
    }

    private fun deleteExpiredFiles(files: List<File>, deleteFile: (File) -> Boolean): Boolean {
        // Copies precede originals. Only compare identities on failure when all copies have expired.
        var failedKeys: MutableSet<String>? = null
        for ((index, file) in files.withIndex()) {
            if (failedKeys != null && archiveKey(file) in failedKeys) continue
            if (!deleteFile(file)) {
                if (index == files.lastIndex) return false
                if (failedKeys == null) failedKeys = mutableSetOf()
                failedKeys.add(archiveKey(file))
            }
        }
        return failedKeys == null
    }

    companion object {
        const val FOREVER = 0
        const val DEFAULT_RETENTION_DAYS = 7
        internal const val SHARED_DIRECTORY_NAME = "shared-feedback-diagnostics"
        private const val SHARE_LAYOUT = "v2"
        private const val SHARE_TEMP_PREFIX = "diagnostic-share-"
        private const val SHARE_TEMP_SUFFIX = ".tmp"
        private val MANIFEST_START = Regex("""\nstartedAtEpochMs: (\d+)\n""")
        private val MANIFEST_DURATION = Regex("""\ndurationMs: (\d+)\n""")

        private const val LEGACY_PREFIX = "legacy:"
        private val ARCHIVE_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

        private val CONTENT_KEY = Regex("sha256-[0-9a-f]{64}")
        private val SHARE_KEY = Regex("id-${ARCHIVE_ID.pattern}|${CONTENT_KEY.pattern}")

        private fun isDiagnosticFileName(name: String) = '/' !in name && '\\' !in name && FILE_NAME.matches(name)

        private fun isShareTemporaryFile(name: String) =
            name.startsWith(SHARE_TEMP_PREFIX) && name.endsWith(SHARE_TEMP_SUFFIX)

        @JvmStatic
        fun isDiagnosticShareDirectory(file: File): Boolean = file.name == SHARED_DIRECTORY_NAME

        @JvmStatic
        fun isDiagnosticPackageFile(file: File): Boolean = isDiagnosticFileName(file.name)

        private data class Archive(val version: String?, val manifest: String?) {
            // A nonstandard comment cannot identify a selection. Bind it before the name can be reused.
            fun selectionVersion(file: File): String? = version ?: try {
                contentKey(file)
            } catch (failure: IOException) {
                DpisLog.e("diagnostic archive fingerprint failed", failure)
                null
            }
        }

        // Modification times differ between copies. A report CRC misses changes in logs and traces.
        private fun contentKey(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return "sha256-" + digest.digest().toHexString()
        }

        private fun readArchive(file: File, readMetadata: Boolean = true): Archive {
            // Pre-versioned archives have no comment. Keep them usable without scanning the trace.
            fun legacy(crc: Long?) = "$LEGACY_PREFIX${file.length()}:${file.lastModified()}:$crc"
            return try {
                ZipFile(file).use { zip ->
                    val entry = zip.getEntry(ExportBuilder.DIAGNOSTIC_ENTRY_NAME)
                    val comment = try {
                        zip.comment
                    } catch (_: IllegalArgumentException) {
                        // An undecodable comment is also untrusted, unlike an absent one.
                        ""
                    }
                    val version = if (comment == null) legacy(entry?.crc) else comment.takeIf(ARCHIVE_ID::matches)
                    val manifest = if (readMetadata && entry != null) readManifest(zip, entry) else null
                    Archive(version, manifest)
                }
            } catch (_: IOException) {
                Archive(legacy(null), null)
            } catch (_: IllegalArgumentException) {
                Archive(legacy(null), null)
            }
        }

        private fun readManifest(zip: ZipFile, entry: ZipEntry): String? = try {
            // Only the leading manifest is needed, even for a very large report.
            val header = ByteArray(entry.size.coerceIn(0L, 4096L).toInt())
            DataInputStream(zip.getInputStream(entry)).use { it.readFully(header) }
            val text = header.toString(Charsets.UTF_8).substringBefore("\n\n")
            text.takeIf { it.startsWith("[manifest]\n") }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        // A clear can run between trace export and ZIP publication. A new process can
        // reclaim abandoned files because it gets a different prefix.
        private val workPrefix = ".dpis-capture-${UUID.randomUUID()}-"

        @JvmStatic
        fun isWorkingFile(file: File): Boolean = file.name.startsWith(workPrefix)

        internal fun newArchive(directory: File): File = File.createTempFile(workPrefix, ".tmp", directory)

        internal fun traceDestination(directory: File): File =
            File(directory, "$workPrefix${UUID.randomUUID()}.pftrace")

        internal val fileOperationsExecutor: ExecutorService = Executors.newSingleThreadExecutor()
        private val fileOperations = Any()

        internal fun <T> withFileOperations(block: () -> T): T =
            synchronized(fileOperations, block)

        private data class ShareScan(
            val directories: List<File>,
            val blockedKeys: MutableSet<String> = mutableSetOf(),
            val blockedAll: Boolean = false,
        )

        private fun scanShareDirectories(cacheDirectory: File): ShareScan {
            val shared = File(cacheDirectory, SHARED_DIRECTORY_NAME)
            if (Files.notExists(shared.toPath(), NOFOLLOW_LINKS)) return ShareScan(emptyList())
            if (!Files.isDirectory(shared.toPath(), NOFOLLOW_LINKS)) {
                return ShareScan(emptyList(), blockedAll = !Files.isRegularFile(shared.toPath(), NOFOLLOW_LINKS))
            }
            val directories = mutableListOf(shared)
            val layout = File(shared, SHARE_LAYOUT)
            if (Files.notExists(layout.toPath(), NOFOLLOW_LINKS)) return ShareScan(directories)
            if (!Files.isDirectory(layout.toPath(), NOFOLLOW_LINKS)) {
                return ShareScan(directories, blockedAll = !Files.isRegularFile(layout.toPath(), NOFOLLOW_LINKS))
            }
            val children = layout.listFiles() ?: return ShareScan(directories, blockedAll = true)
            val blockedKeys = mutableSetOf<String>()
            for (child in children) {
                if (!SHARE_KEY.matches(child.name)) continue
                if (Files.isDirectory(child.toPath(), NOFOLLOW_LINKS)) {
                    directories += child
                } else {
                    blockedKeys += child.name
                }
            }
            return ShareScan(directories, blockedKeys)
        }
        private val FILE_NAME = Regex(
            "^dpis-diagnostic-(.+)-(\\d{8}-\\d{6})-(\\d{8}-\\d{6})(?:-\\d+)?\\.zip$",
        )
    }
}
