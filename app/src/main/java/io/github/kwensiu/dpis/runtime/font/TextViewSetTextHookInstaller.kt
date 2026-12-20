package io.github.kwensiu.dpis.runtime.font

import android.text.Spanned
import android.widget.TextView
import android.widget.TextView.BufferType
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsReporter
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration.FontDomainPlan
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities

internal object TextViewSetTextHookInstaller {
    private const val HOT_LOG_INTERVAL = 32
    private const val HOOK_ID_TEXTVIEW_SET_TEXT = "textview_set_text"

    fun install(
        xposed: HookBackend,
        textViewClass: Class<*>,
        factor: Float,
        targetPercent: Int?,
        packageName: String?,
        domainPlan: FontDomainPlan?,
        apiCapabilities: HookCapabilities
    ) {
val setTextMethod = textViewClass.getDeclaredMethod(
            "setText", CharSequence::class.java, BufferType::class.java
        )
        apiCapabilities.applyStableHookId<HookBuilder>(
            xposed.hook(setTextMethod)
                .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
            HOOK_ID_TEXTVIEW_SET_TEXT
        )
            .intercept(Hooker { chain: HookBackend.Chain ->
                if (true == ForceTextSizeHookRuntime.INTERNAL_TEXT_UPDATE.get()) {
                    return@Hooker chain.proceed()
                }
                if (!TextSizePolicy.isTargetPercentActive(targetPercent)) {
                    return@Hooker chain.proceed()
                }
                val thisObject = chain.thisObject
                if (thisObject !is TextView) {
                    return@Hooker chain.proceed()
                }
                // Text updates can arrive before attach/appearance callbacks; use the shared
                // current-px fallback here so no widget class needs a special-case path.
                if (TextSizePolicy.shouldInstallCurrentPxTextViewFallbacks(domainPlan)) {
                    ForceTextSizeTargets.applyTextViewSizeOverride(
                        thisObject,
                        factor,
                        domainPlan
                    )
                }
                val sourceText = chain.getArg(0) as CharSequence?
                if (sourceText !is Spanned) {
                    val result = chain.proceed()
                    reinforceOrKeepCurrentPx(
                        thisObject, factor, targetPercent, packageName, domainPlan
                    )
                    return@Hooker result
                }
                val patched = TextSpanScaler.scale(sourceText, factor)
                if (patched === sourceText) {
                    val result = chain.proceed()
                    reinforceOrKeepCurrentPx(
                        thisObject, factor, targetPercent, packageName, domainPlan
                    )
                    return@Hooker result
                }
                val bufferType = chain.getArg(1) as BufferType?
                val detail = ("view=" + thisObject.javaClass.name
                        + ", factor=" + factor
                        + ", percent=" + targetPercent
                        + ", length=" + patched.length)
                RuntimeHotPathEvents.begin(
                    packageName,
                    "textview_span_rewrite",
                    detail
                )
                ForceTextSizeHookRuntime.INTERNAL_TEXT_UPDATE.set(true)
                try {
                    thisObject.setText(patched, bufferType)
                    RuntimeHotPathEvents.applied(
                        packageName,
                        "textview_span_rewrite",
                        detail
                    )
                    ForceTextSizeDiagnostics.bridgeMutationAppliedIfChanged(
                        xposed,
                        packageName,
                        HOOK_ID_TEXTVIEW_SET_TEXT,
                        "TextView span rewrite applied"
                    )
                } finally {
                    ForceTextSizeHookRuntime.INTERNAL_TEXT_UPDATE.remove()
                    RuntimeHotPathEvents.end(
                        packageName,
                        "textview_span_rewrite",
                        detail
                    )
                }
                reinforceOrKeepCurrentPx(
                    thisObject, factor, targetPercent, packageName, domainPlan
                )
                if (ForceTextSizeDiagnostics.verboseFontLogsEnabled && DpisLog.isLoggingEnabled()) {
                    ForceTextSizeDiagnostics.logSampled(
                        ForceTextSizeDiagnostics.buildHotFontLogKey(
                            packageName, "textview-span-" + thisObject.javaClass.name
                        ),
                        ("DPIS_FONT TextView span override: view="
                                + thisObject.javaClass.name
                                + ", factor=" + factor
                                + ", percent=" + targetPercent
                                + ", length=" + patched.length),
                        HOT_LOG_INTERVAL
                    )
                }
                DebugStatsReporter.record(
                    "textview-span",
                    thisObject.javaClass.name,
                    thisObject.context
                )
                null
            })
    }

    private fun reinforceOrKeepCurrentPx(
        textView: TextView,
        factor: Float,
        targetPercent: Int?,
        packageName: String?,
        domainPlan: FontDomainPlan?
    ) {
        val incomingPx = textView.textSize
        if (ForceTextSizeTargets.reinforceTextViewTarget(textView, factor, domainPlan)) {
            ForceTextSizeDiagnostics.recordCurrentPxReinforceHotPath(
                packageName,
                textView,
                factor,
                targetPercent,
                incomingPx,
                textView.textSize
            )
            DebugStatsReporter.record(
                "textview-settext-reinforce",
                textView.javaClass.name,
                textView.context
            )
        } else if (ForceTextSizeTargets.shouldKeepCurrentTextViewFallback(textView, factor)) {
            ForceTextSizeDiagnostics.recordCurrentPxKeptHotPath(
                packageName, textView, factor, targetPercent
            )
        }
    }
}
