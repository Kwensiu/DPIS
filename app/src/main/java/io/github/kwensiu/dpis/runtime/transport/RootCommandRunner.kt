package io.github.kwensiu.dpis.runtime.transport

import io.github.kwensiu.dpis.root.RootAccessProbe
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

object RootCommandRunner {
    data class TimedResult(val success: Boolean, val timedOut: Boolean)

    @JvmStatic
    fun run(command: String?): Boolean {
        var process: Process? = null
        try {
            if (command.isNullOrBlank()) return false
            process = SecureProcessLauncher.startMerged("su", "-c", command)
            drain(process.inputStream)
            val succeeded = process.waitFor() == 0
            if (succeeded) RootAccessProbe.recordSuccessfulRootCommand()
            return succeeded
        } catch (ignored: IOException) {
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            process?.destroy()
        }
        return false
    }

    @JvmStatic
    fun runWithTimeout(command: String?, timeoutMillis: Long): TimedResult {
        if (command.isNullOrBlank()) return TimedResult(false, false)
        if (timeoutMillis <= 0) return TimedResult(false, true)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        var process: Process? = null
        var timedOut = false
        try {
            process = SecureProcessLauncher.startMerged("su", "-c", command)
            val started = process
            val readFailed = AtomicBoolean(false)
            val reader = thread(isDaemon = true, name = "dpis-root-command-output") {
                try {
                    drain(started.inputStream)
                } catch (_: IOException) {
                    readFailed.set(true)
                }
            }
            val waitMillis = remainingMillis(deadline)
            val outcome = waitForRootProcess(started, waitMillis)
            if (outcome.timedOut) {
                timedOut = true
                return outcome
            }
            if (!outcome.success) return outcome
            val readerWaitMillis = remainingMillis(deadline)
            if (readerWaitMillis <= 0) {
                if (reader.isAlive) {
                    timedOut = true
                    return TimedResult(false, true)
                }
            } else {
                reader.join(readerWaitMillis)
                if (reader.isAlive) {
                    timedOut = true
                    return TimedResult(false, true)
                }
            }
            if (readFailed.get()) return TimedResult(false, false)
            RootAccessProbe.recordSuccessfulRootCommand()
            return TimedResult(true, false)
        } catch (ignored: IOException) {
            return TimedResult(false, false)
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
            return TimedResult(false, false)
        } finally {
            process?.let {
                if (timedOut || it.isAlive) {
                    it.destroyForcibly()
                    try {
                        it.inputStream.close()
                    } catch (_: IOException) {
                    }
                } else {
                    it.destroy()
                }
            }
        }
    }

    internal fun waitForRootProcess(process: Process, timeoutMillis: Long): TimedResult {
        if (timeoutMillis <= 0) {
            process.destroyForcibly()
            return TimedResult(false, true)
        }
        return try {
            if (process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
                TimedResult(process.exitValue() == 0, false)
            } else {
                process.destroyForcibly()
                TimedResult(false, true)
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            process.destroyForcibly()
            TimedResult(false, false)
        }
    }

    private fun remainingMillis(deadline: Long): Long =
        TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())

    @Throws(IOException::class)
    private fun drain(stream: InputStream?) {
        if (stream == null) return
        val buffer = ByteArray(512)
        while (stream.read(buffer) != -1) {
            // Drain output so su/setprop cannot block on a full pipe.
        }
    }
}
