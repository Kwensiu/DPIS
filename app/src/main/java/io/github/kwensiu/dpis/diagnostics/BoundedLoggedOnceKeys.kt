package io.github.kwensiu.dpis.diagnostics

import java.util.LinkedHashMap

internal class BoundedLoggedOnceKeys(
    maxKeys: Int,
    shardCount: Int = DEFAULT_SHARD_COUNT,
) {
    init {
        require(maxKeys >= 0)
        require(shardCount > 0)
    }

    private val effectiveShardCount = minOf(shardCount, maxKeys.coerceAtLeast(1))
    private val shards = Array(effectiveShardCount) { index ->
        val baseCapacity = maxKeys / effectiveShardCount
        val extraCapacity = if (index < maxKeys % effectiveShardCount) 1 else 0
        Shard(baseCapacity + extraCapacity)
    }

    fun add(key: String): Boolean {
        val shardIndex = (key.hashCode() and Int.MAX_VALUE) % shards.size
        return shards[shardIndex].add(key)
    }

    fun clear() {
        shards.forEach { it.clear() }
    }

    fun size(): Int {
        var size = 0
        for (shard in shards) {
            size += shard.size()
        }
        return size
    }

    private class Shard(private val capacity: Int) {
        private val keys = LinkedHashMap<String, Unit>(capacity.coerceAtLeast(1), 0.75f, true)

        @Synchronized
        fun add(key: String): Boolean {
            if (capacity == 0) return true
            if (keys[key] != null) return false
            keys[key] = Unit
            if (keys.size > capacity) {
                keys.remove(keys.keys.iterator().next())
            }
            return true
        }

        @Synchronized
        fun clear() {
            keys.clear()
        }

        @Synchronized
        fun size(): Int = keys.size
    }

    private companion object {
        const val DEFAULT_SHARD_COUNT = 16
    }
}
