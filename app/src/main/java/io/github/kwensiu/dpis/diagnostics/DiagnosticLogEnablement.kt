package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.runtime.delivery.RuntimeDebugPropertySyncer

/** Coordinates diagnostics log persistence with the runtime state that must follow it. */
internal object DiagnosticLogEnablement {
    internal fun enable(
        resolveStore: () -> DpisConfigStore?,
        enableLogging: () -> Unit = { DpisLog.setLoggingEnabled(true) },
        publishDebugProperty: (Boolean) -> Unit = { overlayEnabled ->
            RuntimeDebugPropertySyncer.publishAsync(true, overlayEnabled)
        },
        publishSnapshot: () -> Unit = RuntimeConfigDelivery::publishLocalSnapshotAfterSave,
    ): Boolean {
        val store = resolveStore() ?: return false
        if (!store.setGlobalLogEnabled(true)) {
            return false
        }
        enableLogging()
        publishDebugProperty(store.isFontDebugOverlayEnabled)
        publishSnapshot()
        return true
    }
}
