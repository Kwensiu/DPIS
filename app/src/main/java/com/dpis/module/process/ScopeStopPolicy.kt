package com.dpis.module.process

internal object ScopeStopPolicy {
    fun <T> stopAfterSync(
        sync: () -> String?,
        onSyncFailure: (String) -> T,
        stop: () -> T,
    ): T {
        val syncError = sync()
        return if (syncError == null) stop() else onSyncFailure(syncError)
    }
}
