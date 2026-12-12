package com.dpis.module.fonts.library.store

import com.dpis.module.FakePrefs
import com.dpis.module.fonts.runtime.SystemFontRegistry
import com.dpis.module.templates.TemplateTypefaceResolver
import java.io.File
import org.junit.Assert.assertEquals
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
    fun resolvesDeclaredSystemFamiliesAndAliasesWithoutImportedFile() {
        val resolver =
            resolverFromConfig(
                """
                <familyset>
                    <family name="sans-serif"><font>Regular.ttf</font></family>
                    <family-list name="modern-family"><family><font>Modern.ttf</font></family></family-list>
                    <alias name="system-alias" to="sans-serif" />
                </familyset>
                """.trimIndent(),
            )

        for (family in listOf("sans-serif", "modern-family", "system-alias")) {
            val id = "system-family:$family"
            val status = resolver.resolve(id)

            assertFalse(id, status.missing)
            assertTrue(id, status.resolved())
            assertEquals(id, status.typefaceId)
            assertNotNull(status.displayName)
        }
    }

    @Test
    fun reportsUnknownFamilyAndInvalidAliasMissingWithoutChangingStoredId() {
        val resolver =
            resolverFromConfig(
                """
                <familyset>
                    <family name="sans-serif"><font>Regular.ttf</font></family>
                    <alias name="invalid-alias" to="not-installed" />
                </familyset>
                """.trimIndent(),
            )

        for (family in listOf("not-installed", "invalid-alias")) {
            val id = "system-family:$family"
            val status = resolver.resolve(id)

            assertTrue(id, status.missing)
            assertFalse(id, status.resolved())
            assertEquals(id, status.typefaceId)
        }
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

    private fun resolverFromConfig(xml: String): TemplateTypefaceResolver {
        val config = temporaryFolder.newFile().apply { writeText(xml) }
        val families = SystemFontRegistry.declaredFamilyNames(listOf(config), emptyList())
        val provider =
            object : TemplateTypefaceResolver.SystemTypefaceProvider {
                override fun canLoad(typefaceId: String?): Boolean =
                    SystemFontRegistry.loadFamily(
                        typefaceId,
                        families,
                    ) { it } != null

                override fun displayName(typefaceId: String?): String? = typefaceId
            }
        return TemplateTypefaceResolver(
            { error("System family must not fall back to the imported font library") },
            provider,
        )
    }
}
