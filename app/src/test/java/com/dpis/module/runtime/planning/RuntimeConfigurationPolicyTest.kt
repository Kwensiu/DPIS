package com.dpis.module.runtime.planning

import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.runtime.hooks.HookBackend
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigurationPolicyTest {
    private val configuration = RuntimeConfiguration(UnsupportedHookBackend)

    @Test
    fun hookedAutoPolicyUsesStoredRequestWhenXposedServiceIsUnavailable() {
        val store = store(systemHooksEnabled = true)

        assertTrue(configuration.hookedPolicy(store).systemServerHooksEnabled)
    }

    @Test
    fun hookedSystemPolicyUsesStoredRequestWhenXposedServiceIsUnavailable() {
        val store = store(systemHooksEnabled = true)

        assertTrue(configuration.hookedPolicy(store).systemServerHooksEnabled)
    }

    @Test
    fun hookedCompatPolicyRemainsDisabledWhenSystemHooksAreNotRequested() {
        val store = store(systemHooksEnabled = false)

        assertFalse(configuration.hookedPolicy(store).systemServerHooksEnabled)
    }

    @Test
    fun systemServerPolicyKeepsItsStoredRequestBehavior() {
        assertTrue(
            configuration.systemServerPolicy(
                store(systemHooksEnabled = true),
                "android",
            ).systemServerHooksEnabled,
        )
        assertFalse(
            configuration.systemServerPolicy(
                store(systemHooksEnabled = false),
                "android",
            ).systemServerHooksEnabled,
        )
    }

    private fun store(systemHooksEnabled: Boolean): DpisConfigStore =
        DpisConfigStore(FakePrefs()).apply {
            setSystemServerHooksEnabled(systemHooksEnabled)
        }

    private object UnsupportedHookBackend : HookBackend {
        override val apiVersion: Int = 102

        override fun hook(executable: java.lang.reflect.Executable): HookBackend.HookBuilder =
            error("Hook installation is not used by policy tests")

        override fun getRemotePreferences(group: String): android.content.SharedPreferences =
            error("Remote preferences are not used by policy tests")

        override fun log(priority: Int, tag: String, message: String) = Unit
    }
}
