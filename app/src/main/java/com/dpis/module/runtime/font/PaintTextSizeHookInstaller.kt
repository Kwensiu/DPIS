package com.dpis.module.runtime.font

import android.graphics.Paint
import android.text.TextPaint
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.fonts.FontDebugStatsReporter
import com.dpis.module.fonts.FontMutationScheduler
import com.dpis.module.fonts.PaintProvenanceTracker
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.HookBackend.HookBuilder
import com.dpis.module.runtime.hooks.HookBackend.Hooker
import com.dpis.module.runtime.hooks.HookCapabilities
import java.lang.reflect.Method

internal object PaintTextSizeHookInstaller {
    private const val HOT_LOG_INTERVAL = 32
    private const val HOOK_ID_PAINT_SET_TEXT_SIZE = "paint_set_text_size"
    private const val HOOK_ID_TEXTPAINT_SET_TEXT_SIZE = "textpaint_set_text_size"

    @Throws(ReflectiveOperationException::class)
    fun installPaintTextSizeHooks(
        xposed: HookBackend,
        factor: Float,
        targetPercent: Int?,
        packageName: String?,
        apiCapabilities: HookCapabilities
    ) {
        val paintSetTextSize = Paint::class.java.getDeclaredMethod(
            "setTextSize", Float::class.javaPrimitiveType
        )
        installPaintTextSizeHook(
            xposed, paintSetTextSize, HOOK_ID_PAINT_SET_TEXT_SIZE, "paint_text_size_fallback",
            "paint-size", "Paint.setTextSize fallback applied", "Paint.setTextSize override",
            factor, targetPercent, packageName, apiCapabilities
        )
        try {
            val textPaintSetTextSize =
                TextPaint::class.java.getMethod("setTextSize", Float::class.javaPrimitiveType)
            if (textPaintSetTextSize == paintSetTextSize) {
                return
            }
            installPaintTextSizeHook(
                xposed, textPaintSetTextSize, HOOK_ID_TEXTPAINT_SET_TEXT_SIZE,
                "textpaint_text_size_fallback", "textpaint-size",
                "TextPaint.setTextSize fallback applied", "TextPaint.setTextSize override",
                factor, targetPercent, packageName, apiCapabilities
            )
        } catch (t: Throwable) {
            ForceTextSizeDiagnostics.logIfChanged(
                ForceTextSizeDiagnostics.buildFontLogKey(packageName, "textpaint-hook-skip"),
                "DPIS_FONT TextPaint.setTextSize hook skipped: "
                        + t.javaClass.getSimpleName()
            )
        }
    }

    private fun installPaintTextSizeHook(
        xposed: HookBackend,
        method: Method,
        hookId: String,
        eventName: String,
        sampleName: String,
        appliedMessage: String,
        overrideLabel: String,
        factor: Float,
        targetPercent: Int?,
        packageName: String?,
        apiCapabilities: HookCapabilities
    ) {
        apiCapabilities.applyStableHookId<HookBuilder>(
            xposed.hook(method).setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE), hookId
        ).intercept(Hooker { chain: HookBackend.Chain ->
                    if (true == ForceTextSizeHookRuntime.INTERNAL_UPDATE.get()) {
                        return@Hooker chain.proceed()
                    }
                    if (!TextSizePolicy.isTargetPercentActive(targetPercent)) {
                        return@Hooker chain.proceed()
                    }
                    val thisObject = chain.thisObject
                    if (thisObject !is Paint) {
                        return@Hooker chain.proceed()
                    }
                    val incoming = chain.getArg(0) as Float
                    val currentPx = thisObject.textSize
                    PaintProvenanceTracker.invalidateIfDrifted(thisObject, currentPx)
                    val transactionTarget = FontMutationScheduler.currentTransactionTarget()
                    val alreadyApplied = PaintProvenanceTracker.isKnownApplied(thisObject, incoming, factor)
                    var targetPx = PaintProvenanceTracker.resolveScaled(thisObject, incoming, factor)
                    var strongerDomainOwns = ForceTextSizeHookRuntime.isInsideTextViewSetTextSize
                    var decision = FontMutationScheduler.decide(
                        incoming, currentPx, targetPx, factor, strongerDomainOwns,
                        transactionTarget, alreadyApplied
                    )
                    var detailSuffix = ""
                    if (decision.action() == FontMutationScheduler.Action.APPLY) {
                        val trace = Thread.currentThread().stackTrace
                        strongerDomainOwns = strongerDomainOwns ||
                                ForceTextSizeHookRuntime.isPaintSizeOwnedByTextLayout(trace)
                        if (strongerDomainOwns) {
                            decision = FontMutationScheduler.decide(
                                incoming, currentPx, targetPx, factor, true,
                                transactionTarget, alreadyApplied
                            )
                            detailSuffix =
                                ForceTextSizeDiagnostics.summarizePaintFallbackStack(trace)
                        }
                    }
                    if (decision.action() != FontMutationScheduler.Action.APPLY) {
                        if (decision.action() == FontMutationScheduler.Action.KEEP_CURRENT) {
                            RuntimeHotPathEvents.kept(
                                packageName,
                                eventName,
                                ("reason=current_target, paint="
                                        + thisObject.javaClass.getName()
                                        + ", factor=" + factor
                                        + ", percent=" + targetPercent)
                            )
                            return@Hooker null
                        }
                        if (decision.action() == FontMutationScheduler.Action.PASS_THROUGH) {
                            PaintProvenanceTracker.recordApplied(thisObject, incoming, factor)
                            RuntimeHotPathEvents.kept(
                                packageName,
                                eventName,
                                "reason=transaction_target, paint=" + thisObject.javaClass.getName()
                            )
                        }
                        return@Hooker chain.proceed()
                    }
                    val detail = ("paint=" + thisObject.javaClass.getName()
                            + ", in=" + incoming
                            + ", out=" + decision.targetPx()
                            + ", factor=" + factor
                            + ", percent=" + targetPercent
                            + detailSuffix)
                    RuntimeHotPathEvents.begin(
                        packageName,
                        eventName,
                        detail
                    )
                    var result: Any?
                    try {
                        result = FontMutationScheduler.withMutation(decision.targetPx(), factor) {
                            chain.proceed(arrayOf<Any?>(decision.targetPx()))
                        }
                        PaintProvenanceTracker.recordApplied(
                            thisObject,
                            decision.targetPx(),
                            factor
                        )
                        RuntimeHotPathEvents.applied(
                            packageName,
                            eventName,
                            detail
                        )
                        ForceTextSizeDiagnostics.bridgeMutationAppliedIfChanged(
                            xposed,
                            packageName,
                            hookId,
                            appliedMessage
                        )
                    } finally {
                        RuntimeHotPathEvents.end(
                            packageName,
                            eventName,
                            detail
                        )
                    }
            if (ForceTextSizeDiagnostics.verboseFontLogsEnabled && DpisLog.isLoggingEnabled()) {
                ForceTextSizeDiagnostics.logSampled(
                    ForceTextSizeDiagnostics.buildHotFontLogKey(packageName, sampleName),
                            ("DPIS_FONT " + overrideLabel + ": in=" + incoming
                                    + ", out=" + decision.targetPx()
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent),
                            HOT_LOG_INTERVAL
                        )
                ForceTextSizeDiagnostics.logCallerSample(packageName, sampleName)
                    }
                    FontDebugStatsReporter.record(
                        sampleName,
                        thisObject.javaClass.getName(),
                        null
                    )
                    result
                })
    }

    @JvmStatic
    internal fun resolvePaintFallbackDecisionForTest(
        paint: Any?,
        incomingPx: Float,
        currentPx: Float,
        factor: Float,
        strongerDomainOwns: Boolean
    ): FontMutationScheduler.Decision {
        val targetPx = PaintProvenanceTracker.resolveScaled(paint, incomingPx, factor)
        return FontMutationScheduler.decide(
            incomingPx,
            currentPx,
            targetPx,
            factor,
            strongerDomainOwns,
            null,
            PaintProvenanceTracker.isKnownApplied(paint, incomingPx, factor)
        )
    }
}
