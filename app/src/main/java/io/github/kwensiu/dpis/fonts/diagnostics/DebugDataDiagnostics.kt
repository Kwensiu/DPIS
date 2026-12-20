package io.github.kwensiu.dpis.fonts.diagnostics

import android.content.SharedPreferences
import io.github.kwensiu.dpis.config.DpisConfigStore

object DebugDataDiagnostics {
    enum class NoDataReason {
        NONE,
        SCOPE_MISSING,
        NOT_INJECTED,
        NO_EVENTS,
    }

    @JvmStatic
    fun resolveNoDataReason(
        store: DpisConfigStore?,
        preferences: SharedPreferences?
    ): NoDataReason {
        if (preferences == null) return NoDataReason.NOT_INJECTED
        if (store == null || store.getConfiguredPackages().isNullOrEmpty()) {
            return NoDataReason.SCOPE_MISSING
        }
        if (DebugStatsSchema.hasAnyFontEventSignal(preferences)) return NoDataReason.NONE
        if (DebugStatsSchema.hasViewportSignal(preferences)) return NoDataReason.NO_EVENTS
        return NoDataReason.NOT_INJECTED
    }
}
