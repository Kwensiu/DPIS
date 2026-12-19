package io.github.kwensiu.dpis.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class RootAppProcessLauncherTest {
    @Test
    fun onlyTheDedicatedShellExitCodeMeansRootIsUnavailable() {
        assertTrue(RootRestartCommands.isNoRootExit(77))
        assertFalse(RootRestartCommands.isNoRootExit(1))
        assertFalse(RootRestartCommands.isNoRootExit(78))
    }

    @Test
    fun shellQuoteEscapesSingleQuotes() {
        assertEquals(
            "'com.example/.MainActivity'",
            RootAppProcessLauncher.shellQuoteForTest("com.example/.MainActivity")
        )
        assertEquals("'a'\\''b'", RootAppProcessLauncher.shellQuoteForTest("a'b"))
    }

    @Test
    fun forceStopTargetsTheSameAndroidUserAsTheCallingApp() {
        assertEquals(
            "am force-stop --user 999 com.tencent.mm",
            RootAppProcessLauncher.buildForceStopCommand("com.tencent.mm", 999),
        )
    }

    @Test
    fun launcherStartTargetsTheSameAndroidUserAsTheCallingApp() {
        assertEquals(
            "am start --user 999 -a android.intent.action.MAIN " +
                    "-c android.intent.category.LAUNCHER -n 'com.tencent.mm/.ui.LauncherUI'",
            RootAppProcessLauncher.buildStartCommand(999, "com.tencent.mm/.ui.LauncherUI"),
        )
    }

    @Test
    fun mergedOutputAndExitCodeAreReturned() {
        val process = FakeProcess(ByteArrayInputStream("force-stopped".toByteArray()))

        val result = RootAppCommandRunner.run(process)

        assertEquals(0, result.code())
        assertEquals("force-stopped", result.output())
    }

    @Test
    fun nonzeroExitCodeIsPreserved() {
        val process = FakeProcess(ByteArrayInputStream("denied".toByteArray()), exitCode = 13)

        val result = RootAppCommandRunner.run(process)

        assertEquals(13, result.code())
        assertEquals("denied", result.output())
    }

    @Test
    fun timedOutProcessIsKilledAndCannotReportSuccess() {
        val process = FakeProcess(
            ByteArrayInputStream(ByteArray(0)),
            blockWait = true,
        )

        val result = RootAppCommandRunner.run(process, timeoutMillis = 30)

        assertTrue(result.code() != 0)
        assertTrue(process.wasForciblyDestroyed.get())
    }

    @Test
    fun outputAboveTheCapCannotReportSuccess() {
        val process = FakeProcess(ByteArrayInputStream(ByteArray(300 * 1024) { 'x'.code.toByte() }))

        val result = RootAppCommandRunner.run(process)

        assertTrue(result.code() != 0)
        assertTrue(result.output().length <= 256 * 1024)
    }

    @Test
    fun outputReadFailureCannotReportSuccess() {
        val process = FakeProcess(FailingInputStream())

        val result = RootAppCommandRunner.run(process)

        assertTrue(result.code() != 0)
    }

    @Test
    fun interruptedWaitPreservesTheInterruptFlagAndKillsProcess() {
        val process = FakeProcess(
            ByteArrayInputStream(ByteArray(0)),
            blockWait = true,
        )
        val result = AtomicReference<RootAppProcessLauncher.ShellResult?>()
        val interruptPreserved = AtomicBoolean(false)
        val caller = thread {
            result.set(RootAppCommandRunner.run(process, timeoutMillis = 5_000))
            interruptPreserved.set(Thread.currentThread().isInterrupted)
        }

        assertTrue(process.waitStarted.await(1, TimeUnit.SECONDS))
        caller.interrupt()
        caller.join(1_000)

        assertFalse(caller.isAlive)
        assertTrue(interruptPreserved.get())
        assertTrue(process.wasForciblyDestroyed.get())
        assertNotNull(result.get())
        assertTrue(result.get()!!.code() != 0)
    }

    @Test
    fun openOutputPipeAfterExitDoesNotBlockCallerOrReportSuccess() {
        val stream = OpenPipeInputStream()
        val process = FakeProcess(stream, waitForReadStart = stream.readStarted)
        val result = AtomicReference<RootAppProcessLauncher.ShellResult?>()
        val caller = thread(isDaemon = true) {
            result.set(RootAppCommandRunner.run(process, timeoutMillis = 50))
        }

        caller.join(1_000)

        assertFalse(caller.isAlive)
        assertNotNull(result.get())
        assertTrue(result.get()!!.code() != 0)
        assertTrue(stream.closed.await(1, TimeUnit.SECONDS))
    }

    private class FakeProcess(
        private val output: InputStream,
        private val exitCode: Int = 0,
        private val blockWait: Boolean = false,
        private val waitForReadStart: CountDownLatch? = null,
    ) : Process() {
        val waitStarted = CountDownLatch(1)
        val wasForciblyDestroyed = AtomicBoolean(false)
        private val exited = AtomicBoolean(false)
        private val released = CountDownLatch(1)

        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = output
        override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun waitFor(): Int = throw UnsupportedOperationException()

        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            waitStarted.countDown()
            if (blockWait) return released.await(timeout, unit)
            if (waitForReadStart != null && !waitForReadStart.await(timeout, unit)) return false
            exited.set(true)
            return true
        }

        override fun exitValue(): Int {
            if (!exited.get()) throw IllegalThreadStateException()
            return exitCode
        }

        override fun destroy() {
            exited.set(true)
            released.countDown()
        }

        override fun destroyForcibly(): Process {
            wasForciblyDestroyed.set(true)
            exited.set(true)
            released.countDown()
            return this
        }

        override fun isAlive(): Boolean = !exited.get()
    }

    private class FailingInputStream : InputStream() {
        override fun read(): Int = throw IOException("read failed")
    }

    private class OpenPipeInputStream : InputStream() {
        val readStarted = CountDownLatch(1)
        val closed = CountDownLatch(1)

        override fun read(): Int {
            readStarted.countDown()
            closed.await()
            return -1
        }

        override fun close() {
            closed.countDown()
        }
    }
}
