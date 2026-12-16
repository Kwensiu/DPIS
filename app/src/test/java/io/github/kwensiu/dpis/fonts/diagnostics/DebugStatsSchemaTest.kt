package io.github.kwensiu.dpis.fonts.diagnostics

import io.github.kwensiu.dpis.FakePrefs
import java.util.Properties
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugStatsSchemaTest {
    @Test
    fun statsKeyForResolvesModeAndWindow() {
        assertEquals(DebugStatsStore.KEY_CHAIN_5S, DebugStatsSchema.statsKeyFor(DebugStatsStore.MODE_CHAIN, DebugStatsStore.WINDOW_5S))
        assertEquals(DebugStatsStore.KEY_CHAIN_30S, DebugStatsSchema.statsKeyFor(DebugStatsStore.MODE_CHAIN, DebugStatsStore.WINDOW_30S))
        assertEquals(DebugStatsStore.KEY_CHAIN_ALL, DebugStatsSchema.statsKeyFor(DebugStatsStore.MODE_CHAIN, DebugStatsStore.WINDOW_ALL))
        assertEquals(DebugStatsStore.KEY_CHAIN_VIEW_5S, DebugStatsSchema.statsKeyFor(DebugStatsStore.MODE_CHAIN_VIEW, DebugStatsStore.WINDOW_5S))
        assertEquals(DebugStatsStore.KEY_CHAIN_VIEW_30S, DebugStatsSchema.statsKeyFor(DebugStatsStore.MODE_CHAIN_VIEW, DebugStatsStore.WINDOW_30S))
        assertEquals(DebugStatsStore.KEY_CHAIN_VIEW_ALL, DebugStatsSchema.statsKeyFor(DebugStatsStore.MODE_CHAIN_VIEW, DebugStatsStore.WINDOW_ALL))
    }

    @Test
    fun copiesPropertiesToPreferenceSchema() {
        val properties = Properties().apply {
            setProperty(DebugStatsStore.EXTRA_CHAIN_VIEW_30S, "view")
            setProperty(DebugStatsStore.EXTRA_EVENT_TOTAL, "5")
            setProperty(DebugStatsStore.EXTRA_UPDATED_AT, "123")
        }
        val preferences = FakePrefs()
        val editor = preferences.edit()

        DebugStatsSchema.copyPropertiesToPreferences(properties, editor)
        editor.apply()

        assertEquals("view", preferences.getString(DebugStatsStore.KEY_CHAIN_VIEW_30S, null))
        assertEquals(5, preferences.getInt(DebugStatsStore.KEY_EVENT_TOTAL, 0))
        assertEquals(123L, preferences.getLong(DebugStatsStore.KEY_UPDATED_AT, 0L))
    }

    @Test
    fun removesAllPersistedStatsFields() {
        val preferences = FakePrefs()
        preferences.edit()
            .putString(DebugStatsStore.KEY_CHAIN_5S, "chain")
            .putString(DebugStatsStore.KEY_UNIT_BREAKDOWN_5S, "unit")
            .putString(DebugStatsStore.KEY_VIEWPORT_DEBUG_SUMMARY, "viewport")
            .putInt(DebugStatsStore.KEY_EVENT_TOTAL, 1)
            .putLong(DebugStatsStore.KEY_UPDATED_AT, 2L)
            .commit()
        val editor = preferences.edit()

        DebugStatsSchema.removeStats(editor)
        editor.apply()

        assertFalse(preferences.contains(DebugStatsStore.KEY_CHAIN_5S))
        assertFalse(preferences.contains(DebugStatsStore.KEY_UNIT_BREAKDOWN_5S))
        assertFalse(preferences.contains(DebugStatsStore.KEY_VIEWPORT_DEBUG_SUMMARY))
        assertFalse(preferences.contains(DebugStatsStore.KEY_EVENT_TOTAL))
        assertFalse(preferences.contains(DebugStatsStore.KEY_UPDATED_AT))
    }

    @Test
    fun signalChecksUseSharedSentinels() {
        assertFalse(DebugStatsSchema.isNonEmptyStatsText(""))
        assertFalse(DebugStatsSchema.isNonEmptyStatsText(" 暂无数据 "))
        assertTrue(DebugStatsSchema.isNonEmptyStatsText("1 text-size-unit-0"))
        assertFalse(DebugStatsSchema.isViewportSignal(""))
        assertFalse(DebugStatsSchema.isViewportSignal(" 视口: 暂无 "))
        assertTrue(DebugStatsSchema.isViewportSignal("视口 com.example | system"))
    }
}
