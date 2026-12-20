package io.github.kwensiu.dpis.fonts.diagnostics

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import org.junit.Assert.assertEquals
import org.junit.Test

class DebugDataDiagnosticsTest {
    @Test
    fun returnsScopeMissingWhenNoConfiguredTargets() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)

        assertEquals(
            DebugDataDiagnostics.NoDataReason.SCOPE_MISSING,
            DebugDataDiagnostics.resolveNoDataReason(store, prefs),
        )
    }

    @Test
    fun returnsNotInjectedWhenTargetsConfiguredButNoSignals() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        prefs.edit().putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, setOf("com.example.app")).commit()

        assertEquals(
            DebugDataDiagnostics.NoDataReason.NOT_INJECTED,
            DebugDataDiagnostics.resolveNoDataReason(store, prefs),
        )
    }

    @Test
    fun returnsNoEventsWhenViewportSignalExistsWithoutFontEvents() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        prefs.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, setOf("com.example.app"))
            .putString(DebugStatsStore.KEY_VIEWPORT_DEBUG_SUMMARY, "视口: 360dp -> 320dp")
            .commit()

        assertEquals(
            DebugDataDiagnostics.NoDataReason.NO_EVENTS,
            DebugDataDiagnostics.resolveNoDataReason(store, prefs),
        )
    }

    @Test
    fun returnsNoneWhenFontEventsExist() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        prefs.edit()
            .putStringSet(DpisConfigStore.KEY_TARGET_PACKAGES, setOf("com.example.app"))
            .putInt(DebugStatsStore.KEY_EVENT_TOTAL, 3)
            .commit()

        assertEquals(
            DebugDataDiagnostics.NoDataReason.NONE,
            DebugDataDiagnostics.resolveNoDataReason(store, prefs),
        )
    }
}
