package io.github.kwensiu.dpis.runtime.font

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger

class FlutterNativeLibraryLoadGateTest {
    @Test
    fun concurrentInstallRequestsShareOneSuccessfulLoad() {
        val gate = FlutterNativeLibraryLoadGate()
        val callers = 8
        val ready = CountDownLatch(callers)
        val start = CountDownLatch(1)
        val loadAttempts = AtomicInteger()
        val failures = mutableListOf<Throwable>()
        val failureLock = Any()
        val threads =
            List(callers) {
                Thread {
                    ready.countDown()
                    try {
                        if (!start.await(5, SECONDS)) {
                            throw AssertionError("load gate start timed out")
                        }
                        gate.ensureLoaded { loadAttempts.incrementAndGet() }
                    } catch (throwable: Throwable) {
                        synchronized(failureLock) { failures.add(throwable) }
                    }
                }
            }

        threads.forEach(Thread::start)
        val allReady = ready.await(5, SECONDS)
        start.countDown()
        threads.forEach { it.join(5_000) }

        assertTrue(allReady)
        assertTrue(threads.none(Thread::isAlive))
        assertTrue(failures.isEmpty())
        assertEquals(1, loadAttempts.get())
        assertTrue(gate.isLoaded())
    }

    @Test
    fun failedLoadRemainsRetryable() {
        val gate = FlutterNativeLibraryLoadGate()
        var loadAttempts = 0

        try {
            gate.ensureLoaded {
                loadAttempts++
                throw UnsatisfiedLinkError("native library unavailable")
            }
        } catch (_: UnsatisfiedLinkError) {
            assertFalse(gate.isLoaded())
        }
        gate.ensureLoaded { loadAttempts++ }

        assertEquals(2, loadAttempts)
        assertTrue(gate.isLoaded())
    }
}
