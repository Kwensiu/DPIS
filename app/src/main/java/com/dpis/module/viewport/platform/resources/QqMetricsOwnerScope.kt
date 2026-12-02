package com.dpis.module.viewport.platform.resources

/** Marks synchronous QQ density-manager calls that must use QQ-owned metrics. */
internal object QqMetricsOwnerScope {
    private val depth = ThreadLocal<Int>()

    fun <T> around(block: () -> T): T {
        val previous = depth.get() ?: 0
        depth.set(previous + 1)
        return try {
            block()
        } finally {
            if (previous == 0) depth.remove() else depth.set(previous)
        }
    }

    fun isActive(): Boolean = (depth.get() ?: 0) > 0
}
