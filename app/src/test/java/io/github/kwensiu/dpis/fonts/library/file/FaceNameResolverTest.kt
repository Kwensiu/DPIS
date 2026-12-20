package io.github.kwensiu.dpis.fonts.library.file

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.library.model.FileKind
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FaceNameResolverTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun resolvesEmbeddedTtcFamilyAndStyle() {
        val file = temporaryFolder.newFile("Named.ttc")
        file.writeBytes(namedTtc("Irianis ADF Std", "Bold Italic"))

        assertEquals("Irianis ADF Std Bold Italic", FaceNameResolver.resolveTtcFaceLabel(file, 0, "Named (TTC 0)"))
    }

    @Test
    fun keepsFallbackWhenNameTableCannotBeRead() {
        val file = temporaryFolder.newFile("Unnamed.ttc")
        file.writeBytes(byteArrayOf('t'.code.toByte(), 't'.code.toByte(), 'c'.code.toByte(), 'f'.code.toByte()))

        assertEquals("Unnamed (TTC 0)", FaceNameResolver.resolveTtcFaceLabel(file, 0, "Unnamed (TTC 0)"))
    }

    @Test
    fun storesCollectionAliasSeparatelyFromEmbeddedFaceLabel() {
        val file = temporaryFolder.newFile("Named.ttc").apply {
            writeBytes(namedTtc("Irianis ADF Std", "Bold Italic"))
        }
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))

        val faces = store.registerCopiedFontFaces(
            file,
            "Named.ttc",
            "My collection",
            FileKind.TTC,
            listOf(0),
            1234L,
        )

        assertEquals("Irianis ADF Std Bold Italic", faces[0].displayName)
        assertEquals("My collection", faces[0].collectionDisplayName)
    }

    private fun namedTtc(family: String, style: String): ByteArray {
        val familyBytes = family.toByteArray(StandardCharsets.UTF_16BE)
        val styleBytes = style.toByteArray(StandardCharsets.UTF_16BE)
        val nameTableLength = 6 + 2 * 12 + familyBytes.size + styleBytes.size
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeInt(0x74746366)
            output.writeInt(0x00010000)
            output.writeInt(1)
            output.writeInt(16)

            output.writeInt(0x00010000)
            output.writeShort(1)
            output.writeShort(0)
            output.writeShort(0)
            output.writeShort(0)
            output.writeInt(0x6E616D65)
            output.writeInt(0)
            output.writeInt(44)
            output.writeInt(nameTableLength)

            output.writeShort(0)
            output.writeShort(2)
            output.writeShort(30)
            writeNameRecord(output, 1, familyBytes.size, 0)
            writeNameRecord(output, 2, styleBytes.size, familyBytes.size)
            output.write(familyBytes)
            output.write(styleBytes)
        }
        return bytes.toByteArray()
    }

    private fun writeNameRecord(output: DataOutputStream, nameId: Int, length: Int, offset: Int) {
        output.writeShort(3)
        output.writeShort(1)
        output.writeShort(0x0409)
        output.writeShort(nameId)
        output.writeShort(length)
        output.writeShort(offset)
    }
}
