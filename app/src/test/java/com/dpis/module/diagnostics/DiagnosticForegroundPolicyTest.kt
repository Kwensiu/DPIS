package com.dpis.module.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticForegroundPolicyTest {
    @Test
    fun startsKeepAliveWhenItsPreferenceIsEnabled() {
        assertTrue(DiagnosticForegroundPolicy.shouldStart(foregroundNotificationEnabled = true))
    }

    @Test
    fun skipsKeepAliveWhenItsPreferenceIsDisabled() {
        assertFalse(DiagnosticForegroundPolicy.shouldStart(foregroundNotificationEnabled = false))
    }
}
