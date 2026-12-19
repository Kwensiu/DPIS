package io.github.kwensiu.dpis.diagnostics

/** The keep-alive service is controlled independently from optional notifications. */
internal object DiagnosticForegroundPolicy {
    fun shouldStart(foregroundNotificationEnabled: Boolean): Boolean = foregroundNotificationEnabled
}
