package com.dpis.module.fonts.library.file

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FlutterTypefaceAssetResolverTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun skipsBrokenCatalogAndBadOrEmptyPublishedCandidatesBeforeFirstLoadableFallback() {
        val catalog = candidate("catalog.ttf", byteArrayOf(1, 2, 3, 4))
        val broken = candidate("broken.ttf", byteArrayOf(4, 3, 2, 1))
        val empty = candidate("empty.otf", ByteArray(0))
        val valid = candidate("valid.ttf", byteArrayOf(0, 1, 0, 0, 9))
        val later = candidate("later.ttf", byteArrayOf(5))
        val attempted = mutableListOf<File>()

        val resolved =
            FlutterTypefaceAssetResolver.resolve(
                typefaceId = "font_f4",
                catalogFile = catalog,
                publishedCandidates = sequenceOf(broken, empty, valid, later),
            ) { file, _ ->
                attempted += file
                if (file == valid) Any() else null
            }

        assertNotNull(resolved)
        resolved!!.use { assertEquals(valid, it.file) }
        assertEquals(listOf(catalog, broken, empty, valid), attempted)
    }

    @Test
    fun rejectsEveryCandidateAndLeavesNoReplacementForOriginalFont() {
        val catalog = candidate("catalog.ttf", byteArrayOf(1))
        val published = candidate("published.otf", byteArrayOf(2))
        var attempts = 0

        val resolved =
            FlutterTypefaceAssetResolver.resolve(
                typefaceId = "font_f4",
                catalogFile = catalog,
                publishedCandidates = sequenceOf(published),
            ) { _, _ ->
                attempts++
                null
            }

        assertNull(resolved)
        assertEquals(2, attempts)
    }

    @Test
    fun selectedTtcFaceIdIsPreservedAcrossCatalogAndPublishedCandidates() {
        val twoFaces = candidate("two-faces.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val threeFaces =
            candidate(
                "three-faces.ttc",
                collection(byteArrayOf(0x10), byteArrayOf(0x20), byteArrayOf(0x30)),
            )
        val loadedIndices = mutableListOf<Int>()

        val resolved =
            FlutterTypefaceAssetResolver.resolve(
                typefaceId = "font_f4_ttc_2",
                catalogFile = twoFaces,
                publishedCandidates = sequenceOf(threeFaces),
            ) { file, index ->
                loadedIndices += index
                if ((file.readBytes()[28].toInt() and 0xFF) == 0x30) Any() else null
            }

        assertNotNull(resolved)
        resolved!!.use { result ->
            assertEquals(0x30, result.file.readBytes()[28].toInt() and 0xFF)
        }
        assertEquals(listOf(0), loadedIndices)
    }

    @Test
    fun overflowingRequestedFaceDoesNotUseFaceZero() {
        val collection = candidate("two-faces.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        var attempts = 0

        val resolved =
            FlutterTypefaceAssetResolver.resolve(
                typefaceId = "font_f4_ttc_2147483648",
                catalogFile = collection,
                publishedCandidates = sequenceOf(candidate("published.ttf", byteArrayOf(0, 1, 0, 0))),
            ) { _, _ ->
                attempts++
                Any()
            }

        assertNull(resolved)
        assertEquals(0, attempts)
    }

    @Test
    fun outOfRangeRequestedFaceDoesNotUseFaceZero() {
        val twoFaces = candidate("two-faces.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val seen = mutableListOf<Int>()

        val resolved =
            FlutterTypefaceAssetResolver.resolve(
                typefaceId = "font_f4_ttc_2",
                catalogFile = twoFaces,
                publishedCandidates = emptySequence(),
            ) { file, _ ->
                seen += file.readBytes()[28].toInt() and 0xFF
                Any()
            }

        assertNull(resolved)
        assertEquals(emptyList<Int>(), seen)
    }

    private fun candidate(
        name: String,
        bytes: ByteArray,
    ): File = File(temporaryFolder.root, name).apply { writeBytes(bytes) }

    private fun collection(vararg markers: ByteArray): ByteArray {
        val headerSize = 12 + markers.size * 4
        val sfntSize = 12 + 16 + 12
        val output = ByteArray(headerSize + sfntSize * markers.size)
        val buffer = ByteBuffer.wrap(output).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(0, 0x74746366)
        buffer.putInt(4, 0x00010000)
        buffer.putInt(8, markers.size)
        markers.forEachIndexed { index, marker ->
            val sfntOffset = headerSize + sfntSize * index
            buffer.putInt(12 + index * 4, sfntOffset)
            buffer.putInt(sfntOffset, 0x00010000)
            buffer.putShort(sfntOffset + 4, 1)
            buffer.putShort(sfntOffset + 6, 16)
            buffer.putShort(sfntOffset + 8, 0)
            buffer.putShort(sfntOffset + 10, 0)
            val record = sfntOffset + 12
            buffer.putInt(record, 0x68656164)
            buffer.putInt(record + 4, 0)
            buffer.putInt(record + 8, sfntOffset + 28)
            buffer.putInt(record + 12, 12)
            output[sfntOffset + 28] = marker.single()
        }
        return output
    }
}
