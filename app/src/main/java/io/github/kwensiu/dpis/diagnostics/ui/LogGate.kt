package io.github.kwensiu.dpis.diagnostics.ui

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.diagnostics.DiagnosticLogEnablement
import io.github.kwensiu.dpis.settings.LocalizedActivity

object LogGate {
    @JvmStatic
    fun isEnabled(activity: LocalizedActivity?): Boolean {
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            return false
        }
        return DpisApplication.getActiveHookConfigStore(activity)?.isGlobalLogEnabled() ?: false
    }

    @JvmStatic
    fun enable(activity: LocalizedActivity): Boolean =
        DiagnosticLogEnablement.enable(
            resolveStore = { DpisApplication.getActiveHookConfigStore(activity) },
        )
}
