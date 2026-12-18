package io.github.kwensiu.dpis.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsRuntimeCoordinatorTest {
    @Test
    fun safeModeSavePublishesSnapshotWithoutDebugPropertySync() {
        val port = RecordingPort()

        SettingsRuntimeCoordinator(port).onSafeModePersisted()

        assertEquals(listOf("snapshot"), port.calls)
    }

    @Test
    fun globalLogSaveSyncsDebugPropertiesBeforePublishingSnapshot() {
        val port = RecordingPort()
        var syncResult: Boolean? = null

        SettingsRuntimeCoordinator(port).onGlobalLogPersisted(
            globalLogEnabled = true,
            fontDebugOverlayEnabled = false,
        ) {
            syncResult = it
        }

        assertEquals(listOf("debug:true:false", "snapshot"), port.calls)
        port.completeSync(false)
        assertEquals(false, syncResult)
    }

    @Test
    fun fontOverlaySaveSyncsDebugPropertiesWithoutPublishingSnapshot() {
        val port = RecordingPort()
        var syncResult: Boolean? = null

        SettingsRuntimeCoordinator(port).onFontDebugOverlayPersisted(
            globalLogEnabled = false,
            fontDebugOverlayEnabled = true,
        ) {
            syncResult = it
        }

        assertEquals(listOf("debug:false:true"), port.calls)
        port.completeSync(false)
        assertEquals(false, syncResult)
        assertFalse(port.calls.contains("snapshot"))
    }

    private class RecordingPort : SettingsRuntimeCoordinator.Port {
        val calls = mutableListOf<String>()
        private var onComplete: ((Boolean) -> Unit)? = null

        override fun publishConfigSnapshotAfterSave() {
            calls += "snapshot"
        }

        override fun syncDebugProperties(
            globalLogEnabled: Boolean,
            fontDebugOverlayEnabled: Boolean,
            onComplete: (Boolean) -> Unit,
        ) {
            calls += "debug:$globalLogEnabled:$fontDebugOverlayEnabled"
            this.onComplete = onComplete
        }

        fun completeSync(synced: Boolean) {
            onComplete?.invoke(synced)
        }
    }
}
