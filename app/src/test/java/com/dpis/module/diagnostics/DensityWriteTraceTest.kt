package com.dpis.module.diagnostics

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Pins the guard conditions on [DensityWriteTrace].
 *
 * The trace points sit on hot runtime routes, so the rule that matters is the negative one:
 * with no capture running, nothing is emitted and no label is built. The positive path needs a
 * real capture and a main thread, so it is verified on a device rather than here.
 */
class DensityWriteTraceTest {
    @After
    fun tearDown() {
        DensityWriteTrace.resetForTest()
    }

    @Test
    fun emitsNothingWhenNoCaptureIsActive() {
        // The JVM harness never starts a capture, which is exactly the default runtime state
        // outside the diagnostic window.
        assertFalse(DensityWriteTrace.begin("test", 404))
        assertFalse(DensityWriteTrace.begin("test", 404, "from=480"))
    }

    @Test
    fun endWithoutBeginDoesNotThrow() {
        // A caller that pairs unconditionally must not be able to crash the route.
        DensityWriteTrace.end()
    }

    @Test
    fun instantIsSafeWhenNoCaptureIsActive() {
        DensityWriteTrace.instant("test", 340)
        DensityWriteTrace.instant("test", 436, "from=404")
    }
}
