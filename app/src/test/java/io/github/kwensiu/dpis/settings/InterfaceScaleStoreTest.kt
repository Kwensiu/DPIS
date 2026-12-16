package io.github.kwensiu.dpis.settings

import io.github.kwensiu.dpis.FakePrefs

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.settings.AppUiScaleManager
import io.github.kwensiu.dpis.settings.InterfaceScaleStore
import org.junit.Assert.assertEquals
import org.junit.Test

class InterfaceScaleStoreTest {
    @Test
    fun readsLegacyValueOnlyUntilDedicatedPreferenceExists() {
        val preferences = FakePrefs()
        val legacyPreferences = FakePrefs()
        legacyPreferences.edit()
            .putInt(DpisConfigStore.KEY_INTERFACE_SCALE_PERCENT, 60)
            .commit()
        val store = InterfaceScaleStore(preferences, legacyPreferences)

        assertEquals(60, store.percent)

        store.setPercent(100)

        assertEquals(100, store.percent)
        assertEquals(60, legacyPreferences.getInt(DpisConfigStore.KEY_INTERFACE_SCALE_PERCENT, 0))
    }

    @Test
    fun clampsStoredPercent() {
        val store = InterfaceScaleStore(FakePrefs(), FakePrefs())

        store.setPercent(10)
        assertEquals(AppUiScaleManager.MIN_SCALE_PERCENT, store.percent)

        store.setPercent(500)
        assertEquals(AppUiScaleManager.MAX_SCALE_PERCENT, store.percent)
    }

    @Test
    fun defaultsWhenNeitherPreferenceExists() {
        val store = InterfaceScaleStore(FakePrefs(), null)
        assertEquals(AppUiScaleManager.DEFAULT_SCALE_PERCENT, store.percent)
        assertEquals(false, store.hasExplicitPercent)
    }

    @Test
    fun emptyLegacyPreferencesFallBackToDefault() {
        val store = InterfaceScaleStore(FakePrefs(), FakePrefs())
        assertEquals(AppUiScaleManager.DEFAULT_SCALE_PERCENT, store.percent)
        assertEquals(false, store.hasExplicitPercent)
    }

    @Test
    fun treatsLegacyValueAsExplicitUntilDedicatedPreferenceExists() {
        val legacyPreferences = FakePrefs()
        legacyPreferences.edit()
            .putInt(DpisConfigStore.KEY_INTERFACE_SCALE_PERCENT, 80)
            .commit()
        val store = InterfaceScaleStore(FakePrefs(), legacyPreferences)

        assertEquals(true, store.hasExplicitPercent)
        assertEquals(80, store.percent)
    }
}
