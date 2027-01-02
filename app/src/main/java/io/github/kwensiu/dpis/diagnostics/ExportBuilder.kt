package io.github.kwensiu.dpis.diagnostics

import android.content.Context
import io.github.kwensiu.dpis.diagnostics.device.LsposedLogReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExportBuilder {
    fun interface DpisLogReader {
        fun read(): List<DpisLogEntry?>?
    }

    fun interface RawLogReader {
        fun read(): LogReadResult?
    }

    /**
     * Reads the debug automation marker stream. Injected like the other log readers so the
     * workload-window policy stays testable on the JVM, where no cache directory exists.
     */
    fun interface MarkerStreamReader {
        fun read(): String
    }

    class EntrySummary {
        @JvmField
        val name: String

        @JvmField
        val byteCount: Int

        @JvmField
        val lineCount: Int

        @JvmField
        val hasLineCount: Boolean

        constructor(name: String?, content: String?) : this(
            name,
            content?.toByteArray(StandardCharsets.UTF_8)?.size ?: 0,
            countLines(content),
            true,
        )

        constructor(name: String?, byteCount: Int, lineCount: Int) : this(
            name,
            byteCount,
            lineCount,
            true,
        )

        private constructor(
            name: String?,
            byteCount: Int,
            lineCount: Int,
            hasLineCount: Boolean,
        ) {
            this.name = name.orEmpty()
            this.byteCount = maxOf(0, byteCount)
            this.lineCount = maxOf(0, lineCount)
            this.hasLineCount = hasLineCount
        }

        companion object {
            @JvmStatic
            fun binary(name: String?, byteCount: Int): EntrySummary {
                return EntrySummary(name, byteCount, 0, false)
            }

            private fun countLines(content: String?): Int {
                if (content.isNullOrEmpty()) {
                    return 0
                }
                var count = 1
                for (element in content) {
                    if (element == '\n') {
                        count++
                    }
                }
                return count
            }
        }
    }

    class DiagnosticPackage internal constructor(
        @JvmField val result: Coordinator.Result?,
        internal val selection: DiagnosticPackageCache.Selection,
        @JvmField val zipFile: File?,
        @JvmField val zipSizeBytes: Long,
        entries: List<EntrySummary>?,
    ) {
        @JvmField
        val fileName: String = selection.fileName

        @JvmField
        val entries: List<EntrySummary> = if (entries != null) ArrayList(entries) else emptyList()

        fun deleteZipFile() {
            val file = zipFile ?: return
            DiagnosticPackageCache.withFileOperations {
                if (selection.matches(file)) file.delete()
            }
        }
    }

    private val dpisLogReader: DpisLogReader
    private val lsposedLogReader: RawLogReader
    private val markerStreamReader: MarkerStreamReader
    private val context: Context?
    private val afterZipEntryWritten: (() -> Unit)?

    constructor(context: Context) : this(
        DpisLogReader { DpisAppLogStore(context).readRecentEntries() },
        RawLogReader { LsposedLogReader.readLsposedDpisCurrent() },
        MarkerStreamReader { readMarkerStream(context.applicationContext) },
        context.applicationContext,
    )

    constructor(
        dpisLogReader: DpisLogReader?,
        lsposedLogReader: RawLogReader?,
    ) : this(dpisLogReader, lsposedLogReader, null)

    constructor(
        dpisLogReader: DpisLogReader?,
        lsposedLogReader: RawLogReader?,
        markerStreamReader: MarkerStreamReader?,
    ) : this(dpisLogReader, lsposedLogReader, markerStreamReader, null)

    internal constructor(
        dpisLogReader: DpisLogReader?,
        lsposedLogReader: RawLogReader?,
        markerStreamReader: MarkerStreamReader?,
        context: Context?,
        afterZipEntryWritten: (() -> Unit)? = null,
    ) {
        this.dpisLogReader = dpisLogReader ?: DpisLogReader { emptyList() }
        this.lsposedLogReader = lsposedLogReader ?: RawLogReader {
            LsposedLogReader.readLsposedDpisCurrent()
        }
        this.markerStreamReader = markerStreamReader ?: MarkerStreamReader { "" }
        this.context = context
        this.afterZipEntryWritten = afterZipEntryWritten
    }

    @Throws(IOException::class)
    fun buildZip(result: Coordinator.Result?): ByteArray {
        val diagnosticPackage = buildPackage(result)
        return try {
            diagnosticPackage.zipFile?.readBytes() ?: ByteArray(0)
        } finally {
            diagnosticPackage.deleteZipFile()
        }
    }

    @Throws(IOException::class)
    fun buildPackage(result: Coordinator.Result?): DiagnosticPackage {
        // The exported trace is ours even if report preparation or ZIP creation fails.
        val trace = result?.perfettoTraceFilePath?.let(::File)?.takeIf(File::isFile)
        return try {
            buildPackage(result, trace)
        } finally {
            trace?.delete()
        }
    }

    private fun buildPackage(result: Coordinator.Result?, perfettoTraceFile: File?): DiagnosticPackage {
        val lsposedLog = readLsposedLog()
        val window = DiagnosticLogExcerpt.windowFor(result)
        val runtimeEvents = DiagnosticLogExcerpt.sortedRuntimeEvents(result, lsposedLog, window)
        val performanceEvidence = selectPerformanceEvidence(runtimeEvents, result?.performanceSnapshot)
        val workloadWindow = resolveWorkloadWindow(result)
        val workloadWindowEntry = workloadWindowEntry(workloadWindow, result)
        val diagnostic = DiagnosticReportText.build(result, runtimeEvents, performanceEvidence) +
            (context?.let { BuildIdentity.collect(it).asDiagnosticText() } ?: "") +
            workloadWindowSection(workloadWindow, result)
        val timeline = StructuredEvidenceExporter.buildTimelineTsv(runtimeEvents)
        val moduleEffects = StructuredEvidenceExporter.buildModuleEffectsTsv(
            result,
            runtimeEvents,
            performanceEvidence,
        )
        val dpisLog = DiagnosticLogExcerpt.buildDpisLogText(dpisLogReader.read(), window)
        val lsposed = DiagnosticLogExcerpt.buildLsposedLogText(
            lsposedLog,
            window,
            result?.request,
        )
        val perfettoTrace = if (result != null) result.perfettoTraceBytes else ByteArray(0)
        // A deleted basename may be published again while a document picker is open.
        val version = UUID.randomUUID().toString()
        DpisLog.i(
            "diagnostic package build started: traceEntryBytes=" +
                (perfettoTraceFile?.length() ?: perfettoTrace.size.toLong())
        )
        val packagingStartedAt = System.currentTimeMillis()
        val zipFile = createZipFile(result)
        try {
            FileOutputStream(zipFile, false).use { output ->
                ZipOutputStream(output, StandardCharsets.UTF_8).use { zip ->
                    zip.setComment(version)
                    checkNotInterrupted()
                    writeZipEntry(zip, DIAGNOSTIC_ENTRY_NAME, diagnostic)
                    afterZipEntryWritten?.invoke()
                    checkNotInterrupted()
                    writeZipEntry(zip, TIMELINE_ENTRY_NAME, timeline)
                    checkNotInterrupted()
                    writeZipEntry(zip, MODULE_EFFECTS_ENTRY_NAME, moduleEffects)
                    checkNotInterrupted()
                    writeZipEntry(zip, DPIS_LOG_ENTRY_NAME, dpisLog)
                    checkNotInterrupted()
                    writeZipEntry(zip, LSPOSED_LOG_ENTRY_NAME, lsposed)
                    if (workloadWindowEntry != null) {
                        checkNotInterrupted()
                        writeZipEntry(zip, WORKLOAD_WINDOW_ENTRY_NAME, workloadWindowEntry)
                    }
                    if (perfettoTrace.isNotEmpty()) {
                        checkNotInterrupted()
                        writeZipEntry(zip, PERFETTO_TRACE_ENTRY_NAME, perfettoTrace)
                    } else if (perfettoTraceFile != null) {
                        checkNotInterrupted()
                        DpisLog.i("diagnostic package build: storing perfetto trace entry")
                        writeStoredZipEntry(zip, PERFETTO_TRACE_ENTRY_NAME, perfettoTraceFile)
                        DpisLog.i(
                            "diagnostic package build: perfetto trace entry stored in " +
                                "${System.currentTimeMillis() - packagingStartedAt}ms"
                        )
                    }
                }
            }
            val entries = ArrayList(
                listOf(
                    EntrySummary(DIAGNOSTIC_ENTRY_NAME, diagnostic),
                    EntrySummary(TIMELINE_ENTRY_NAME, timeline),
                    EntrySummary(MODULE_EFFECTS_ENTRY_NAME, moduleEffects),
                    EntrySummary(DPIS_LOG_ENTRY_NAME, dpisLog),
                    EntrySummary(LSPOSED_LOG_ENTRY_NAME, lsposed),
                ),
            )
            if (workloadWindowEntry != null) {
                entries.add(EntrySummary(WORKLOAD_WINDOW_ENTRY_NAME, workloadWindowEntry))
            }
            if (perfettoTrace.isNotEmpty()) {
                entries.add(EntrySummary.binary(PERFETTO_TRACE_ENTRY_NAME, perfettoTrace.size))
            } else if (perfettoTraceFile != null) {
                entries.add(
                    EntrySummary.binary(
                        PERFETTO_TRACE_ENTRY_NAME,
                        perfettoTraceFile.length().toInt()
                    )
                )
            }
            return DiagnosticPackageCache.withFileOperations {
                val published = publishZipFile(zipFile, result)
                DiagnosticPackage(
                    result,
                    DiagnosticPackageCache.Selection(published.name, version),
                    published,
                    published.length(),
                    entries,
                )
            }
        } catch (error: IOException) {
            zipFile.delete()
            throw error
        } catch (error: RuntimeException) {
            zipFile.delete()
            throw error
        }
    }

    @Throws(IOException::class)
    fun writeZip(output: OutputStream, result: Coordinator.Result?) {
        val diagnosticPackage = buildPackage(result)
        try {
            diagnosticPackage.zipFile?.inputStream()?.use { input -> input.copyTo(output) }
                ?: throw IOException("Diagnostic ZIP file is unavailable")
        } finally {
            diagnosticPackage.deleteZipFile()
        }
    }

    private fun createZipFile(result: Coordinator.Result?): File {
        val directory = context?.cacheDir
        if (directory != null) {
            if (!directory.isDirectory && !directory.mkdirs()) {
                throw IOException("Unable to create diagnostic cache directory")
            }
            // Keep the in-progress archive out of the cache's published-name filter. It is
            // moved to its final name only after ZipOutputStream has closed successfully.
            return DiagnosticPackageCache.newArchive(directory)
        }
        return File.createTempFile("dpis-diagnostic-", ".zip")
    }

    private fun publishZipFile(tempFile: File, result: Coordinator.Result?): File {
        val directory = context?.cacheDir ?: return tempFile
        val baseName = buildFileName(result)
        val stem = baseName.removeSuffix(".zip")
        var suffix = 0
        while (true) {
            val candidateName = if (suffix == 0) baseName else "$stem-$suffix.zip"
            val candidate = File(directory, candidateName)
            try {
                Files.move(tempFile.toPath(), candidate.toPath())
                return candidate
            } catch (_: FileAlreadyExistsException) {
                suffix++
            }
        }
    }

    fun buildDiagnosticText(result: Coordinator.Result?): String {
        val window = DiagnosticLogExcerpt.windowFor(result)
        val runtimeEvents = DiagnosticLogExcerpt.sortedRuntimeEvents(result, readLsposedLog(), window)
        val performanceEvidence = selectPerformanceEvidence(runtimeEvents, result?.performanceSnapshot)
        return DiagnosticReportText.build(result, runtimeEvents, performanceEvidence)
    }

    fun buildFileName(result: Coordinator.Result?): String {
        val packageName = if (result?.request != null) {
            DiagnosticTextFormat.safeFilePart(result.request.packageName)
        } else {
            "unknown"
        }
        val startedAt = result?.startedAtMillis ?: System.currentTimeMillis()
        val finishedAt = if (result != null && result.finishedAtMillis > 0L) {
            result.finishedAtMillis
        } else {
            startedAt
        }
        return "dpis-diagnostic-" +
                packageName +
                "-" +
                DiagnosticTextFormat.fileTime(startedAt) +
                "-" +
                DiagnosticTextFormat.fileTime(finishedAt) +
                ".zip"
    }

    private fun selectPerformanceEvidence(
        runtimeEvents: List<String>,
        uiSnapshot: PerformanceSnapshot?,
    ): PerformanceEvidence {
        val aggregates = ProcessPerformanceParser.parse(runtimeEvents)
        if (aggregates.isNotEmpty()) {
            return PerformanceEvidence.TargetProcesses(aggregates, fromMutationLogs = false)
        }
        val mutations = ProcessPerformanceParser.parseMutationAppliedFallback(runtimeEvents)
        if (mutations.isNotEmpty()) {
            return PerformanceEvidence.TargetProcesses(mutations, fromMutationLogs = true)
        }
        val uiEntries = uiSnapshot?.entries().orEmpty()
        if (uiEntries.isNotEmpty()) {
            return PerformanceEvidence.UiSnapshot(uiEntries)
        }
        return PerformanceEvidence.Unavailable
    }

    private fun readLsposedLog(): LogReadResult {
        return DiagnosticLogExcerpt.readLsposedLog(lsposedLogReader.read())
    }

    /**
     * Resolves the automation workload window that belongs to this capture.
     *
     * Returns null when the export has no session bounds to validate against, which happens only
     * for a package built without a [Coordinator.Result].
     */
    private fun resolveWorkloadWindow(result: Coordinator.Result?): WorkloadWindow? {
        if (result == null) return null
        return WorkloadWindow.resolve(
            runCatching { markerStreamReader.read() }.getOrDefault(""),
            result.startedAtMillis,
            result.finishedAtMillis,
        )
    }

    /**
     * Always reports the window decision in `diagnostic.txt`, including an explicit
     * `state=unavailable` with a reason token. An absent section would make "no workload was
     * recorded" indistinguishable from "the marker pipeline never ran".
     */
    private fun workloadWindowSection(
        workloadWindow: WorkloadWindow?,
        result: Coordinator.Result?,
    ): String {
        if (workloadWindow == null || result == null) return ""
        return "\n[automation-workload]\n" +
            workloadWindow.asEvidenceText(result.startedAtMillis, result.finishedAtMillis) +
            "\n"
    }

    /** The ZIP entry exists only for a real window, so ordinary packages gain no empty artifact. */
    private fun workloadWindowEntry(
        workloadWindow: WorkloadWindow?,
        result: Coordinator.Result?,
    ): String? {
        if (workloadWindow !is WorkloadWindow.Available || result == null) return null
        return workloadWindow.asEvidenceText(result.startedAtMillis, result.finishedAtMillis)
    }

    companion object {
        const val DIAGNOSTIC_ENTRY_NAME = "diagnostic.txt"
        const val TIMELINE_ENTRY_NAME = "timeline.tsv"
        const val MODULE_EFFECTS_ENTRY_NAME = "module-effects.tsv"
        const val DPIS_LOG_ENTRY_NAME = "dpis-log.txt"
        const val LSPOSED_LOG_ENTRY_NAME = "lsposed-log.txt"
        const val PERFETTO_TRACE_ENTRY_NAME = "perfetto-trace.pftrace"
        const val WORKLOAD_WINDOW_ENTRY_NAME = "workload-window.txt"
        const val MARKER_STREAM_FILE_NAME = "diagnostic-automation-status.txt"
        const val MIME_TYPE = "application/zip"

        private fun readMarkerStream(context: Context): String = runCatching {
            val file = File(context.cacheDir, MARKER_STREAM_FILE_NAME)
            if (file.isFile) file.readText(StandardCharsets.UTF_8) else ""
        }.getOrDefault("")

        @Throws(IOException::class)
        private fun writeZipEntry(zip: ZipOutputStream, name: String, content: String?) {
            writeZipEntry(zip, name, (content ?: "").toByteArray(StandardCharsets.UTF_8))
        }

        @Throws(IOException::class)
        private fun writeZipEntry(zip: ZipOutputStream, name: String, content: ByteArray?) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content ?: ByteArray(0))
            zip.closeEntry()
        }

        @Throws(IOException::class)
        /**
         * Stores a large external payload without deflating it.
         *
         * The Perfetto trace is already a compressed protobuf and is the only entry big enough to
         * dominate packaging time. Re-deflating hundreds of megabytes at the default level made
         * packaging outlast every automation deadline, which left the session unobservable for
         * minutes. SIZE + COMPRESSED_SIZE are set because a STORED entry on a stream cannot infer
         * them.
         */
        private fun writeStoredZipEntry(zip: ZipOutputStream, name: String, content: File) {
            val entry = ZipEntry(name)
            entry.method = ZipEntry.STORED
            entry.size = content.length()
            entry.compressedSize = entry.size
            entry.crc = crc32Of(content)
            zip.putNextEntry(entry)
            FileInputStream(content).use { input ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    checkNotInterrupted()
                    val read = input.read(buffer)
                    if (read < 0) break
                    zip.write(buffer, 0, read)
                }
            }
            zip.closeEntry()
        }

        private fun crc32Of(content: File): Long {
            val crc = CRC32()
            FileInputStream(content).use { input ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    checkNotInterrupted()
                    val read = input.read(buffer)
                    if (read < 0) break
                    crc.update(buffer, 0, read)
                }
            }
            return crc.value
        }

        private fun checkNotInterrupted() {
            if (Thread.currentThread().isInterrupted) {
                throw IOException("Diagnostic packaging cancelled")
            }
        }
    }
}

internal sealed interface PerformanceEvidence {
    class TargetProcesses(
        val summaries: List<ProcessPerformanceParser.ProcessSummary>,
        val fromMutationLogs: Boolean,
    ) : PerformanceEvidence {
        val source = if (fromMutationLogs) "target-process-log-fallback" else "target-process-lsposed-aggregate"
    }

    class UiSnapshot(val entries: List<PerformanceSnapshot.Entry>) : PerformanceEvidence {
        val source = "ui-process-fallback"
    }

    data object Unavailable : PerformanceEvidence
}
