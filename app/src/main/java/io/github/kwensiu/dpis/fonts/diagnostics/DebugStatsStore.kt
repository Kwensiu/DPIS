package io.github.kwensiu.dpis.fonts.diagnostics

import android.content.Context
import android.content.SharedPreferences
import io.github.kwensiu.dpis.config.DpisConfigStore

object DebugStatsStore {
    const val EXTRA_CHAIN_5S = DebugStatsSchema.EXTRA_CHAIN_5S
    const val EXTRA_CHAIN_30S = DebugStatsSchema.EXTRA_CHAIN_30S
    const val EXTRA_CHAIN_ALL = DebugStatsSchema.EXTRA_CHAIN_ALL
    const val EXTRA_CHAIN_VIEW_5S = DebugStatsSchema.EXTRA_CHAIN_VIEW_5S
    const val EXTRA_CHAIN_VIEW_30S = DebugStatsSchema.EXTRA_CHAIN_VIEW_30S
    const val EXTRA_CHAIN_VIEW_ALL = DebugStatsSchema.EXTRA_CHAIN_VIEW_ALL
    const val EXTRA_UNIT_BREAKDOWN_5S = DebugStatsSchema.EXTRA_UNIT_BREAKDOWN_5S
    const val EXTRA_VIEWPORT_DEBUG_SUMMARY = DebugStatsSchema.EXTRA_VIEWPORT_DEBUG_SUMMARY
    const val EXTRA_EVENT_TOTAL = DebugStatsSchema.EXTRA_EVENT_TOTAL
    const val EXTRA_UPDATED_AT = DebugStatsSchema.EXTRA_UPDATED_AT
    const val KEY_CHAIN_5S = DebugStatsSchema.KEY_CHAIN_5S
    const val KEY_CHAIN_30S = DebugStatsSchema.KEY_CHAIN_30S
    const val KEY_CHAIN_ALL = DebugStatsSchema.KEY_CHAIN_ALL
    const val KEY_CHAIN_VIEW_5S = DebugStatsSchema.KEY_CHAIN_VIEW_5S
    const val KEY_CHAIN_VIEW_30S = DebugStatsSchema.KEY_CHAIN_VIEW_30S
    const val KEY_CHAIN_VIEW_ALL = DebugStatsSchema.KEY_CHAIN_VIEW_ALL
    const val KEY_EVENT_TOTAL = DebugStatsSchema.KEY_EVENT_TOTAL
    const val KEY_UPDATED_AT = DebugStatsSchema.KEY_UPDATED_AT
    const val KEY_UNIT_BREAKDOWN_5S = DebugStatsSchema.KEY_UNIT_BREAKDOWN_5S
    const val KEY_VIEWPORT_DEBUG_SUMMARY = DebugStatsSchema.KEY_VIEWPORT_DEBUG_SUMMARY
    const val MODE_CHAIN = DebugStatsSchema.MODE_CHAIN
    const val MODE_CHAIN_VIEW = DebugStatsSchema.MODE_CHAIN_VIEW
    const val WINDOW_5S = DebugStatsSchema.WINDOW_5S
    const val WINDOW_30S = DebugStatsSchema.WINDOW_30S
    const val WINDOW_ALL = DebugStatsSchema.WINDOW_ALL
    const val KEY_FONT_DEBUG_OVERLAY_TOP_LIMIT = "font.debug.overlay_top_limit"

    @JvmStatic
    fun getPreferences(context: Context): SharedPreferences =
        context.getSharedPreferences(DpisConfigStore.GROUP, Context.MODE_PRIVATE)

    @JvmStatic
    fun clearStats(context: Context?) {
        if (context != null) clearStats(getPreferences(context))
    }

    @JvmStatic
    fun clearStats(preferences: SharedPreferences?) {
        if (preferences == null) return
        preferences.edit().also { editor ->
            DebugStatsSchema.removeStats(editor)
            editor.apply()
        }
    }

    @JvmStatic
    fun estimateStatsBytes(context: Context?): Long =
        if (context == null) 0L else DebugStatsSchema.estimateStatsBytes(getPreferences(context))
}
