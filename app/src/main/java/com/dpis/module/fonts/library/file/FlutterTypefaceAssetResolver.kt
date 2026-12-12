package com.dpis.module.fonts.library.file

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
        loadCandidate: (File, Int) -> Any? = { file, index -> TypefaceLoader.load(file, index) },
    ): Resolved? {
        if (typefaceId.isNullOrBlank()) return null
        return requestedFaceIndex(typefaceId)?.let { faceIndex ->
            resolveCandidates(
                sequence {
                    catalogFile?.let { yield(it) }
                    yieldAll(publishedCandidates)
                },
                faceIndex,
                loadCandidate,
            )
        }
    }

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
        loadCandidate: (File, Int) -> Any? = { file, index -> TypefaceLoader.load(file, index) },
    ): Resolved? {
        if (faceIndex < 0) return null
        return FontFileFallbackLoader.load(null, candidates, faceIndex) { candidate, faceIndex ->
            if (!candidate.isFile || !candidate.canRead()) return@load null
            val prefix = ByteArray(SIGNATURE_BYTES)
            val isCollection =
                runCatching {
                    candidate.inputStream().use { it.read(prefix) == prefix.size }
                }.getOrDefault(false) &&
                    ByteBuffer.wrap(prefix).order(ByteOrder.BIG_ENDIAN).int == TTC_SIGNATURE
            if (!isCollection) {
                return@load loadCandidate(candidate, faceIndex)?.let { Resolved(candidate, null) }
            }
            val bytes = runCatching { candidate.readBytes() }.getOrNull() ?: return@load null
            val faceBytes = TtcFontFaceExtractor.extract(bytes, faceIndex) ?: return@load null
            val standalone =
                runCatching {
                    File.createTempFile(
                        "dpis-flutter-face-${tempCounter.incrementAndGet()}-",
                        ".ttf",
                    )
                }.getOrNull() ?: return@load null
            val written =
                runCatching {
                    FileOutputStream(standalone).use { it.write(faceBytes) }
                }.isSuccess
            if (!written) {
                standalone.delete()
                return@load null
            }
            if (loadCandidate(standalone, 0) != null) {
                Resolved(standalone, standalone)
            } else {
                standalone.delete()
                null
            }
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
