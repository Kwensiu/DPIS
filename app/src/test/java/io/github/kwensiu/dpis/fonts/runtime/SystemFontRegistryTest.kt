package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.fonts.library.model.SystemFontEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SystemFontRegistryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun buildsStableShortSystemFontIds() {
        val id = checkNotNull(SystemFontRegistry.buildFontIdForTest("/system/fonts/Roboto-Regular.ttf", 2))

        assertTrue(SystemFontRegistry.isSystemFontId(id))
        assertEquals(SystemFontRegistry.buildFontIdForTest("/system/fonts/Roboto-Regular.ttf", 2), id)
        assertTrue(id.length <= 32)
    }

    @Test
    fun rejectsInvalidSystemFontIds() {
        assertFalse(SystemFontRegistry.isSystemFontId("font_abcd"))
        assertNull(SystemFontRegistry.buildFontIdForTest(null, 0))
        assertNull(SystemFontRegistry.buildFontIdForTest("", 0))
        assertNull(SystemFontRegistry.buildFontIdForTest("/system/fonts/Roboto-Regular.ttf", -1))
    }

    @Test
    fun buildsSystemFamilyIds() {
        val id = SystemFontRegistry.buildFamilyIdForTest("sans-serif-condensed")

        assertEquals("system-family:sans-serif-condensed", id)
        assertTrue(SystemFontRegistry.isSystemFontId(id))
    }

    @Test
    fun recommendedFontsOnlyIncludeDeclaredFamiliesInOrder() {
        val entries: List<SystemFontEntry> = SystemFontRegistry.listRecommendedFontsForTest(
            linkedSetOf("monospace", "sans-serif", "missing", "roboto-flex"),
        )

        assertEquals(3, entries.size)
        assertEquals("system-family:sans-serif", entries[0].id())
        assertEquals("system-family:monospace", entries[1].id())
        assertEquals("system-family:roboto-flex", entries[2].id())
    }

    @Test
    fun recognizesNamedFamiliesListsAndValidAliases() {
        val system =
            xml(
                """
                <familyset>
                    <family name="base"><font>Regular.ttf</font></family>
                    <family-list name="list"><family><font>List.ttf</font></family></family-list>
                    <alias name="alias" to="base" />
                </familyset>
                """.trimIndent(),
            )
        val customization =
            xml(
                """
                <fonts-modification>
                    <family customizationType="new-named-family" name="oem" />
                    <alias name="oem-alias" to="oem" />
                </fonts-modification>
                """.trimIndent(),
            )
        val names = SystemFontRegistry.declaredFamilyNames(listOf(system), listOf(customization), sdkInt = 32)
        assertEquals(setOf("base", "list", "oem", "alias", "oem-alias"), names)
        val created = mutableListOf<String>()
        for (family in listOf("base", "list", "alias", "oem-alias")) {
            assertEquals(
                family,
                SystemFontRegistry.loadFamily("system-family:$family", names) {
                    created += it
                    it
                },
            )
        }
        assertEquals(listOf("base", "list", "alias", "oem-alias"), created)
    }

    @Test
    fun resolvesOnlyPreviouslyDeclaredAliasTargetsBeforeApi32() {
        val system =
            xml(
                """
                <familyset>
                    <family name="base" />
                    <alias name="b" to="base" />
                    <alias name="a" to="b" />
                    <alias name="forward-a" to="forward-b" />
                    <alias name="forward-b" to="base" />
                </familyset>
                """.trimIndent(),
            )
        for (sdk in listOf(26, 28, 29, 31, 32)) {
            val directNames = setOf("base", "b", "forward-b")
            val expected = if (sdk < 32) directNames + "a" else directNames
            assertEquals(
                "API $sdk",
                expected,
                SystemFontRegistry.declaredFamilyNames(listOf(system), emptyList(), sdkInt = sdk),
            )
        }
    }

    @Test
    fun resolvesCustomizationAliasesBeforeSystemAliases() {
        val system =
            xml(
                """
                <familyset>
                    <family name="base" />
                    <alias name="system-chain" to="oem-first" />
                    <alias name="system-direct" to="base" />
                </familyset>
                """.trimIndent(),
            )
        val customization =
            xml(
                """
                <fonts-modification>
                    <alias name="oem-first" to="base" />
                    <alias name="oem-forward" to="system-direct" />
                </fonts-modification>
                """.trimIndent(),
            )
        for (sdk in listOf(26, 28, 29, 31, 32)) {
            val directNames = setOf("base", "oem-first", "system-direct")
            val expected = if (sdk < 32) directNames + "system-chain" else directNames
            assertEquals(
                "API $sdk",
                expected,
                SystemFontRegistry.declaredFamilyNames(listOf(system), listOf(customization), sdkInt = sdk),
            )
        }
    }

    @Test
    fun rejectsUnknownEmptyAndInvalidAliasTargetsBeforeFactory() {
        val system =
            xml(
                """
                <familyset>
                    <family name="base" />
                    <alias name="missing-target" to="unknown" />
                    <alias name="self" to="self" />
                    <alias name="cycle-a" to="cycle-b" />
                    <alias name="cycle-b" to="cycle-a" />
                    <alias name="" to="base" />
                    <alias name="empty-target" to=" " />
                </familyset>
                """.trimIndent(),
            )
        val unavailable = listOf("unknown", "missing-target", "self", "cycle-a", "cycle-b", "", " ", "empty-target")
        for (sdk in listOf(26, 28, 29, 31, 32)) {
            val names = SystemFontRegistry.declaredFamilyNames(listOf(system), emptyList(), sdkInt = sdk)
            assertEquals("API $sdk", setOf("base"), names)
            for (name in unavailable) {
                assertNull(
                    "API $sdk: $name",
                    SystemFontRegistry.loadFamily("system-family:$name", names) {
                        error("API $sdk: unavailable family must not invoke the Typeface factory: $it")
                    },
                )
            }
        }
    }

    @Test
    fun invalidAliasCollisionOnlyRemovesNamedFamilyBeforeApi29() {
        val system =
            xml(
                """
                <familyset>
                    <family name="collision" />
                    <alias name="before" to="collision" />
                    <alias name="collision" to="missing" />
                    <alias name="after" to="collision" />
                </familyset>
                """.trimIndent(),
            )
        for (sdk in listOf(26, 28, 29, 31, 32)) {
            val expected = if (sdk < 29) setOf("before") else setOf("collision", "before", "after")
            assertEquals(
                "API $sdk",
                expected,
                SystemFontRegistry.declaredFamilyNames(listOf(system), emptyList(), sdkInt = sdk),
            )
        }
    }

    @Test
    fun invalidDuplicateOnlyRemovesPreviouslyResolvedAliasBeforeApi29() {
        val system =
            xml(
                """
                <familyset>
                    <family name="base" />
                    <family name="collision" />
                    <alias name="collision" to="base" />
                    <alias name="first" to="collision" />
                    <alias name="chain" to="first" />
                    <alias name="collision" to="missing" />
                    <alias name="first" to="missing" />
                    <alias name="after" to="first" />
                </familyset>
                """.trimIndent(),
            )
        for (sdk in listOf(26, 28, 29, 31, 32)) {
            val expected =
                when {
                    sdk < 29 -> setOf("base", "chain")
                    sdk < 32 -> setOf("base", "collision", "first", "chain", "after")
                    else -> setOf("base", "collision", "first")
                }
            assertEquals(
                "API $sdk",
                expected,
                SystemFontRegistry.declaredFamilyNames(listOf(system), emptyList(), sdkInt = sdk),
            )
        }
    }

    @Test
    fun modernConfigReplacesLegacyNamesEvenWhenEmpty() {
        val legacy = xml("<familyset><family name=\"legacy\" /></familyset>")
        val modern = xml("<familyset><family name=\"modern\" /></familyset>")
        val empty = xml("<familyset />")
        for (sdk in listOf(26, 31, 32)) {
            assertEquals(
                "API $sdk",
                setOf("modern"),
                SystemFontRegistry.declaredFamilyNames(listOf(modern, legacy), emptyList(), sdkInt = sdk),
            )
            assertEquals(
                "API $sdk",
                emptySet<String>(),
                SystemFontRegistry.declaredFamilyNames(listOf(empty, legacy), emptyList(), sdkInt = sdk),
            )
        }
    }

    @Test
    fun unreadableBrokenAndUnsupportedPrimaryConfigsFallBackWithoutLeakingPartialNames() {
        val legacy = xml("<familyset><family name=\"legacy\" /></familyset>")
        val broken = xml("<familyset><family name=\"partial\"></familyset>")
        val unsupported = xml("<other><family name=\"wrong\" /></other>")
        val missing = File(temporaryFolder.root, "does-not-exist.xml")
        for (sdk in listOf(26, 31, 32)) {
            for (preferred in listOf(missing, broken, unsupported)) {
                assertEquals(
                    "API $sdk: ${preferred.name}",
                    setOf("legacy"),
                    SystemFontRegistry.declaredFamilyNames(listOf(preferred, legacy), emptyList(), sdkInt = sdk),
                )
            }
            assertEquals(
                "API $sdk",
                emptySet<String>(),
                SystemFontRegistry.declaredFamilyNames(listOf(broken), emptyList(), sdkInt = sdk),
            )
        }
    }

    @Test
    fun brokenOverlayDoesNotDiscardOtherSources() {
        val system =
            xml(
                """
                <familyset>
                    <alias name="cross" to="oem" />
                    <alias name="chain" to="cross" />
                    <alias name="duplicate" to="oem" />
                </familyset>
                """.trimIndent(),
            )
        val brokenOverlay = xml("<fonts-modification><family name=\"partial\"></fonts-modification>")
        val oem =
            xml(
                """
                <fonts-modification>
                    <family customizationType="new-named-family" name="oem" />
                    <alias name="duplicate" to="missing" />
                </fonts-modification>
                """.trimIndent(),
            )
        for (sdk in listOf(26, 31, 32)) {
            val directNames = setOf("oem", "cross", "duplicate")
            val expected = if (sdk < 32) directNames + "chain" else directNames
            assertEquals(
                "API $sdk",
                expected,
                SystemFontRegistry.declaredFamilyNames(listOf(system), listOf(brokenOverlay, oem), sdkInt = sdk),
            )
        }
    }

    @Test
    fun customizationIncludesNamedListsButNotFallbackOrNestedFamilyNames() {
        val customization =
            xml(
                """
                <fonts-modification>
                    <family-list customizationType="new-named-family" name="listed">
                        <family name="nested"><font>Regular.ttf</font></family>
                    </family-list>
                    <family customizationType="fallback" name="ignored" />
                    <family name="not-a-customization" />
                    <family customizationType="new-named-family" name=" " />
                    <alias name="listed-alias" to="listed" />
                    <alias name="nested-alias" to="nested" />
                </fonts-modification>
                """.trimIndent(),
            )
        for (sdk in listOf(26, 31, 32)) {
            assertEquals(
                "API $sdk",
                setOf("listed", "listed-alias"),
                SystemFontRegistry.declaredFamilyNames(emptyList(), listOf(customization), sdkInt = sdk),
            )
        }
    }

    private fun xml(contents: String): File = temporaryFolder.newFile().apply { writeText(contents) }
}
