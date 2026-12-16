package io.github.kwensiu.dpis.config

import io.github.kwensiu.dpis.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DpisConfigStoreCompatibilityTest {
    @Test
    fun systemServerFacadeKeysStayAlignedWithConfigPreferenceKeys() {
        assertEquals(
            ConfigPreferenceKeys.SYSTEM_SERVER_HOOKS_ENABLED,
            DpisConfigStore.KEY_SYSTEM_SERVER_HOOKS_ENABLED,
        )
        assertEquals(
            ConfigPreferenceKeys.SYSTEM_SERVER_SAFE_MODE_ENABLED,
            DpisConfigStore.KEY_SYSTEM_SERVER_SAFE_MODE_ENABLED,
        )
    }


    @Test
    fun agentAdapterLabFlagsDefaultOffPersistIndependentlyAndReload() {
        val preferences = FakePrefs()
        val store = DpisConfigStore(preferences)

        assertFalse(store.isDebugAgentAdapterEnabled)
        assertFalse(store.isMcpAgentAdapterEnabled)

        assertTrue(store.setDebugAgentAdapterEnabled(true))
        assertTrue(store.isDebugAgentAdapterEnabled)
        assertFalse(store.isMcpAgentAdapterEnabled)

        assertTrue(store.setMcpAgentAdapterEnabled(true))
        assertTrue(store.isDebugAgentAdapterEnabled)
        assertTrue(store.isMcpAgentAdapterEnabled)

        val reloaded = DpisConfigStore(preferences)
        assertTrue(reloaded.isDebugAgentAdapterEnabled)
        assertTrue(reloaded.isMcpAgentAdapterEnabled)
    }
    @Test
    fun fallbackConstructorReadsSystemServerFlagsFromSecondaryPreferences() {
        val primary = FakePrefs()
        val fallback = FakePrefs()
        fallback.edit()
            .putBoolean(DpisConfigStore.KEY_SYSTEM_SERVER_HOOKS_ENABLED, false)
            .putBoolean(DpisConfigStore.KEY_SYSTEM_SERVER_SAFE_MODE_ENABLED, false)
            .commit()

        val store = DpisConfigStore(primary, fallback)

        assertFalse(store.isSystemServerHooksEnabled())
        assertFalse(store.isSystemServerSafeModeEnabled())
        assertFalse(store.hasSystemServerHooksEnabled())
        assertFalse(store.hasSystemServerSafeModeEnabled())
    }
}
