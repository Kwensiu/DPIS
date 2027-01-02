package io.github.kwensiu.dpis.viewport.state

import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Keys follow object identity even when framework code mutates their value-based hash. */
internal class IdentityWeakMap<V> {
    private val queue = ReferenceQueue<Any>()
    private val values = HashMap<IdentityKey, V>()
    private val lock = ReentrantReadWriteLock()

    operator fun get(identity: Any): V? = lock.read { values[LookupKey(identity)] }

    operator fun set(identity: Any, value: V) = lock.write {
        expunge()
        values.remove(LookupKey(identity))
        values[WeakKey(identity, queue)] = value
    }

    fun remove(identity: Any): V? = lock.write {
        expunge()
        values.remove(LookupKey(identity))
    }

    fun clear() = lock.write {
        values.clear()
        while (queue.poll() != null) {
        }
    }

    private fun expunge() {
        while (true) {
            val collected = queue.poll() as WeakKey? ?: return
            values.remove(collected)
        }
    }

    private interface IdentityKey {
        val referent: Any?
        val identityHash: Int
    }

    private class LookupKey(override val referent: Any) : IdentityKey {
        override val identityHash = System.identityHashCode(referent)
        override fun hashCode(): Int = identityHash
        override fun equals(other: Any?): Boolean =
            other is IdentityKey && identityHash == other.identityHash && referent === other.referent
    }

    private class WeakKey(
        referent: Any,
        queue: ReferenceQueue<Any>,
    ) : WeakReference<Any>(referent, queue), IdentityKey {
        override val referent: Any? get() = get()
        override val identityHash = System.identityHashCode(referent)
        override fun hashCode(): Int = identityHash
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            val live = get() ?: return false
            return other is IdentityKey && identityHash == other.identityHash && live === other.referent
        }
    }
}
