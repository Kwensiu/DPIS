package com.dpis.module.runtime.systemserver.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class OriginalCallGuardTest {
    @Test
    fun failureAfterOriginalReturnsTheCapturedResultWithoutRetry() {
        val guard = OriginalCallGuard()
        var proceedCount = 0
        val originalResult = guard.invoke {
            proceedCount++
            "framework-result"
        }

        val recovered = guard.recover(IllegalStateException("post-call diagnostics failed")) {
            proceedCount++
            "retried-result"
        }

        assertEquals("framework-result", originalResult)
        assertEquals("framework-result", recovered)
        assertEquals(1, proceedCount)
    }

    @Test
    fun failureInsideOriginalPropagatesWithoutRetry() {
        val guard = OriginalCallGuard()
        val failure = IllegalStateException("framework call failed")
        var proceedCount = 0
        val thrown = assertThrows(IllegalStateException::class.java) {
            guard.invoke {
                proceedCount++
                throw failure
            }
        }

        val recovered = assertThrows(IllegalStateException::class.java) {
            guard.recover(thrown) {
                proceedCount++
                "retried-result"
            }
        }

        assertSame(failure, recovered)
        assertEquals(1, proceedCount)
    }

    @Test
    fun failureBeforeOriginalUsesOneFallbackCall() {
        val guard = OriginalCallGuard()
        var proceedCount = 0
        val fallback = guard.recover(IllegalStateException("pre-call diagnostics failed")) {
            proceedCount++
            "fallback-result"
        }

        assertEquals("fallback-result", fallback)
        assertEquals(1, proceedCount)
    }
}
