package io.github.kwensiu.dpis.fonts.diagnostics

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle

object DebugStatsUpdateWriter {
    @JvmStatic
    fun applyExtras(context: Context?, extras: Bundle?) {
        if (context == null || extras == null || extras.isEmpty) return
        applyExtras(DebugStatsStore.getPreferences(context), extras)
    }

    @JvmStatic
    fun applyExtras(preferences: SharedPreferences?, extras: Bundle?) {
        if (preferences == null || extras == null || extras.isEmpty) return
        preferences.edit().also { editor ->
            DebugStatsSchema.copyExtrasToPreferences(extras, editor)
            editor.apply()
        }
    }
}
