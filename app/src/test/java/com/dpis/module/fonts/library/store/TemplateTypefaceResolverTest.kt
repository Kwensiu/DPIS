package com.dpis.module.fonts.library.store

import com.dpis.module.FakePrefs
import com.dpis.module.templates.TemplateTypefaceResolver
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TemplateTypefaceResolverTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun resolvesKnownSystemFontIdWithoutImportedFile() {
        val systemFontId = "system-family:sans-serif"
        val status = TemplateTypefaceResolver(
            { _: String? -> null },
            FakeSystemTypefaceProvider(systemFontId, "Sans Serif"),
        ).resolve(systemFontId)

        assertFalse(status.missing)
        assertNotNull(status.displayName)
    }

    @Test
    fun reportsStaleSystemFontIdMissing() {
        val staleSystemFontId = "system-font:not-present-on-this-device"
        val status = TemplateTypefaceResolver({ _: String? -> null }).resolve(staleSystemFontId)

        assertTrue(status.missing)
        assertTrue(staleSystemFontId.isNotBlank())
    }

    @Test
    fun resolvesImportedFontOnlyWhenStoredFileExists() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(writeFile("Example.ttf", "fake-font-data"), "Example.ttf", 1234L)

        val status = TemplateTypefaceResolver(TemplateTypefaceResolver.importedFrom(store)).resolve(entry.id)

        assertFalse(status.missing)
        assertNotNull(status.displayName)
    }

    @Test
    fun reportsImportedFontMissingWhenOnlyMetadataRemains() {
        val store = LibraryStore(FakePrefs(), temporaryFolder.newFolder("fonts"))
        val entry = store.registerCopiedFont(writeFile("Gone.ttf", "fake-font-data"), "Gone.ttf", 1234L)
        assertTrue(File(checkNotNull(entry.storedPath)).delete())

        val status = TemplateTypefaceResolver(TemplateTypefaceResolver.importedFrom(store)).resolve(entry.id)

        assertTrue(status.missing)
        assertTrue(checkNotNull(entry.id).isNotBlank())
    }

    private fun writeFile(name: String, content: String): File =
        temporaryFolder.newFile(name).apply { writeText(content) }

    private class FakeSystemTypefaceProvider(
        private val loadableId: String,
        private val displayNameValue: String,
    ) : TemplateTypefaceResolver.SystemTypefaceProvider {
        override fun canLoad(typefaceId: String?) = loadableId == typefaceId
        override fun displayName(typefaceId: String?) = displayNameValue
    }
}
