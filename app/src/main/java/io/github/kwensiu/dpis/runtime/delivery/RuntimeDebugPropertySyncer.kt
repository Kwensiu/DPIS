package io.github.kwensiu.dpis.runtime.delivery

import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.runtime.transport.RootCommandRunner

object RuntimeDebugPropertySyncer {
    @JvmStatic
    @JvmOverloads
    fun publishAsync(
        globalLogEnabled: Boolean,
        fontDebugOverlayEnabled: Boolean,
        fromRecovery: Boolean = false,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val publisherThread = Thread(
            {
                val command = buildPublishCommand(globalLogEnabled, fontDebugOverlayEnabled)
                val synced = RootCommandRunner.run("set -e; $command")
                if (!synced) {
                    DpisLog.w("Could not sync runtime debug properties")
                    if (!fromRecovery) RuntimePropertyRecoveryCoordinator.requestAfterWriteFailure()
                }
                onComplete?.invoke(synced)
            },
            "DPIS-runtime-debug-property-publisher",
        )
        publisherThread.isDaemon = true
        publisherThread.start()
    }

    @JvmStatic
    fun buildPublishCommandForTest(
        globalLogEnabled: Boolean,
        fontDebugOverlayEnabled: Boolean,
    ): String = buildPublishCommand(globalLogEnabled, fontDebugOverlayEnabled)

    private fun buildPublishCommand(
        globalLogEnabled: Boolean,
        fontDebugOverlayEnabled: Boolean,
    ): String {
        val globalLogValue = if (globalLogEnabled) "1" else "0"
        val overlayValue = if (fontDebugOverlayEnabled) "1" else "0"
        return buildSetCommand(
            RuntimeDebugPropertyBridge.globalLogPropertyName(),
            globalLogValue,
        ) + "; " + buildSetCommand(
            RuntimeDebugPropertyBridge.persistentGlobalLogPropertyName(),
            globalLogValue,
        ) + "; " + buildSetCommand(
            RuntimeDebugPropertyBridge.fontDebugOverlayPropertyName(),
            overlayValue,
        ) + "; " + buildSetCommand(
            RuntimeDebugPropertyBridge.persistentFontDebugOverlayPropertyName(),
            overlayValue,
        )
    }

    private fun buildSetCommand(property: String, value: String): String =
        "setprop ${shellQuote(property)} ${shellQuote(value)}"

    private fun shellQuote(value: String?): String {
        if (value.isNullOrEmpty()) {
            return "''"
        }
        return "'${value.replace("'", "'\\''")}'"
    }
}
