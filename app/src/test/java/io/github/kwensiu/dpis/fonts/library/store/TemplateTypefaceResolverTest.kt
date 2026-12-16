package io.github.kwensiu.dpis.fonts.library.store

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.runtime.SystemFontRegistry
import io.github.kwensiu.dpis.templates.TemplateTypefaceResolver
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
                32,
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
                32,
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
    fun resolvesOrderedAliasChainsOnlyOnPlatformsThatAcceptThem() {
        val config =
            """
            <familyset>
                <family name="base" />
                <alias name="prior" to="base" />
                <alias name="chain" to="prior" />
                <alias name="forward" to="later" />
                <alias name="later" to="base" />
                <alias name="dangling" to="missing" />
                <alias name="invalid-chain" to="dangling" />
                <alias name="self" to="self" />
                <alias name="cycle-a" to="cycle-b" />
                <alias name="cycle-b" to="cycle-a" />
            </familyset>
            """.trimIndent()
        for (sdkInt in listOf(26, 31, 32)) {
            val resolver = resolverFromConfig(config, sdkInt)
            val chain = resolver.resolve("system-family:chain")
            assertEquals("API $sdkInt", sdkInt >= 32, chain.missing)
            assertEquals("API $sdkInt", sdkInt < 32, chain.resolved())
            assertEquals("system-family:chain", chain.typefaceId)
            for (family in listOf("forward", "dangling", "invalid-chain", "self", "cycle-a", "cycle-b")) {
                val id = "system-family:$family"
                val status = resolver.resolve(id)
                assertTrue("API $sdkInt: $id", status.missing)
                assertFalse("API $sdkInt: $id", status.resolved())
                assertEquals(id, status.typefaceId)
            }
        }
    }

    @Test
    fun reportsLegacyAliasCollisionMissingWithoutChangingSavedSelection() {
        val config =
            """
            <familyset>
                <family name="base" />
                <alias name="base" to="missing" />
            </familyset>
            """.trimIndent()
        for (sdkInt in listOf(26, 28, 29, 31, 32)) {
            val id = "system-family:base"
            val status = resolverFromConfig(config, sdkInt).resolve(id)
            assertEquals("API $sdkInt", sdkInt < 29, status.missing)
            assertEquals("API $sdkInt", sdkInt >= 29, status.resolved())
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

    private fun resolverFromConfig(
        xml: String,
        sdkInt: Int,
    ): TemplateTypefaceResolver {
        val config = temporaryFolder.newFile().apply { writeText(xml) }
        val families = SystemFontRegistry.declaredFamilyNames(listOf(config), emptyList(), sdkInt)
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
