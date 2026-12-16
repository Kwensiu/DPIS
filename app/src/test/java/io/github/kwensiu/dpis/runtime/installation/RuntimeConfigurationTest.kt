package io.github.kwensiu.dpis.runtime.installation

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.SystemScopeCoordinator
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import java.lang.reflect.Executable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigurationTest {
    @Test
    fun hookedModernAppProcessKeepsSystemRouteWhenUiServiceIsUnavailable() {
        val store = DpisConfigStore(FakePrefs()).apply {
            check(setSystemServerHooksEnabled(true))
        }
        assertFalse(
            SystemScopeCoordinator.resolveSystemHookEffectiveEnabled(
                store.isSystemServerHooksEnabled(),
                false,
                false,
                false,
            ),
        )

        val policy = RuntimeConfiguration(Backend(), { store }).hookedPolicy(store)

        assertTrue(policy.systemServerHooksEnabled)
    }

    @Test
    fun hookedModernAppProcessKeepsAutoAndSystemViewportRoutesEnabled() {
        for (requestedMode in listOf(ViewportApplyMode.AUTO, ViewportApplyMode.SYSTEM)) {
            val store = DpisConfigStore(FakePrefs()).apply {
                check(setSystemServerHooksEnabled(true))
                setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(360))
                setTargetViewportApplyMode(PACKAGE_NAME, requestedMode)
            }
            val policy = RuntimeConfiguration(Backend(), { store }).hookedPolicy(store)

            assertEquals(
                ViewportApplyMode.SYSTEM,
                ViewportModePolicy.resolve(policy, store, PACKAGE_NAME),
            )
        }
    }

    @Test
    fun hookedAppProcessRespectsDisabledSystemHooks() {
        val store = DpisConfigStore(FakePrefs()).apply {
            check(setSystemServerHooksEnabled(false))
            setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(360))
        }
        val policy = RuntimeConfiguration(Backend(), { store }).hookedPolicy(store)

        val expectedModes = mapOf(
            ViewportApplyMode.AUTO to ViewportApplyMode.COMPAT,
            ViewportApplyMode.SYSTEM to ViewportApplyMode.OFF,
            ViewportApplyMode.COMPAT to ViewportApplyMode.COMPAT,
        )
        for ((requestedMode, expectedMode) in expectedModes) {
            store.setTargetViewportApplyMode(PACKAGE_NAME, requestedMode)
            assertEquals(expectedMode, ViewportModePolicy.resolve(policy, store, PACKAGE_NAME))
        }
    }

    @Test
    fun systemServerPolicyFollowsStoredRequest() {
        val store = DpisConfigStore(FakePrefs())
        val configuration = RuntimeConfiguration(Backend(), { store })

        check(store.setSystemServerHooksEnabled(true))
        assertTrue(configuration.systemServerPolicy(store, "android").systemServerHooksEnabled)

        check(store.setSystemServerHooksEnabled(false))
        assertFalse(configuration.systemServerPolicy(store, "android").systemServerHooksEnabled)
    }

    private companion object {
        const val PACKAGE_NAME = "com.example.target"
    }

    private class Backend : HookBackend {
        override val apiVersion: Int = 102

        override fun hook(executable: Executable): HookBackend.HookBuilder =
            error("Unexpected registration")

        override fun log(priority: Int, tag: String, message: String) = Unit
    }
}
