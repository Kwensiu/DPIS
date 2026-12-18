package io.github.kwensiu.dpis.settings

import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.runtime.delivery.RuntimeDebugPropertySyncer

/** Runtime synchronization owned by the settings workflows after a setting is saved. */
internal class SettingsRuntimeCoordinator(
    private val port: Port = RuntimePort,
) {
    interface Port {
        fun publishConfigSnapshotAfterSave()

        fun syncDebugProperties(
            globalLogEnabled: Boolean,
            fontDebugOverlayEnabled: Boolean,
            onComplete: (Boolean) -> Unit,
        )
    }

    fun onSafeModePersisted() {
        port.publishConfigSnapshotAfterSave()
    }

    fun onGlobalLogPersisted(
        globalLogEnabled: Boolean,
        fontDebugOverlayEnabled: Boolean,
        onSyncComplete: (Boolean) -> Unit,
    ) {
        port.syncDebugProperties(globalLogEnabled, fontDebugOverlayEnabled, onSyncComplete)
        port.publishConfigSnapshotAfterSave()
    }

    fun onFontDebugOverlayPersisted(
        globalLogEnabled: Boolean,
        fontDebugOverlayEnabled: Boolean,
        onSyncComplete: (Boolean) -> Unit,
    ) {
        port.syncDebugProperties(globalLogEnabled, fontDebugOverlayEnabled, onSyncComplete)
    }

    private object RuntimePort : Port {
        override fun publishConfigSnapshotAfterSave() {
            RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        }

        override fun syncDebugProperties(
            globalLogEnabled: Boolean,
            fontDebugOverlayEnabled: Boolean,
            onComplete: (Boolean) -> Unit,
        ) {
            RuntimeDebugPropertySyncer.publishAsync(
                globalLogEnabled,
                fontDebugOverlayEnabled,
                onComplete = onComplete,
            )
        }
    }
}
