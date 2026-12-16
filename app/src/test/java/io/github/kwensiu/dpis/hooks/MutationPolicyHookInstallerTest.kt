package io.github.kwensiu.dpis.hooks

import io.github.kwensiu.dpis.FakePrefs

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.runtime.systemserver.MutationPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MutationPolicyHookInstallerTest {
    @Test
    fun skipsSystemServerInstallerEntryWhenHooksDisabled() {
        val policy = createPolicy(true, false)

        assertFalse(
            MutationPolicy.shouldInstallSystemServerHooks(
                "android",
                "android",
                policy
            )
        )
    }

    @Test
    fun keepsLowRiskSystemServerEntryWhenSafetyModeEnabled() {
        val policy = createPolicy(true, true)

        assertTrue(
            MutationPolicy.shouldInstallSystemServerHooks(
                "android",
                "android",
                policy
            )
        )
    }

    @Test
    fun skipsRegularAppProcessesForSystemServerInstallerEntry() {
        val policy = createPolicy(false, true)

        assertFalse(
            MutationPolicy.shouldInstallSystemServerHooks(
                "com.max.xiaoheihe",
                "com.max.xiaoheihe",
                policy,
            ),
        )
    }

    private fun createPolicy(safeMode: Boolean, systemHooksEnabled: Boolean): HookRuntimePolicy {
        val store = DpisConfigStore(FakePrefs())
        store.setSystemServerSafeModeEnabled(safeMode)
        store.setSystemServerHooksEnabled(systemHooksEnabled)
        return HookRuntimePolicy.fromStore(store)
    }
}
