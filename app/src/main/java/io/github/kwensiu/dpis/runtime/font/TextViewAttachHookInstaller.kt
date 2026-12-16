package io.github.kwensiu.dpis.runtime.font

import android.view.View
import android.widget.TextView
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsReporter
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration.FontDomainPlan
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import java.lang.reflect.Method

internal object TextViewAttachHookInstaller {
    private const val HOT_LOG_INTERVAL = 32
    private const val HOOK_ID_TEXTVIEW_ATTACH = "textview_on_attached_to_window"

    fun install(
        xposed: HookBackend,
        textViewClass: Class<*>,
        factor: Float,
        targetPercent: Int?,
        packageName: String?,
        domainPlan: FontDomainPlan?,
        apiCapabilities: HookCapabilities
    ) {
try {
            val onAttachedToWindowMethod = findOnAttachedToWindowMethod(textViewClass)
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(onAttachedToWindowMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_TEXTVIEW_ATTACH
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    val result = chain.proceed()
                    if (!TextSizePolicy.isTargetPercentActive(targetPercent)) {
                        return@Hooker result
                    }
                    val thisObject = chain.thisObject
                    if (thisObject !is TextView) {
                        return@Hooker result
                    }
                    if (ForceTextSizeTargets.shouldKeepCurrentTextViewFallback(
                            thisObject,
                            factor
                        )
                    ) {
                        ForceTextSizeDiagnostics.recordCurrentPxKeptHotPath(
                            packageName,
                            thisObject,
                            factor,
                            targetPercent
                        )
                        return@Hooker result
                    }
                    val incomingPx = thisObject.textSize
                    val detail = ForceTextSizeDiagnostics.currentPxFallbackDetail(
                        thisObject.javaClass.name,
                        incomingPx,
                        ForceTextSizeTargets.expectedCurrentPxFallback(
                            thisObject,
                            factor
                        ),
                        factor,
                        targetPercent
                    )
                    RuntimeHotPathEvents.begin(
                        packageName,
                        "textview_current_px_fallback",
                        detail
                    )
                    if (ForceTextSizeTargets.applyTextViewSizeOverride(
                            thisObject,
                            factor,
                            domainPlan
                        )
                    ) {
                        RuntimeHotPathEvents.applied(
                            packageName,
                            "textview_current_px_fallback",
                            detail
                        )
                        ForceTextSizeDiagnostics.bridgeMutationAppliedIfChanged(
                            xposed,
                            packageName,
                            HOOK_ID_TEXTVIEW_ATTACH,
                            "TextView attach fallback applied"
                        )
                        if (ForceTextSizeDiagnostics.verboseFontLogsEnabled && DpisLog.isLoggingEnabled()) {
                            ForceTextSizeDiagnostics.logSampled(
                                ForceTextSizeDiagnostics.buildHotFontLogKey(
                                    packageName,
                                    "textview-attach-" + thisObject.javaClass.name
                                ),
                                ("DPIS_FONT TextView attach override: " + detail),
                                HOT_LOG_INTERVAL
                            )
                        }
                        DebugStatsReporter.record(
                            "textview-attach",
                            thisObject.javaClass.name,
                            thisObject.context
                        )
                    } else {
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            "textview_current_px_fallback",
                            "reason=no_change_or_stronger_provenance, " + detail
                        )
                    }
                    RuntimeHotPathEvents.end(
                        packageName,
                        "textview_current_px_fallback",
                        detail
                    )
                    result
                })
    ForceTextSizeDiagnostics.logIfChanged(
        ForceTextSizeDiagnostics.buildFontLogKey(packageName, "textview-attach-hook"),
                "DPIS_FONT TextView attach hook ready"
            )
        } catch (t: Throwable) {
    ForceTextSizeDiagnostics.logIfChanged(
        ForceTextSizeDiagnostics.buildFontLogKey(packageName, "textview-attach-hook-skip"),
                "DPIS_FONT TextView attach hook skipped: "
                        + t.javaClass.simpleName
            )
        }
    }

    @Throws(NoSuchMethodException::class)
    private fun findOnAttachedToWindowMethod(textViewClass: Class<*>): Method {
        try {
            return textViewClass.getDeclaredMethod("onAttachedToWindow")
        } catch (ignored: NoSuchMethodException) {
            return View::class.java.getDeclaredMethod("onAttachedToWindow")
        }
    }
}
