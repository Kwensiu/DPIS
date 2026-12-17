package com.dpis.module.diagnostics

/** The keep-alive service is controlled independently from optional notifications. */
internal object DiagnosticForegroundPolicy {
    fun shouldStart(foregroundNotificationEnabled: Boolean): Boolean = foregroundNotificationEnabled
}

