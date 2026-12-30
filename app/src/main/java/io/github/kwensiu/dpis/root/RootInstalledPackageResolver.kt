package io.github.kwensiu.dpis.root

import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.runtime.transport.SecureProcessLauncher
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

interface RootInstalledPackageProvider {
    /** Returns the authoritative package names for one Android user, or null when unavailable. */
    fun queryPackageNames(userId: Int): Set<String>?
}

/** Root enumeration supplies the package set; PackageManager supplies its metadata. */
class RootShellInstalledPackageProvider : RootInstalledPackageProvider {
    override fun queryPackageNames(userId: Int): Set<String>? =
        RootInstalledPackageResolver.resolve(userId)
}

object RootInstalledPackageResolver {
    internal const val COMMAND_TIMEOUT_MILLIS = 3_000L
    private const val MAX_STDERR_BYTES = 2_048

    private val querySlot = Semaphore(1)

    fun resolve(userId: Int): Set<String>? =
        resolve(userId, COMMAND_TIMEOUT_MILLIS) {
            SecureProcessLauncher.start("su", "-c", "pm list packages --user $userId")
        }

    internal fun resolve(
        userId: Int,
        timeoutMillis: Long,
        startProcess: () -> Process,
    ): Set<String>? {
        if (userId < 0 || !querySlot.tryAcquire()) return null

        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        var process: Process? = null
        var stdoutReader: Thread? = null
        var stderrReader: Thread? = null
        var outputDrained = false
        return try {
            val startedProcess = startProcess()
            process = startedProcess
            startedProcess.outputStream.close()
            val stdout = FutureTask {
                startedProcess.inputStream.bufferedReader().useLines(::parsePackageNames)
            }
            stdoutReader = thread(isDaemon = true, name = "dpis-root-package-stdout") { stdout.run() }
            val stderr = FutureTask { startedProcess.errorStream.use(::readErrorOutput) }
            stderrReader = thread(isDaemon = true, name = "dpis-root-package-stderr") { stderr.run() }
            val remainingNanos = deadline - System.nanoTime()
            if (remainingNanos <= 0L || !startedProcess.waitFor(remainingNanos, TimeUnit.NANOSECONDS)) {
                throw TimeoutException()
            }
            val packageNames = stdout.awaitOutput(deadline)
            val errorOutput = stderr.awaitOutput(deadline)
            outputDrained = true
            val exitCode = startedProcess.exitValue()
            if (exitCode == 0) {
                packageNames
            } else {
                DpisLog.w("root package query failed: user=$userId, exit=$exitCode, stderr=$errorOutput")
                null
            }
        } catch (_: TimeoutException) {
            DpisLog.w("root package query timed out: user=$userId")
            null
        } catch (exception: IOException) {
            DpisLog.e("root package query failed: user=$userId", exception)
            null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } finally {
            if (process == null || outputDrained) {
                querySlot.release()
            } else {
                cleanupProcess(process, userId, stdoutReader, stderrReader)
            }
        }
    }

    private fun cleanupProcess(
        process: Process,
        userId: Int,
        stdoutReader: Thread?,
        stderrReader: Thread?,
    ) {
        // A descendant can keep a pipe open after destruction or stream closure.
        thread(isDaemon = true, name = "dpis-root-package-cleanup") {
            try {
                try {
                    process.destroyForcibly()
                } finally {
                    closeOutput(process.inputStream, userId)
                    closeOutput(process.errorStream, userId)
                }
            } finally {
                stdoutReader?.join()
                stderrReader?.join()
                process.waitFor()
                querySlot.release()
            }
        }
    }

    private fun closeOutput(stream: InputStream, userId: Int) {
        try {
            stream.close()
        } catch (exception: IOException) {
            DpisLog.e("root package query stream cleanup failed: user=$userId", exception)
        }
    }

    private fun readErrorOutput(stream: InputStream): String {
        val output = ByteArrayOutputStream(MAX_STDERR_BYTES)
        val buffer = ByteArray(MAX_STDERR_BYTES)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            val remaining = MAX_STDERR_BYTES - output.size()
            if (remaining > 0) output.write(buffer, 0, minOf(count, remaining))
        }
        return output.toString(Charsets.UTF_8.name()).trim()
    }

    private fun <T> FutureTask<T>.awaitOutput(deadline: Long): T =
        try {
            val remainingNanos = deadline - System.nanoTime()
            if (remainingNanos <= 0L) throw TimeoutException()
            get(remainingNanos, TimeUnit.NANOSECONDS)
        } catch (exception: ExecutionException) {
            throw (exception.cause ?: exception)
        }

    internal fun parsePackageNames(output: String): Set<String> =
        parsePackageNames(output.lineSequence())

    private fun parsePackageNames(lines: Sequence<String>): Set<String> =
        lines
            .map(String::trim)
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:") }
            .filter(String::isNotBlank)
            .toSet()
}
