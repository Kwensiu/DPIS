package com.dpis.module.fonts.runtime

import com.dpis.module.fonts.library.model.SystemFontEntry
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
        val names = SystemFontRegistry.declaredFamilyNames(listOf(system), listOf(customization))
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
        val names = SystemFontRegistry.declaredFamilyNames(listOf(system), emptyList())
        assertEquals(setOf("base"), names)
        for (name in listOf("unknown", "missing-target", "self", "cycle-a", "cycle-b", "", " ", "empty-target")) {
            assertNull(
                SystemFontRegistry.loadFamily("system-family:$name", names) {
                    error("Unavailable family must not invoke the Typeface factory: $it")
                },
            )
        }
    }

    @Test
    fun namedFamilyRemainsAvailableWhenAnAliasWithTheSameNameIsInvalid() {
        val system =
            xml(
                """
                <familyset>
                    <family name="collision" />
                    <alias name="collision" to="missing" />
                </familyset>
                """.trimIndent(),
            )
        assertEquals(setOf("collision"), SystemFontRegistry.declaredFamilyNames(listOf(system), emptyList()))
    }

    @Test
    fun modernConfigReplacesLegacyNamesEvenWhenEmpty() {
        val legacy = xml("<familyset><family name=\"legacy\" /></familyset>")
        val modern = xml("<familyset><family name=\"modern\" /></familyset>")
        val empty = xml("<familyset />")
        assertEquals(setOf("modern"), SystemFontRegistry.declaredFamilyNames(listOf(modern, legacy), emptyList()))
        assertEquals(emptySet<String>(), SystemFontRegistry.declaredFamilyNames(listOf(empty, legacy), emptyList()))
    }

    @Test
    fun unreadableBrokenAndUnsupportedPrimaryConfigsFallBackWithoutLeakingPartialNames() {
        val legacy = xml("<familyset><family name=\"legacy\" /></familyset>")
        val broken = xml("<familyset><family name=\"partial\"></familyset>")
        val unsupported = xml("<other><family name=\"wrong\" /></other>")
        val missing = File(temporaryFolder.root, "does-not-exist.xml")
        for (preferred in listOf(missing, broken, unsupported)) {
            assertEquals(
                setOf("legacy"),
                SystemFontRegistry.declaredFamilyNames(listOf(preferred, legacy), emptyList()),
            )
        }
        assertEquals(emptySet<String>(), SystemFontRegistry.declaredFamilyNames(listOf(broken), emptyList()))
    }

    @Test
    fun brokenOverlayDoesNotDiscardOtherSourcesAndAliasesNeedNamedTargets() {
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
        assertEquals(
            setOf("oem", "cross", "duplicate"),
            SystemFontRegistry.declaredFamilyNames(listOf(system), listOf(brokenOverlay, oem)),
        )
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
        assertEquals(
            setOf("listed", "listed-alias"),
            SystemFontRegistry.declaredFamilyNames(emptyList(), listOf(customization)),
        )
    }

    private fun xml(contents: String): File = temporaryFolder.newFile().apply { writeText(contents) }
}
