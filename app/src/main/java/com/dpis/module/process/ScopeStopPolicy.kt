package com.dpis.module.process

internal object ScopeStopPolicy {
    fun stopAfterSync(
        sync: () -> String?,
        stop: () -> String?,
    ): String? {
        return sync() ?: stop()
    }
}
