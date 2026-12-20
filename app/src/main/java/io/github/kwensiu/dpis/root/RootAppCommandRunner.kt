package io.github.kwensiu.dpis.root

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

internal object RootAppCommandRunner {
    const val DEFAULT_TIMEOUT_MILLIS = 12_000L

    private const val MAX_OUTPUT_BYTES = 256 * 1024

    fun run(
        process: Process,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ): RootAppProcessLauncher.ShellResult {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        val stream = process.inputStream
        val output = ByteArrayOutputStream()
        val readFailure = AtomicReference<Exception?>(null)
        val truncated = AtomicBoolean(false)
        val reader = thread(isDaemon = true, name = "dpis-app-root-command-output") {
            try {
                stream.use { input ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        val remaining = MAX_OUTPUT_BYTES - output.size()
                        if (remaining > 0) output.write(buffer, 0, minOf(count, remaining))
                        if (count > remaining) truncated.set(true)
                    }
                }
            } catch (exception: Exception) {
                readFailure.set(exception)
            }
        }

        var processExited = false
        return try {
            val processWaitNanos = deadline - System.nanoTime()
            if (processWaitNanos <= 0L || !process.waitFor(processWaitNanos, TimeUnit.NANOSECONDS)) {
                RootAppProcessLauncher.ShellResult(-1, "root command timed out")
            } else {
                processExited = true
                val readerWaitNanos = deadline - System.nanoTime()
                if (readerWaitNanos > 0L) {
                    val readerWaitMillis = TimeUnit.NANOSECONDS.toMillis(readerWaitNanos)
                    val readerWaitRemainderNanos =
                        (readerWaitNanos - TimeUnit.MILLISECONDS.toNanos(readerWaitMillis)).toInt()
                    reader.join(readerWaitMillis, readerWaitRemainderNanos)
                }

                when {
                    reader.isAlive -> RootAppProcessLauncher.ShellResult(
                        -1,
                        "root command output incomplete",
                    )
                    readFailure.get() != null -> RootAppProcessLauncher.ShellResult(
                        -1,
                        exceptionMessage(readFailure.get()!!),
                    )
                    truncated.get() -> RootAppProcessLauncher.ShellResult(
                        -1,
                        "root command output exceeded limit",
                    )
                    else -> RootAppProcessLauncher.ShellResult(
                        process.exitValue(),
                        output.toString(Charsets.UTF_8.name()),
                    )
                }
            }
        } catch (exception: IOException) {
            RootAppProcessLauncher.ShellResult(-1, exceptionMessage(exception))
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            RootAppProcessLauncher.ShellResult(-1, exceptionMessage(exception))
        } finally {
            if (processExited) {
                process.destroy()
            } else {
                process.destroyForcibly()
            }
            if (reader.isAlive) closeStreamOnDaemon(stream)
        }
    }

    private fun closeStreamOnDaemon(stream: InputStream) {
        thread(isDaemon = true, name = "dpis-app-root-command-close") {
            try {
                stream.close()
            } catch (_: IOException) {
            }
        }
    }

    private fun exceptionMessage(exception: Exception): String =
        exception.localizedMessage ?: exception.javaClass.simpleName
}
