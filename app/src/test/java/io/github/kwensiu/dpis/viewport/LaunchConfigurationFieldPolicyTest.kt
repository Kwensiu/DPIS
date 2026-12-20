package io.github.kwensiu.dpis.viewport

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchConfigurationFieldPolicyTest {
    @Test
    fun windowScopedLaunchKeepsThePlatformConfiguration() {
        // A smaller window's Configuration belongs to that launch. system_server must
        // not write a window-local viewport or launch-only fontScale into it.
        assertFalse(LaunchConfigurationFieldPolicy.replacesLaunchConfiguration(windowScoped = true))
    }

    @Test
    fun displayScopedLaunchWritesTheSystemServerResult() {
        assertTrue(
            LaunchConfigurationFieldPolicy.replacesLaunchConfiguration(windowScoped = false),
        )
    }
}
