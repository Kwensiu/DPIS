package io.github.kwensiu.dpis.runtime.hooks

/**
 * Recovery must never retry a framework call that may already have changed state.
 * Remove this guard only when the hook backend guarantees the same recovery semantics.
 */
internal class OriginalCallGuard {
    private var attempted = false
    private var completed = false
    private var originalResult: Any? = null

    fun invoke(original: () -> Any?): Any? {
        check(!attempted) { "Original method already attempted" }
        attempted = true
        val value = original()
        originalResult = value
        completed = true
        return value
    }

    fun recover(failure: Throwable, fallback: () -> Any?): Any? {
        if (completed) return originalResult
        if (attempted) throw failure
        return invoke(fallback)
    }
}
