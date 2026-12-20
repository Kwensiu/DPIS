package io.github.kwensiu.dpis.quickconfig

internal object DiagnosticLaunchPolicy {
    fun launchAfterRuntimeSync(
        syncRuntime: () -> String?,
        launch: () -> Boolean,
        onSyncFailure: (String) -> Unit,
    ): Boolean {
        val error = syncRuntime()
        if (error != null) {
            onSyncFailure(error)
            return false
        }
        return launch()
    }
}
