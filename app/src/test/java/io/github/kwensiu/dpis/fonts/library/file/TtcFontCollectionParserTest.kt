package io.github.kwensiu.dpis.fonts.library.file

import io.github.kwensiu.dpis.fonts.library.model.FileKind
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TtcFontCollectionParserTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun parsesValidTtcHeader() {
        val file = writeTtc(0x00010000, 48, 96)
        val result = TtcFontCollectionParser.parse(file)

        assertTrue(result.valid)
        assertEquals(0x00010000, result.version)
        assertEquals(listOf(48L, 96L), result.offsets)
    }

    @Test
    fun rejectsNonTtcSignature() {
        val file = temporaryFolder.newFile("Example.ttf").apply {
            writeBytes(byteArrayOf(0x00, 0x01, 0x00, 0x00))
        }

        assertFalse(TtcFontCollectionParser.parse(file).valid)
    }

    @Test
    fun rejectsZeroFaceCount() {
        val file = writeRawHeader(0x74746366, 0x00010000, 0)

        assertFalse(TtcFontCollectionParser.parse(file).valid)
    }

    @Test
    fun rejectsOversizedFaceCount() {
        val file = writeRawHeader(0x74746366, 0x00010000, 129)

        assertFalse(TtcFontCollectionParser.parse(file).valid)
    }

    @Test
    fun rejectsOffsetsOutsideFile() {
        val file = writeRawTtcWithOffsets(0x00010000, 4096)

        assertFalse(TtcFontCollectionParser.parse(file).valid)
    }

    @Test
    fun inspectorClassifiesRenamedTtcBySignature() {
        val file = writeTtcNamed("Renamed.ttf", 0x00010000, 48)
        val result = FileInspector.inspect(file)

        assertEquals(FileKind.TTC, result.kind)
        assertTrue(result.ttc.valid)
        assertEquals(listOf(48L), result.ttc.offsets)
    }

    @Test
    fun inspectorClassifiesOpenTypeBySignature() {
        val file = temporaryFolder.newFile("Example.bin").apply {
            writeBytes(byteArrayOf('O'.code.toByte(), 'T'.code.toByte(), 'T'.code.toByte(), 'O'.code.toByte(), 0, 0, 0, 0))
        }

        assertEquals(FileKind.OTF, FileInspector.inspect(file).kind)
    }

    private fun writeTtc(version: Int, vararg offsets: Long) = writeTtcNamed("Collection.ttc", version, *offsets)

    private fun writeTtcNamed(name: String, version: Int, vararg offsets: Long): File {
        val file = temporaryFolder.newFile(name)
        val size = maxOf(128L, (offsets.maxOrNull() ?: 0L) + 16L).toInt()
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(0x74746366)
        buffer.putInt(version)
        buffer.putInt(offsets.size)
        offsets.forEach { buffer.putInt(it.toInt()) }
        file.outputStream().use { it.write(buffer.array()) }
        return file
    }

    private fun writeRawHeader(signature: Int, version: Int, count: Int): File {
        val file = temporaryFolder.newFile("Broken.ttc")
        val buffer = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(signature)
        buffer.putInt(version)
        buffer.putInt(count)
        file.outputStream().use { it.write(buffer.array()) }
        return file
    }

    private fun writeRawTtcWithOffsets(version: Int, vararg offsets: Long): File {
        val file = temporaryFolder.newFile("BrokenOffset.ttc")
        val buffer = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(0x74746366)
        buffer.putInt(version)
        buffer.putInt(offsets.size)
        offsets.forEach { buffer.putInt(it.toInt()) }
        file.outputStream().use { it.write(buffer.array()) }
        return file
    }
}
