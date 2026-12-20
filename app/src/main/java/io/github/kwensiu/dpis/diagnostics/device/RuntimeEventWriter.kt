package io.github.kwensiu.dpis.diagnostics.device

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.LinkedHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.Volatile

/** Owns asynchronous runtime-event writes; transport/session policy stays in RuntimeTransport. */
internal class RuntimeEventWriter(
    private val isPathClosed: (String) -> Boolean,
    private val appendBatch: (String, ByteArray) -> AppendResult,
    private val emitState: (String, String, String, String?) -> Unit,
    private val exceptionSummary: (Throwable) -> String,
) {
    data class AppendResult(
        val succeeded: Boolean,
        val correlationId: String,
        val failureMessage: String? = null,
    )

    data class Stats(
        val enqueueCount: Long,
        val writeAttempt: Long,
        val writeSuccess: Long,
        val writeFailure: Long,
        val lastWriteError: String,
        val pending: Int,
        val dropped: Long,
        val writerAlive: Boolean,
    )

    private data class PendingLine(val eventPath: String?, val content: String?)
    private data class WritablePathCheck(val writable: Boolean, val checkedAtNs: Long)

    private companion object {
        const val MAX_PENDING_LINES = 8192
        const val WRITABLE_PATH_TTL_NS = 1_000_000_000L
        const val WRITABLE_PATH_CACHE_LIMIT = 16
    }

    private val pendingLines = LinkedBlockingQueue<PendingLine>(MAX_PENDING_LINES)
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val writerLock = java.lang.Object()
    private val enqueuedLines = AtomicLong()
    private val writeAttempts = AtomicLong()
    private val writeSuccesses = AtomicLong()
    private val writeFailures = AtomicLong()
    private val totalDroppedLines = AtomicLong()
    private val lastWriteError = AtomicReference("")
    private val droppedLines = AtomicLong()
    private val outstandingLines = AtomicLong()
    private val writablePathCache = java.util.concurrent.ConcurrentHashMap<String, WritablePathCheck>()

    @Volatile
    private var writerThread: Thread? = null

    fun enqueueLine(eventPath: String?, content: String?) {
        if (eventPath.isNullOrBlank()) return
        if (!pendingLines.offer(PendingLine(eventPath, content))) {
            droppedLines.incrementAndGet()
            totalDroppedLines.incrementAndGet()
            return
        }
        outstandingLines.incrementAndGet()
        enqueuedLines.incrementAndGet()
        ensureWriter()
    }

    fun consumeDroppedLines(): Long = droppedLines.getAndSet(0L)

    fun isWritableEventPath(eventPath: String?): Boolean {
        if (eventPath.isNullOrBlank() || isPathClosed(eventPath)) return false
        val now = System.nanoTime()
        writablePathCache[eventPath]?.let { cached ->
            if (now - cached.checkedAtNs < WRITABLE_PATH_TTL_NS) return cached.writable
        }
        val file = File(eventPath)
        val writable = file.isFile && file.canWrite()
        writablePathCache[eventPath] = WritablePathCheck(writable, now)
        if (writablePathCache.size > WRITABLE_PATH_CACHE_LIMIT) {
            writablePathCache.clear()
            writablePathCache[eventPath] = WritablePathCheck(writable, now)
        }
        return writable
    }

    fun invalidatePath(eventPath: String) {
        writablePathCache.remove(eventPath)
    }

    fun flush() {
        ensureWriter()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2L)
        synchronized(writerLock) {
            while (outstandingLines.get() > 0L && System.nanoTime() < deadline) {
                try {
                    writerLock.wait(25L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
    }

    fun writeStats(): Stats = Stats(
        enqueueCount = enqueuedLines.get(),
        writeAttempt = writeAttempts.get(),
        writeSuccess = writeSuccesses.get(),
        writeFailure = writeFailures.get(),
        lastWriteError = lastWriteError.get(),
        pending = pendingLines.size,
        dropped = totalDroppedLines.get(),
        writerAlive = writerThread?.isAlive == true,
    )

    fun resetWriteStatsForTest() {
        flush()
        enqueuedLines.set(0L)
        writeAttempts.set(0L)
        writeSuccesses.set(0L)
        writeFailures.set(0L)
        totalDroppedLines.set(0L)
        lastWriteError.set("")
        outstandingLines.set(0L)
        writablePathCache.clear()
    }

    private fun ensureWriter() {
        if (writerThread?.isAlive == true) return
        synchronized(writerLock) {
            if (writerThread?.isAlive == true) return
            val thread = Thread({
                while (true) {
                    try {
                        val first = pendingLines.take()
                        val batches = LinkedHashMap<String?, StringBuilder>()
                        appendToBatch(batches, first)
                        for (i in 1..63) {
                            val next = pendingLines.poll() ?: break
                            appendToBatch(batches, next)
                        }
                        val batchLineCount = countLines(batches)
                        try {
                            for ((eventPath, content) in batches) {
                                val path = eventPath ?: continue
                                writeAttempts.incrementAndGet()
                                emitState(path, "write-attempt", "batchLines=${countLines(content)}", null)
                                if (!isWritableEventPath(path)) {
                                    recordWriteFailure("event path unavailable: $path")
                                    continue
                                }
                                try {
                                    val appendResult = appendBatch(
                                        path,
                                        content.toString().toByteArray(StandardCharsets.UTF_8),
                                    )
                                    if (appendResult.succeeded) {
                                        writeSuccesses.incrementAndGet()
                                        emitState(
                                            path,
                                            "write-success",
                                            "",
                                            appendResult.correlationId,
                                        )
                                    } else {
                                        recordWriteFailure(
                                            appendResult.failureMessage
                                                ?: "event path unavailable: $path",
                                        )
                                    }
                                } catch (ignored: IOException) {
                                    recordWriteFailure(exceptionSummary(ignored))
                                } catch (ignored: RuntimeException) {
                                    recordWriteFailure(exceptionSummary(ignored))
                                }
                            }
                        } finally {
                            synchronized(writerLock) {
                                outstandingLines.addAndGet(-batchLineCount.toLong())
                                writerLock.notifyAll()
                            }
                        }
                    } catch (ignored: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@Thread
                    } catch (ignored: Throwable) {
                        recordWriteFailure("writer thread: " + exceptionSummary(ignored))
                    } finally {
                        synchronized(writerLock) {
                            if (writerThread === Thread.currentThread()) writerThread = null
                            writerLock.notifyAll()
                        }
                    }
                }
            }, "DPIS-diagnostic-transport")
            thread.isDaemon = true
            writerThread = thread
            thread.start()
        }
    }

    private fun recordWriteFailure(message: String) {
        writeFailures.incrementAndGet()
        val normalized = message.take(240)
        lastWriteError.set(normalized)
        emitState(
            normalized.substringAfterLast("event path unavailable: ", ""),
            "write-failure",
            "error=${normalized.replace(',', ';').replace('\n', ' ').replace('\r', ' ')}" +
                ",attempts=${writeAttempts.get()},failures=${writeFailures.get()}",
            null,
        )
    }

    private fun appendToBatch(batches: MutableMap<String?, StringBuilder>, line: PendingLine) {
        val builder = batches.computeIfAbsent(line.eventPath) { StringBuilder() }
        builder.append(line.content)
    }

    private fun countLines(batches: MutableMap<String?, StringBuilder>): Int =
        batches.values.sumOf(::countLines)

    private fun countLines(batch: StringBuilder): Int {
        var count = 0
        for (i in 0..<batch.length) if (batch[i] == '\n') count++
        return count
    }
}
