package io.github.kwensiu.dpis.fonts.library.file

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Extracts one TTC member as a standalone SFNT so consumers without a face-index API retain it. */
object TtcFontFaceExtractor {
    private const val TTC_SIGNATURE = 0x74746366
    private const val SFNT_VERSION_TRUE_TYPE = 0x00010000
    private const val SFNT_SIGNATURE_OTTO = 0x4F54544F
    private const val SFNT_SIGNATURE_TRUE = 0x74727565
    private const val SFNT_SIGNATURE_TYPE1 = 0x74797031
    private const val HEAD_TAG = 0x68656164
    private const val CHECKSUM_MAGIC = 0xB1B0AFBA.toInt()
    private const val CHECKSUM_WORD_SIZE_BYTES = 4
    private const val CHECKSUM_WORD_SHIFT = 24
    private const val BYTE_MASK = 0xFF
    private const val ALIGNMENT_MASK = CHECKSUM_WORD_SIZE_BYTES - 1
    private const val ALIGNED_WORD_MASK = -CHECKSUM_WORD_SIZE_BYTES
    private const val UINT32_MASK = 0xFFFF_FFFFL
    private const val HEADER_SIZE = 12
    private const val TABLE_RECORD_SIZE = 16
    private const val CHECKSUM_ADJUSTMENT_OFFSET = 8

    data class Table(
        val tag: Int,
        val checksum: Int,
        val offset: Int,
        val length: Int,
    )

    /**
     * Returns standalone font bytes for [faceIndex], or null if the requested face is invalid.
     * Keep bounds checks in format order so malformed TTC input fails closed at its first invalid field.
     */
    @Suppress(
        "LongMethod",
        "CyclomaticComplexMethod",
        "ComplexCondition",
        "ReturnCount",
        "MagicNumber",
    )
    fun extract(
        collection: ByteArray,
        faceIndex: Int,
    ): ByteArray? {
        if (faceIndex < 0 || collection.size < HEADER_SIZE) return null
        val input = ByteBuffer.wrap(collection).order(ByteOrder.BIG_ENDIAN)
        if (input.int != TTC_SIGNATURE) return null
        input.int
        val faceCount = Integer.toUnsignedLong(input.int)
        if (faceCount == 0L) return null
        if (faceIndex.toLong() >= faceCount) return null
        val offsetsEnd = HEADER_SIZE.toLong() + faceCount * 4L
        if (offsetsEnd > collection.size) return null
        val directoryOffset = input.getInt(HEADER_SIZE + faceIndex * 4)
        if (
            directoryOffset < offsetsEnd ||
            directoryOffset > collection.size - HEADER_SIZE
        ) {
            return null
        }

        val sfnt =
            ByteBuffer
                .wrap(collection, directoryOffset, collection.size - directoryOffset)
                .slice()
                .order(ByteOrder.BIG_ENDIAN)
        val scaler = sfnt.int
        if (scaler != SFNT_VERSION_TRUE_TYPE && scaler != SFNT_SIGNATURE_OTTO &&
            scaler != SFNT_SIGNATURE_TRUE && scaler != SFNT_SIGNATURE_TYPE1
        ) {
            return null
        }
        val tableCount = sfnt.short.toInt() and 0xFFFF
        if (tableCount == 0) return null
        val directoryEnd =
            directoryOffset.toLong() + HEADER_SIZE + tableCount.toLong() * TABLE_RECORD_SIZE
        if (directoryEnd > collection.size) return null
        val tables = ArrayList<Table>(tableCount)
        repeat(tableCount) { index ->
            val record = directoryOffset + HEADER_SIZE + index * TABLE_RECORD_SIZE
            val tag = input.getInt(record)
            val checksum = input.getInt(record + 4)
            val tableOffset = input.getInt(record + 8)
            val length = input.getInt(record + 12)
            if (tableOffset < offsetsEnd || length < 0 ||
                tableOffset.toLong() + length.toLong() > collection.size
            ) {
                return null
            }
            tables += Table(tag, checksum, tableOffset, length)
        }
        val head = tables.firstOrNull { it.tag == HEAD_TAG } ?: return null
        if (head.length < CHECKSUM_ADJUSTMENT_OFFSET + 4) return null

        val outputOffsets = IntArray(tableCount)
        var outputLength = HEADER_SIZE + tableCount * TABLE_RECORD_SIZE
        tables.forEachIndexed { index, table ->
            val alignedOffset = (outputLength.toLong() + 3L) and -4L
            val nextLength = alignedOffset + table.length
            if (nextLength > Int.MAX_VALUE - 3L) return null
            outputOffsets[index] = alignedOffset.toInt()
            outputLength = nextLength.toInt()
        }
        val output = ByteArray(align4(outputLength))
        val result = ByteBuffer.wrap(output).order(ByteOrder.BIG_ENDIAN)
        result.putInt(0, scaler)
        result.putShort(4, tableCount.toShort())
        val powerOfTwo = Integer.highestOneBit(tableCount)
        result.putShort(6, (powerOfTwo * 16).toShort())
        result.putShort(8, Integer.numberOfTrailingZeros(powerOfTwo).toShort())
        result.putShort(10, (tableCount * 16 - powerOfTwo * 16).toShort())

        tables.forEachIndexed { index, table ->
            val record = HEADER_SIZE + index * TABLE_RECORD_SIZE
            result.putInt(record, table.tag)
            result.putInt(record + 4, table.checksum)
            result.putInt(record + 8, outputOffsets[index])
            result.putInt(record + 12, table.length)
            collection.copyInto(
                output,
                outputOffsets[index],
                table.offset,
                table.offset + table.length,
            )
        }
        val headIndex = tables.indexOf(head)
        val outputHead = outputOffsets[headIndex]
        result.putInt(outputHead + CHECKSUM_ADJUSTMENT_OFFSET, 0)
        val headChecksum = checksum(output.copyOfRange(outputHead, outputHead + head.length))
        result.putInt(HEADER_SIZE + headIndex * TABLE_RECORD_SIZE + 4, headChecksum)
        result.putInt(outputHead + CHECKSUM_ADJUSTMENT_OFFSET, CHECKSUM_MAGIC - checksum(output))
        return output
    }

    private fun align4(value: Int): Int = (value + ALIGNMENT_MASK) and ALIGNED_WORD_MASK

    private fun checksum(bytes: ByteArray): Int {
        var sum = 0L
        var index = 0
        while (index < bytes.size) {
            var word = 0L
            repeat(CHECKSUM_WORD_SIZE_BYTES) { shift ->
                if (index + shift < bytes.size) {
                    word = word or (
                        (bytes[index + shift].toLong() and BYTE_MASK.toLong()) shl
                            (CHECKSUM_WORD_SHIFT - shift * Byte.SIZE_BITS)
                    )
                }
            }
            sum = (sum + word) and UINT32_MASK
            index += CHECKSUM_WORD_SIZE_BYTES
        }
        return sum.toInt()
    }
}
