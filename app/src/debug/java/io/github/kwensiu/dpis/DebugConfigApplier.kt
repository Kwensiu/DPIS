package io.github.kwensiu.dpis

import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.root.RootAppProcessLauncher
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec

internal object DebugConfigApplier {
    const val ACTION_SET_PACKAGE_CONFIG = "io.github.kwensiu.dpis.DEBUG_SET_PACKAGE_CONFIG"
    const val TAG = "DPIS_DEBUG_CONFIG"

    private const val EXTRA_PACKAGE = "package"
    private const val EXTRA_VIEWPORT_WIDTH_DP = "viewport_width_dp"
    private const val EXTRA_VIEWPORT_SCALE_MILLI_PERCENT = "relative_scale_milli_percent"
    private const val EXTRA_VIEWPORT_MODE = "viewport_mode"
    private const val EXTRA_FONT_SCALE_PERCENT = "font_scale_percent"
    private const val EXTRA_FONT_MODE = "font_mode"
    private const val EXTRA_RESTART = "restart"
    private const val EXTRA_SAFE_MODE = "system_server_safe_mode"
    private const val EXTRA_LOG_ENABLED = "log_enabled"
    private const val EXTRA_FONT_DEBUG_OVERLAY_ENABLED = "font_debug_overlay_enabled"

    // The debug-only Activity and BroadcastReceiver still call this from Java.
    @JvmStatic
    fun apply(context: Context, intent: Intent?, requireActionMatch: Boolean) {
        if (!BuildConfig.DEBUG || intent == null) return
        if (requireActionMatch && ACTION_SET_PACKAGE_CONFIG != intent.action) return
        val packageName = intent.getStringExtra(EXTRA_PACKAGE)
        if (packageName.isNullOrBlank()) {
            Log.w(TAG, "ignored: missing package")
            return
        }
        val store = DpisApplication.getConfigStore()
        val editViewport = intent.hasExtra(EXTRA_VIEWPORT_WIDTH_DP) ||
            intent.hasExtra(EXTRA_VIEWPORT_SCALE_MILLI_PERCENT)
        val editFontScale = intent.hasExtra(EXTRA_FONT_SCALE_PERCENT)
        var saved = true
        if (editViewport) {
            val scaleMilliPercent = intent.getIntExtra(
                EXTRA_VIEWPORT_SCALE_MILLI_PERCENT,
                0,
            )
            val normalizedMode =
                ViewportApplyMode.normalize(intent.getStringExtra(EXTRA_VIEWPORT_MODE))
            if (scaleMilliPercent > 0 && ViewportApplyMode.isEnabled(normalizedMode)) {
                saved = store.setTargetViewportSpec(
                    packageName,
                    ViewportTargetSpec.relativeScale(scaleMilliPercent),
                )
                saved = store.setTargetViewportApplyMode(packageName, normalizedMode) && saved
            } else {
                val widthDp = intent.getIntExtra(EXTRA_VIEWPORT_WIDTH_DP, 0)
                if (widthDp > 0 && ViewportApplyMode.isEnabled(normalizedMode)) {
                    saved = store.setTargetViewportWidthDp(packageName, widthDp)
                    saved = store.setTargetViewportApplyMode(packageName, normalizedMode) && saved
                } else {
                    saved = store.clearTargetViewportWidthDp(packageName)
                }
            }
        }
        if (editFontScale) {
            val percent = intent.getIntExtra(EXTRA_FONT_SCALE_PERCENT, 0)
            val normalizedMode = FontApplyMode.normalize(intent.getStringExtra(EXTRA_FONT_MODE))
            if (percent > 0 && FontApplyMode.isEnabled(normalizedMode)) {
                saved = store.setTargetFontScalePercent(packageName, percent) && saved
                saved = store.setTargetFontApplyMode(packageName, normalizedMode) && saved
            } else {
                saved = store.clearTargetFontScalePercent(packageName) && saved
            }
        }
        if (intent.hasExtra(EXTRA_SAFE_MODE)) {
            saved = store.setSystemServerSafeModeEnabled(
                intent.getBooleanExtra(
                    EXTRA_SAFE_MODE,
                    true
                )
            ) && saved
        }
        if (intent.hasExtra(EXTRA_LOG_ENABLED)) {
            val enabled = intent.getBooleanExtra(EXTRA_LOG_ENABLED, false)
            saved = store.setGlobalLogEnabled(enabled) && saved
            DpisLog.setLoggingEnabled(enabled)
        }
        if (intent.hasExtra(EXTRA_FONT_DEBUG_OVERLAY_ENABLED)) {
            saved = store.setFontDebugOverlayEnabled(
                intent.getBooleanExtra(EXTRA_FONT_DEBUG_OVERLAY_ENABLED, false),
            ) && saved
        }
        if (editViewport || editFontScale) {
            // Clearing the last property makes Modern consult its remote snapshot on the next install.
            RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        }
        val restart = intent.getBooleanExtra(EXTRA_RESTART, false)
        val appContext = context.applicationContext
        when {
            editViewport -> PackageRuntimeProperties.shared.syncAfterSaveAsync(packageName, store) {
                if (restart) restartTarget(appContext, packageName)
            }
            editFontScale -> PackageRuntimeProperties.shared.syncFontScaleAsync(packageName, store) {
                if (restart) restartTarget(appContext, packageName)
            }
            restart -> Thread({ restartTarget(appContext, packageName) }, "DPIS-debug-config-runtime").apply {
                isDaemon = true
            }.start()
        }
        Log.i(
            TAG,
            "package=$packageName, saved=$saved" +
                    ", viewportWidthDp=${store.getTargetViewportWidthDp(packageName)}" +
                    ", viewportMode=${store.getTargetViewportApplyMode(packageName)}" +
                    ", fontScalePercent=${store.getTargetFontScalePercent(packageName)}" +
                    ", fontMode=${store.getTargetFontApplyMode(packageName)}" +
                    ", systemServerSafeMode=${store.isSystemServerSafeModeEnabled()}" +
                    ", logEnabled=${store.isGlobalLogEnabled()}" +
                    ", fontDebugOverlayEnabled=${store.isFontDebugOverlayEnabled}" +
                    ", restart=$restart",
        )
    }

    private fun restartTarget(context: Context, packageName: String) {
        try {
            Thread.sleep(400L)
            RootAppProcessLauncher(context).restart(packageName)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
