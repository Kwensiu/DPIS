package io.github.kwensiu.dpis.fonts.diagnostics

import android.content.Context
import io.github.kwensiu.dpis.FakePrefs
import org.junit.Assert.assertFalse
import org.junit.Test

class DebugStatsUpdateWriterTest {
    @Test
    fun applyExtrasIgnoresNullInput() {
        val preferences = FakePrefs()

        DebugStatsUpdateWriter.applyExtras(preferences, null)
        DebugStatsUpdateWriter.applyExtras(null as Context?, null)

        assertFalse(preferences.contains(DebugStatsStore.KEY_CHAIN_5S))
    }
}
