package com.dpis.module.runtime.resources

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourcesReadHookPolicyTest {
    @Test
    fun configurationFontOnlyEnablesConfigurationHookOnly() {
        val policy = ResourcesReadHookPolicy(
            viewportHandlingEnabled = false,
            configurationFontOverrideEnabled = true,
            metricsTargetFontOverrideEnabled = false,
        )

        assertTrue(policy.configurationHookEnabled)
        assertFalse(policy.metricsHookEnabled)
    }

    @Test
    fun metricsFontOnlyEnablesMetricsHookOnly() {
        val policy = ResourcesReadHookPolicy(
            viewportHandlingEnabled = false,
            configurationFontOverrideEnabled = false,
            metricsTargetFontOverrideEnabled = true,
        )

        assertFalse(policy.configurationHookEnabled)
        assertTrue(policy.metricsHookEnabled)
    }

    @Test
    fun viewportEnablesBothReadHooks() {
        val policy = ResourcesReadHookPolicy(
            viewportHandlingEnabled = true,
            configurationFontOverrideEnabled = false,
            metricsTargetFontOverrideEnabled = false,
        )

        assertTrue(policy.configurationHookEnabled)
        assertTrue(policy.metricsHookEnabled)
    }
}
