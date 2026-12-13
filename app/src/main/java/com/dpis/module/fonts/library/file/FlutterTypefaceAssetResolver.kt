package com.dpis.module.fonts.library.file

import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.fonts.library.model.Face
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/** Selects the first Flutter-compatible candidate while retaining the requested collection face. */
object FlutterTypefaceAssetResolver {
    private const val TTC_SIGNATURE = 0x74746366
    private const val TTC_FACE_MARKER = "_ttc_"
    private const val SIGNATURE_BYTES = 4
    private val tempCounter = AtomicInteger()

    @JvmStatic
    @JvmOverloads
    fun resolve(
        typefaceId: String?,
        catalogFile: File?,
        publishedCandidates: Sequence<File> = PublishedFontFileResolver.candidates(typefaceId),
        loadCandidate: ((File, Int) -> Any?)? = null,
    ): Resolved? =
        resolveWithDiagnostics(
            typefaceId,
            catalogFile,
            publishedCandidates,
            loadCandidate,
            DpisLog::i,
        )

    private fun requestedFaceIndex(typefaceId: String): Int? {
        val faceIndex = Face.fromLegacyId(typefaceId)?.ttcIndex ?: return null
        val marker = typefaceId.lastIndexOf(TTC_FACE_MARKER)
        val suffixStart = marker + TTC_FACE_MARKER.length
        val suffix =
            typefaceId
                .takeIf { marker > 0 && suffixStart < it.length }
                ?.substring(suffixStart)
        val signedNumericSuffix =
            suffix?.let { value ->
                value.all(Char::isDigit) ||
                    (value.startsWith('-') && value.drop(1).all(Char::isDigit))
            } == true
        return if (signedNumericSuffix) {
            suffix.toIntOrNull()?.takeIf { it >= 0 }
        } else {
            faceIndex
        }
    }

    fun resolveCandidates(
        candidates: Sequence<File>,
        faceIndex: Int,
        loadCandidate: ((File, Int) -> Any?)? = null,
    ): Resolved? =
        resolveCandidateSequence(
            candidates.map { Candidate("candidate", it) },
            faceIndex,
            loadCandidate,
            DpisLog::i,
        )

    internal fun resolveWithDiagnostics(
        typefaceId: String?,
        catalogFile: File?,
        publishedCandidates: Sequence<File>,
        loadCandidate: ((File, Int) -> Any?)?,
        diagnosticLog: (String) -> Unit,
    ): Resolved? {
        if (typefaceId.isNullOrBlank()) return null
        val faceIndex = requestedFaceIndex(typefaceId)
        if (faceIndex == null) {
            diagnosticLog(
                "DPIS_FONT Flutter typeface resolver rejected invalid face index: typefaceId=$typefaceId",
            )
        }
        return faceIndex?.let { requestedFaceIndex ->
            resolveCandidateSequence(
                sequence {
                    catalogFile?.let { yield(Candidate("catalog", it)) }
                    for (file in publishedCandidates) yield(Candidate("published", file))
                },
                requestedFaceIndex,
                loadCandidate,
                diagnosticLog,
            )
        }
    }

    private fun resolveCandidateSequence(
        candidates: Sequence<Candidate>,
        faceIndex: Int,
        loadCandidate: ((File, Int) -> Any?)?,
        diagnosticLog: (String) -> Unit,
    ): Resolved? = CandidateResolver(candidates, faceIndex, loadCandidate, diagnosticLog).resolve()

    private data class Candidate(
        val source: String,
        val file: File,
    )

    private class CandidateResolver(
        private val candidates: Sequence<Candidate>,
        private val faceIndex: Int,
        private val loadCandidate: ((File, Int) -> Any?)?,
        private val diagnosticLog: (String) -> Unit,
    ) {
        fun resolve(): Resolved? {
            if (faceIndex < 0) return null
            return candidates.firstNotNullOfOrNull { candidate ->
                resolveCandidate(CandidateContext(candidate, faceIndex, loadCandidate, diagnosticLog))
            }
        }

        private fun resolveCandidate(context: CandidateContext): Resolved? {
            context.log("attempt")
            return when {
                !isCandidateReadable(context) -> null
                isTtcCandidate(context) -> resolveTtcCandidate(context)
                else -> resolveStandaloneCandidate(context)
            }
        }

        private fun isCandidateReadable(context: CandidateContext): Boolean {
            val isFileResult = runCatching { context.file.isFile }
            val canReadResult = runCatching { context.file.canRead() }
            val isFile = isFileResult.getOrDefault(false)
            val canRead = canReadResult.getOrDefault(false)
            val exception = isFileResult.exceptionOrNull() ?: canReadResult.exceptionOrNull()
            context.log(
                "file-check",
                "result=${if (isFile && canRead) "readable" else "rejected"} " +
                    "isFile=$isFile canRead=$canRead exceptionType=${exception?.javaClass?.name ?: "none"}",
            )
            return isFile && canRead
        }

        private fun isTtcCandidate(context: CandidateContext): Boolean {
            val prefix = ByteArray(FlutterTypefaceAssetResolver.SIGNATURE_BYTES)
            val readResult = runCatching { context.file.inputStream().use { it.read(prefix) } }
            val bytesRead = readResult.getOrDefault(-1)
            val isTtc =
                bytesRead == prefix.size &&
                    ByteBuffer.wrap(prefix).order(ByteOrder.BIG_ENDIAN).int ==
                    FlutterTypefaceAssetResolver.TTC_SIGNATURE
            context.log(
                "signature-read",
                "result=${if (readResult.isSuccess) "success" else "failed"} " +
                    "bytesRead=$bytesRead format=${if (isTtc) "ttc" else "standalone"} " +
                    "exceptionType=${readResult.exceptionOrNull()?.javaClass?.name ?: "none"}",
            )
            return isTtc
        }

        private fun resolveStandaloneCandidate(context: CandidateContext): Resolved? =
            loadTypeface(context, context.file, context.faceIndex)
                ?.let { Resolved(context.file, null) }

        @Suppress("ReturnCount")
        private fun resolveTtcCandidate(context: CandidateContext): Resolved? {
            // Stop this candidate at the first failed stage so the sequence can try its next source.
            val faceBytes = extractFace(context) ?: return null
            val standalone = createTemporaryFile(context) ?: return null
            if (!writeTemporaryFile(context, standalone, faceBytes)) {
                standalone.delete()
                return null
            }
            val loaded = loadTypeface(context, standalone, 0)
            if (loaded == null) standalone.delete()
            return loaded?.let { Resolved(standalone, standalone) }
        }

        private fun extractFace(context: CandidateContext): ByteArray? {
            val readResult = runCatching { context.file.readBytes() }
            val bytes = readResult.getOrNull()
            context.log(
                "ttc-read",
                "result=${if (bytes == null) "failed" else "success"} " +
                    "bytes=${bytes?.size ?: 0} " +
                    "exceptionType=${readResult.exceptionOrNull()?.javaClass?.name ?: "none"}",
            )
            if (bytes == null) return null

            val extraction = runCatching { TtcFontFaceExtractor.extract(bytes, context.faceIndex) }
            val faceBytes = extraction.getOrNull()
            context.log(
                "ttc-extract",
                "result=${if (faceBytes == null) "failed" else "success"} " +
                    "faceIndex=${context.faceIndex} bytes=${faceBytes?.size ?: 0} " +
                    "exceptionType=${extraction.exceptionOrNull()?.javaClass?.name ?: "none"}",
            )
            return faceBytes
        }

        private fun createTemporaryFile(context: CandidateContext): File? {
            val result =
                runCatching {
                    File.createTempFile(
                        "dpis-flutter-face-${FlutterTypefaceAssetResolver.tempCounter.incrementAndGet()}-",
                        ".ttf",
                    )
                }
            val file = result.getOrNull()
            context.log(
                "temp-create",
                "result=${if (file == null) "failed" else "success"} " +
                    "path=${file?.absolutePath ?: "none"} " +
                    "exceptionType=${result.exceptionOrNull()?.javaClass?.name ?: "none"}",
            )
            return file
        }

        private fun writeTemporaryFile(
            context: CandidateContext,
            file: File,
            bytes: ByteArray,
        ): Boolean {
            val result = runCatching { FileOutputStream(file).use { it.write(bytes) } }
            context.log(
                "temp-write",
                "result=${if (result.isSuccess) "success" else "failed"} bytes=${bytes.size} " +
                    "exceptionType=${result.exceptionOrNull()?.javaClass?.name ?: "none"}",
            )
            return result.isSuccess
        }

        private fun loadTypeface(
            context: CandidateContext,
            file: File,
            loaderFaceIndex: Int,
        ): Any? {
            var loadFailure: Throwable? = null
            val loader = loadCandidate
            val loaded =
                if (loader == null) {
                    TypefaceLoader.loadWithFailure(file, loaderFaceIndex) { loadFailure = it }
                } else {
                    runCatching { loader.invoke(file, loaderFaceIndex) }
                        .onFailure { loadFailure = it }
                        .getOrNull()
                }
            context.log(
                "typeface-validation",
                "filePath=${file.absolutePath} loaderFaceIndex=$loaderFaceIndex " +
                    "result=${if (loaded == null) "rejected" else "accepted"} " +
                    "exceptionType=${loadFailure?.javaClass?.name ?: "none"}",
            )
            return loaded
        }
    }

    private class CandidateContext(
        candidate: Candidate,
        val faceIndex: Int,
        val loadCandidate: ((File, Int) -> Any?)?,
        private val diagnosticLog: (String) -> Unit,
    ) {
        val file: File = candidate.file
        private val prefix =
            "DPIS_FONT Flutter typeface candidate: source=${candidate.source}, " +
                "path=${candidate.file.absolutePath}, faceIndex=$faceIndex"

        fun log(
            stage: String,
            details: String = "",
        ) {
            val suffix = if (details.isEmpty()) "" else " $details"
            diagnosticLog("$prefix stage=$stage$suffix")
        }
    }

    class Resolved internal constructor(
        val file: File,
        private val temporaryFile: File?,
    ) : AutoCloseable {
        override fun close() {
            temporaryFile?.delete()
        }
    }
}
