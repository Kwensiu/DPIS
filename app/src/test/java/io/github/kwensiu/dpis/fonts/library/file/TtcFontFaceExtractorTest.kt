package io.github.kwensiu.dpis.fonts.library.file

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TtcFontFaceExtractorTest {
    @Test
    fun extractsRequestedFaceAsStandaloneSfntAndRebuildsChecksumAdjustment() {
        val collection = ttc(byteArrayOf(0x11), byteArrayOf(0x22), byteArrayOf(0x33))

        val extracted = TtcFontFaceExtractor.extract(collection, 2)

        assertNotNull(extracted)
        extracted!!
        assertEquals(0x00010000, ByteBuffer.wrap(extracted).order(ByteOrder.BIG_ENDIAN).int)
        assertEquals(0x33.toByte(), extracted[28])
        assertEquals(0xB1B0AFBA.toInt(), checksum(extracted))
    }

    @Test
    fun rejectsNegativeAndOutOfRangeFacesInsteadOfSubstitutingFaceZero() {
        val collection = ttc(byteArrayOf(0x11), byteArrayOf(0x22))

        assertNull(TtcFontFaceExtractor.extract(collection, -1))
        assertNull(TtcFontFaceExtractor.extract(collection, 2))
    }

    @Test
    fun rejectsTruncatedHeadersAndTableRanges() {
        val collection = ttc(byteArrayOf(0x11))
        assertNull(TtcFontFaceExtractor.extract(collection.copyOf(15), 0))

        val corrupt = collection.copyOf()
        val sfntOffset = ByteBuffer.wrap(corrupt).order(ByteOrder.BIG_ENDIAN).getInt(12)
        ByteBuffer
            .wrap(corrupt)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(sfntOffset + 12 + 8, Int.MAX_VALUE)
        assertNull(TtcFontFaceExtractor.extract(corrupt, 0))
    }

    private fun ttc(vararg markers: ByteArray): ByteArray {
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

    private fun checksum(bytes: ByteArray): Int {
        var sum = 0L
        var offset = 0
        while (offset < bytes.size) {
            var word = 0L
            repeat(4) { index ->
                if (offset + index < bytes.size) {
                    word = word or ((bytes[offset + index].toLong() and 0xFF) shl (24 - index * 8))
                }
            }
            sum = (sum + word) and 0xFFFF_FFFFL
            offset += 4
        }
        return sum.toInt()
    }
}
