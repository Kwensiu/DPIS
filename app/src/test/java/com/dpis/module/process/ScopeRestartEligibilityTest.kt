package com.dpis.module.process

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeRestartEligibilityTest {
    @Test
    fun restartRequiresConfirmedScopeAndSameLauncherComponent() {
        val confirmed = "com.example/.MainActivity"

        assertTrue(
            ScopeRestart.targetStillEligible(
                "com.example",
                confirmed,
                setOf("com.example"),
                emptySet(),
                confirmed,
            ),
        )
        assertFalse(
            ScopeRestart.targetStillEligible(
                "com.example",
                confirmed,
                emptySet(),
                emptySet(),
                confirmed,
            ),
        )
        assertFalse(
            ScopeRestart.targetStillEligible(
                "com.example",
                confirmed,
                setOf("com.example"),
                setOf("com.example"),
                confirmed,
            ),
        )
        assertFalse(
            ScopeRestart.targetStillEligible(
                "com.example",
                confirmed,
                setOf("com.example"),
                emptySet(),
                "com.example/.UpdatedActivity",
            ),
        )
        assertFalse(
            ScopeRestart.targetStillEligible(
                "com.example",
                confirmed,
                setOf("com.example"),
                emptySet(),
                null,
            ),
        )
    }
}
