package io.github.kwensiu.dpis.runtime.transport

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/** Serializes config reads and property writes from the main editor and restart paths. */
internal class PendingRuntimePropertySync {
    private val pending = ConcurrentHashMap<String, Any>()
    private val writeLocks = Array(32) { ReentrantLock() }

    fun markPending(packageName: String): Any = Any().also { pending[packageName] = it }

    fun clearPending(packageName: String, generation: Any) {
        pending.remove(packageName, generation)
    }

    fun syncForLaunch(
        packageName: String,
        deadlineNanos: Long,
        failureMessage: (timedOut: Boolean) -> String,
        write: (deadlineNanos: Long) -> String?,
    ): String? {
        markPending(packageName)
        return sync(packageName, deadlineNanos, failureMessage, write)
    }

    fun sync(
        packageName: String,
        deadlineNanos: Long,
        failureMessage: (timedOut: Boolean) -> String,
        write: (deadlineNanos: Long) -> String?,
    ): String? {
        if (!pending.containsKey(packageName)) return null

        val lock = writeLocks[Math.floorMod(packageName.hashCode(), writeLocks.size)]
        val remaining = deadlineNanos - System.nanoTime()
        if (remaining <= 0) return failureMessage(true)
        try {
            if (!lock.tryLock(remaining, TimeUnit.NANOSECONDS)) return failureMessage(true)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return failureMessage(false)
        }

        try {
            while (true) {
                val generation = pending[packageName] ?: return null
                if (deadlineNanos - System.nanoTime() <= 0) return failureMessage(true)
                val error = write(deadlineNanos)
                if (error != null) return error
                if (pending.remove(packageName, generation)) return null
            }
        } finally {
            lock.unlock()
        }
    }
}
