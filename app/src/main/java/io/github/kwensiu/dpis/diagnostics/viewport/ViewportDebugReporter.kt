package io.github.kwensiu.dpis.diagnostics.viewport

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.os.Bundle
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsStore
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsTransport
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import java.lang.reflect.Method

object ViewportDebugReporter {
    @Volatile
    private var lastSummary: String? = null

    @JvmStatic
    fun report(
        store: io.github.kwensiu.dpis.config.DpisConfigStore?,
        packageName: String?,
        viewportMode: String?,
        sourceWidthDp: Int,
        sourceHeightDp: Int,
        sourceDensityDpi: Int,
        result: ViewportOverride.Result?,
        sharedResult: VirtualDisplayOverride.Result?,
        configurationApplied: Boolean,
    ) {
        if (result == null || packageName.isNullOrEmpty()) return
        val changed =
            result.widthDp != sourceWidthDp || result.heightDp != sourceHeightDp || result.densityDpi != sourceDensityDpi
        var modeText = if (ViewportApplyMode.COMPAT == viewportMode) "兼容" else "系统"
        if (!changed) modeText += "(未变化)"
        val summary =
            "视口 $packageName | $modeText | dp ${sourceWidthDp}x$sourceHeightDp -> ${result.widthDp}x${result.heightDp}" +
                    " | dpi $sourceDensityDpi -> ${result.densityDpi} | px ${sharedResult?.widthPx ?: -1}x${sharedResult?.heightPx ?: -1}" +
                    " | cfg=${if (configurationApplied) "on" else "off"}"
        if (summary == lastSummary) return
        val context = resolveContext() ?: return
        val extras =
            Bundle().apply { putString(DebugStatsStore.EXTRA_VIEWPORT_DEBUG_SUMMARY, summary) }
        try {
            DebugStatsTransport.sendUpdate(context, extras)
            lastSummary = summary
        } catch (_: Throwable) {
        }
    }

    // Injected runtime hooks lack a caller Context, so this diagnostic resolves the app process directly.
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun resolveContext(): Context? = try {
        val activityThread = Class.forName("android.app.ActivityThread")
        val currentApplication: Method = activityThread.getDeclaredMethod("currentApplication")
        currentApplication.invoke(null) as? Application
    } catch (_: Throwable) {
        null
    }
}
