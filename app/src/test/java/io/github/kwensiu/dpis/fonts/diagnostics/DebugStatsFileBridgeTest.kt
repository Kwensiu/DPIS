package io.github.kwensiu.dpis.fonts.diagnostics

import io.github.kwensiu.dpis.FakePrefs
import java.io.File
import java.util.Properties
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DebugStatsFileBridgeTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun importIfNewerIgnoresOlderFileData() {
        val preferences = FakePrefs()
        preferences.edit()
            .putLong(DebugStatsStore.KEY_UPDATED_AT, 200L)
            .putString(DebugStatsStore.KEY_CHAIN_5S, "new")
            .apply()
        val properties = Properties().apply {
            setProperty(DebugStatsStore.EXTRA_UPDATED_AT, "100")
            setProperty(DebugStatsStore.EXTRA_CHAIN_5S, "old")
        }

        DebugStatsFileBridge.importIfNewer(preferences, properties)

        assertEquals(200L, preferences.getLong(DebugStatsStore.KEY_UPDATED_AT, 0L))
        assertEquals("new", preferences.getString(DebugStatsStore.KEY_CHAIN_5S, null))
    }

    @Test
    fun importIfNewerAppliesNewerFileData() {
        val preferences = FakePrefs()
        preferences.edit()
            .putLong(DebugStatsStore.KEY_UPDATED_AT, 100L)
            .putString(DebugStatsStore.KEY_CHAIN_5S, "old")
            .apply()
        val properties = Properties().apply {
            setProperty(DebugStatsStore.EXTRA_UPDATED_AT, "200")
            setProperty(DebugStatsStore.EXTRA_CHAIN_5S, "new")
            setProperty(DebugStatsStore.EXTRA_EVENT_TOTAL, "3")
        }

        DebugStatsFileBridge.importIfNewer(preferences, properties)

        assertEquals(200L, preferences.getLong(DebugStatsStore.KEY_UPDATED_AT, 0L))
        assertEquals("new", preferences.getString(DebugStatsStore.KEY_CHAIN_5S, null))
        assertEquals(3, preferences.getInt(DebugStatsStore.KEY_EVENT_TOTAL, 0))
    }

    @Test
    fun importIfNewerIgnoresMissingTimestamp() {
        val preferences = FakePrefs()
        preferences.edit()
            .putLong(DebugStatsStore.KEY_UPDATED_AT, 100L)
            .putString(DebugStatsStore.KEY_CHAIN_5S, "current")
            .apply()
        val properties = Properties().apply {
            setProperty(DebugStatsStore.EXTRA_CHAIN_5S, "missing timestamp")
        }

        DebugStatsFileBridge.importIfNewer(preferences, properties)

        assertEquals(100L, preferences.getLong(DebugStatsStore.KEY_UPDATED_AT, 0L))
        assertEquals("current", preferences.getString(DebugStatsStore.KEY_CHAIN_5S, null))
    }

    @Test
    fun resolveFileUsesAppSpecificExternalDir() {
        val externalFilesDir = temporaryFolder.newFolder("external-files")

        val file = DebugStatsFileBridge.resolveAppSpecificStatsFile(externalFilesDir)

        assertEquals(File(externalFilesDir, "font_debug_stats/font_debug_stats.properties"), file)
    }

    @Test
    fun importIfNewerReadsLegacyFileData() {
        val preferences = FakePrefs()
        val legacyFile = createStatsFile(
            temporaryFolder.newFolder("Downloads", "DPIS"),
            200L,
            "legacy",
        )

        DebugStatsFileBridge.importIfNewer(preferences, legacyFile)

        assertEquals(200L, preferences.getLong(DebugStatsStore.KEY_UPDATED_AT, 0L))
        assertEquals("legacy", preferences.getString(DebugStatsStore.KEY_CHAIN_5S, null))
    }

    private fun createStatsFile(directory: File, updatedAt: Long, chain5s: String): File {
        val file = File(directory, "font_debug_stats.properties")
        val properties = Properties().apply {
            setProperty(DebugStatsStore.EXTRA_UPDATED_AT, updatedAt.toString())
            setProperty(DebugStatsStore.EXTRA_CHAIN_5S, chain5s)
        }
        file.outputStream().use { properties.store(it, null) }
        return file
    }
}
