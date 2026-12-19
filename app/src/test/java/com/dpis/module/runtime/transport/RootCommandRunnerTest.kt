package com.dpis.module.runtime.transport

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class RootCommandRunnerTest {
    @Test
    fun timeoutForcefullyTerminatesTheSameSuProcess() {
        val process = TimedOutProcess()

        val result = RootCommandRunner.waitForRootProcess(process, 1)

        assertFalse(result.success)
        assertTrue(result.timedOut)
        assertTrue(process.wasForcefullyDestroyed.get())
    }

    @Test
    fun exhaustedBudgetDoesNotLaunchAnotherCommand() {
        val result = RootCommandRunner.runWithTimeout("exit 0", 0)

        assertFalse(result.success)
        assertTrue(result.timedOut)
    }

    private class TimedOutProcess : Process() {
        val wasForcefullyDestroyed = AtomicBoolean(false)

        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun waitFor(): Int = throw UnsupportedOperationException()
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = false
        override fun exitValue(): Int = throw IllegalThreadStateException()
        override fun destroy() = Unit
        override fun destroyForcibly(): Process {
            wasForcefullyDestroyed.set(true)
            return this
        }
        override fun isAlive(): Boolean = !wasForcefullyDestroyed.get()
    }
}
