package io.github.kwensiu.dpis.runtime.font

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicBoolean

class FlutterProcessGenerationTest {
    @Test
    fun resetDuringAttachInvalidatesTheGenerationCapturedAtInterceptorEntry() {
        val lifecycle = FlutterProcessGeneration()
        val attachEntered = CountDownLatch(1)
        val contextReadCompleted = CountDownLatch(1)
        val published = AtomicBoolean()
        val callback =
            Thread {
                val attachGeneration = lifecycle.snapshot()
                attachEntered.countDown()
                if (contextReadCompleted.await(5, SECONDS)) {
                    lifecycle.runIfCurrent(attachGeneration) { published.set(true) }
                }
            }

        callback.start()
        try {
            assertTrue(attachEntered.await(5, SECONDS))
            lifecycle.reset()
        } finally {
            contextReadCompleted.countDown()
            callback.join(5_000)
        }

        assertFalse(callback.isAlive)
        assertFalse(published.get())
    }

    @Test
    fun currentAttachGenerationCanPublishAfterReset() {
        val lifecycle = FlutterProcessGeneration()
        lifecycle.reset()
        var published = false

        val dispatched = lifecycle.runIfCurrent(lifecycle.snapshot()) { published = true }

        assertTrue(dispatched)
        assertTrue(published)
    }
}
