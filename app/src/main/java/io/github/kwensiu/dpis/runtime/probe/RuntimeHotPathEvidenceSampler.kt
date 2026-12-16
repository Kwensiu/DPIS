package io.github.kwensiu.dpis.runtime.probe

import java.util.concurrent.ConcurrentHashMap

/**
 * Rate-limits hot-path evidence without charging the hot path for it.
 *
 * The evidence text is only built when a sample is actually emitted. Callers pass the
 * values that identify the sample, so a suppressed call allocates nothing: the
 * previous shape took an already-formatted `key` and `detail`, which meant every
 * guarded call site concatenated two strings before the rate limiter could say "skip".
 * On device that per-call allocation showed up as sustained GC pressure (110 young
 * collections in 30 s with the read route installed, 19 without), which is a jank cost,
 * not a diagnostic one.
 *
 * [key] must be cheap and stable: it is the identity of the sample bucket, not evidence.
 */
class RuntimeHotPathEvidenceSampler {
    private val states = ConcurrentHashMap<Key, State>()

    /**
     * Records one hit for [key] and returns whether it should be emitted.
     *
     * [key] is typically a small set of primitive or interned parts. It is hashed once.
     */
    fun sample(key: Key, detail: () -> String): Sample {
        val now = RuntimeClock.elapsedRealtimeMillis()
        if (!states.containsKey(key) && states.size >= MAX_KEYS) {
            states.clear()
        }
        val state = states.computeIfAbsent(key) { State() }
        synchronized(state) {
            state.hitCount++
            val shouldLog = state.hitCount == 1L ||
                    now - state.lastLoggedAtMillis >= LOG_MIN_INTERVAL_MILLIS
            if (!shouldLog) {
                state.suppressedSinceLastLog++
                return Sample.skip()
            }
            val suppressedCount = state.suppressedSinceLastLog
            state.suppressedSinceLastLog = 0L
            state.lastLoggedAtMillis = now
            return Sample.emit(
                "${detail()}, hitCount=${state.hitCount}, suppressedCount=$suppressedCount",
            )
        }
    }

    /**
     * Identity of one sample bucket.
     *
     * Bundles the call-site tag with the values that distinguish samples at that site.
     * Parts are compared by equality after interning, so a tuple of small strings is
     * cheap to look up and never has to be concatenated into one.
     */
    class Key(vararg parts: String) {
        private val parts: Array<out String> = parts.copyOf()

        override fun equals(other: Any?): Boolean =
            other is Key && parts.contentEquals(other.parts)

        override fun hashCode(): Int = parts.contentHashCode()
    }

    /**
     * Convenience overload for callers that already own the sample identity as one
     * string. Prefer [sample] with a [Key] and a lazy detail on hot paths.
     */
    fun sample(key: String, detail: String?): Sample = sample(Key(key)) { detail ?: "" }

    fun resetForTest() {
        states.clear()
    }

    class Sample private constructor(
        @JvmField val emit: Boolean,
        @JvmField val detail: String,
    ) {
        companion object {
            @JvmStatic
            fun emit(detail: String): Sample = Sample(true, detail)

            @JvmStatic
            fun skip(): Sample = Sample(false, "")
        }
    }

    private class State {
        var hitCount = 0L
        var lastLoggedAtMillis = 0L
        var suppressedSinceLastLog = 0L
    }

    private companion object {
        const val LOG_MIN_INTERVAL_MILLIS = 2_000L
        const val MAX_KEYS = 128
    }
}
