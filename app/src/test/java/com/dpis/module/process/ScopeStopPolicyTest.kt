package com.dpis.module.process

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeStopPolicyTest {
    @Test
    fun syncFailurePreventsStoppingTarget() {
        var stopped = false

        val result = ScopeStopPolicy.stopAfterSync(
            sync = { "Runtime properties could not be synchronized." },
            stop = {
                stopped = true
                null
            },
        )

        assertEquals("Runtime properties could not be synchronized.", result)
        assertFalse(stopped)
    }

    @Test
    fun successfulSyncStopsTargetAndReturnsStopResult() {
        var stopped = false

        val result = ScopeStopPolicy.stopAfterSync(
            sync = { null },
            stop = {
                stopped = true
                "stop failed"
            },
        )

        assertTrue(stopped)
        assertEquals("stop failed", result)
    }
}
