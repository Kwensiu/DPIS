package io.github.kwensiu.dpis.diagnostics

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the guard conditions on [DensityWriteTrace].
 *
 * The trace points sit on hot runtime routes, so the rule that matters is the negative one:
 * with no capture running, nothing is emitted and no label is built. The positive path needs a
 * real capture and a main thread, so it is verified on a device rather than here.
 *
 * These tests also cover a failure that is not obvious from the source: `Process.myTid` and
 * `Process.myPid` are not mocked by the JVM harness, so calling them unguarded throws
 * `RuntimeException` and takes down every caller on a runtime route. `instantIsSafeWhenNoCaptureIsActive`
 * reaches the same guard chain as `ResourceProjectionCoordinator.applyDensityOverride`, which is
 * how that regression surfaced.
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
    fun startsANewSessionAfterCaptureEnds() {
        val session = DensityTraceSession()

        assertTrue(session.update(true))
        assertFalse(session.update(true))
        assertFalse(session.update(false))
        assertTrue(session.update(true))
    }

    /**
     * Walks the full guard chain, including the `Process` reads, so an unmocked framework call
     * fails here instead of inside a density write.
     */
    @Test
    fun instantIsSafeWhenNoCaptureIsActive() {
        DensityWriteTrace.instant("test", 340)
        DensityWriteTrace.instant("test", 436, "from=404")
    }
}
