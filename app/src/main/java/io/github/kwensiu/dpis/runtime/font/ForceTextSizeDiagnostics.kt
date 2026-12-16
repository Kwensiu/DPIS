package io.github.kwensiu.dpis.runtime.font

import android.util.Log
import android.widget.TextView
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import kotlin.concurrent.Volatile

internal object ForceTextSizeDiagnostics {
    private const val BRIDGE_LOG_PREFIX = "DPIS "
    private const val FONT_LOG_KEY_PREFIX = "font"
    private const val FONT_HOT_LOG_KEY_PREFIX = "font-hot"
    private const val BRIDGE_LOG_KEY_PREFIX = "font-bridge"
    private val LAST_MESSAGES get() = TextSizeRuntimeState.lastMessages
    private val HOT_LOG_COUNTS get() = TextSizeRuntimeState.hotLogCounts
    private val CALLER_SAMPLE_COUNTS get() = TextSizeRuntimeState.callerSampleCounts
    private val CALLER_SOURCE_COUNTS get() = TextSizeRuntimeState.callerSourceCounts
    private const val MAX_SAMPLES_PER_CALLER = 1
    private const val MAX_SAMPLES_PER_SOURCE = 1
    private const val HOT_LOG_INTERVAL = 32
    private const val MAX_STACK_FRAMES = 6
    private const val SLOW_TEXT_MUTATION_THRESHOLD_NS = 1000000L

    @Volatile
    internal var verboseFontLogsEnabled = false

    internal fun resetForHotReload() {
        LAST_MESSAGES.clear()
        HOT_LOG_COUNTS.clear()
        CALLER_SAMPLE_COUNTS.clear()
        CALLER_SOURCE_COUNTS.clear()
        verboseFontLogsEnabled = false
    }

    internal fun currentPxFallbackDetail(
        viewClassName: String,
        incomingPx: Float,
        outgoingPx: Float,
        factor: Float,
        targetPercent: Int?,
        reason: String? = null
    ): String {
        val prefix = if (reason.isNullOrEmpty()) "" else "reason=$reason, "
        return (prefix
                + "view=" + viewClassName
                + ", in=" + incomingPx
                + ", out=" + outgoingPx
                + ", factor=" + factor
                + ", percent=" + targetPercent)
    }

    internal fun recordCurrentPxReinforceHotPath(
        packageName: String?,
        textView: TextView,
        factor: Float,
        targetPercent: Int?,
        incomingPx: Float,
        outgoingPx: Float
    ) {
        val detail = currentPxFallbackDetail(
            textView.javaClass.name,
            incomingPx,
            outgoingPx,
            factor,
            targetPercent,
            "set_text_reinforce"
        )
        RuntimeHotPathEvents.begin(
            packageName,
            "textview_current_px_fallback",
            detail
        )
        RuntimeHotPathEvents.applied(
            packageName,
            "textview_current_px_fallback",
            detail
        )
        RuntimeHotPathEvents.end(
            packageName,
            "textview_current_px_fallback",
            detail
        )
    }

    internal fun recordSlowTextMutationEvidence(
        packageName: String?,
        routeName: String?,
        detail: String?,
        frameworkDurationNs: Long,
        bookkeepingDurationNs: Long,
        diagnosticCaptureActive: Boolean
    ) {
        val totalDurationNs = frameworkDurationNs + bookkeepingDurationNs
        if (totalDurationNs < SLOW_TEXT_MUTATION_THRESHOLD_NS
            || !diagnosticCaptureActive
        ) {
            return
        }
        RuntimeHotPathEvents.event(
            packageName,
            "font",
            routeName,
            "slow_mutation_breakdown",
            (detail
                    + ",frameworkUs=" + (frameworkDurationNs / 1000L)
                    + ",bookkeepingUs=" + (bookkeepingDurationNs / 1000L)
                    + ",totalUs=" + (totalDurationNs / 1000L))
        )
    }

    internal fun recordCurrentPxKeptHotPath(
        packageName: String?,
        textView: TextView,
        factor: Float,
        targetPercent: Int?
    ) {
        val currentPx = textView.textSize
        val detail = currentPxFallbackDetail(
            textView.javaClass.name,
            currentPx,
            currentPx,
            factor,
            targetPercent,
            "current_target"
        )
        // Kept is an aggregate-only outcome; do not create begin/end rows for
        // a callback that performed no mutation.
        RuntimeHotPathEvents.kept(
            packageName,
            "textview_current_px_fallback",
            detail
        )
    }

    internal fun logIfChanged(key: String?, message: String) {
        val previous = LAST_MESSAGES.put(key, message)
        if (message != previous) {
            DpisLog.i(message)
        }
    }

    internal fun bridgeMutationAppliedIfChanged(
        xposed: HookBackend?,
        packageName: String?,
        hookId: String?,
        eventName: String?
    ) {
        bridgeLogIfChanged(
            xposed,
            buildBridgeLogKey(packageName, hookId),
            "DPIS_FONT " + eventName + ": package=" + packageName + ", hookId=" + hookId
        )
    }

    private fun bridgeLogIfChanged(xposed: HookBackend?, key: String?, message: String) {
        val previous = LAST_MESSAGES.put(key, message)
        if (message != previous) {
            bridgeLog(xposed, message)
        }
    }

    internal fun logSampled(key: String?, message: String?, interval: Int) {
        if (!verboseFontLogsEnabled) {
            return
        }
        if (interval <= 1) {
            DpisLog.i(message)
            return
        }
        val count = HOT_LOG_COUNTS.getOrDefault(key, 0)!! + 1
        HOT_LOG_COUNTS.put(key, count)
        if (count == 1 || (count % interval) == 0) {
            DpisLog.i(message + ", sample=" + count)
        }
    }

    internal fun buildFontLogKey(packageName: String?, suffix: String?): String {
        val pkg = if (packageName == null) "unknown" else packageName
        return pkg + ":" + FONT_LOG_KEY_PREFIX + ":" + suffix
    }

    internal fun buildHotFontLogKey(packageName: String?, suffix: String?): String {
        val pkg = if (packageName == null) "unknown" else packageName
        return pkg + ":" + FONT_HOT_LOG_KEY_PREFIX + ":" + suffix
    }

    private fun buildBridgeLogKey(packageName: String?, hookId: String?): String {
        val pkg = if (packageName == null) "unknown" else packageName
        val id = if (hookId == null) "unknown" else hookId
        return pkg + ":" + BRIDGE_LOG_KEY_PREFIX + ":" + id
    }

    internal fun logCallerSample(packageName: String?, sourceTag: String?) {
        if (!verboseFontLogsEnabled || !DpisLog.isLoggingEnabled()) {
            return
        }
        val sourceCount = CALLER_SOURCE_COUNTS.getOrDefault(sourceTag, 0)!!
        if (sourceCount >= MAX_SAMPLES_PER_SOURCE) {
            return
        }
        val stackSummary = summarizeStack(Thread.currentThread().stackTrace)
        if (stackSummary == null || stackSummary.isEmpty()) {
            return
        }
        val callerKey = sourceTag + "|" + stackSummary
        val count = CALLER_SAMPLE_COUNTS.getOrDefault(callerKey, 0)!!
        if (count >= MAX_SAMPLES_PER_CALLER) {
            return
        }
        CALLER_SAMPLE_COUNTS.put(callerKey, count + 1)
        CALLER_SOURCE_COUNTS.put(sourceTag, sourceCount + 1)
        DpisLog.i("DPIS_FONT caller(" + packageName + "," + sourceTag + "): " + stackSummary)
    }

    private fun summarizeStack(trace: Array<StackTraceElement?>?): String? {
        if (trace == null) {
            return null
        }
        val builder = StringBuilder()
        var added = 0
        for (element in trace) {
            if (element == null) {
                continue
            }
            val className = element.className
            if (className == null) {
                continue
            }
            if (className.startsWith("java.lang.Thread")
                || className.startsWith("de.robv.android.xposed")
                || className.startsWith("io.github.libxposed")
                || className.startsWith("io.github.kwensiu.dpis.ForceTextSizeHookInstaller")
            ) {
                continue
            }
            if (builder.length > 0) {
                builder.append(" <- ")
            }
            builder.append(className)
                .append("#")
                .append(element.methodName)
                .append(":")
                .append(element.lineNumber)
            added++
            if (added >= MAX_STACK_FRAMES) {
                break
            }
        }
        return builder.toString()
    }

    internal fun summarizePaintFallbackStack(trace: Array<StackTraceElement?>?): String {
        if (trace == null) {
            return ""
        }
        val builder = StringBuilder()
        var added = 0
        for (element in trace) {
            if (element == null) {
                continue
            }
            val className = element.className
            if (className == null || className.startsWith("java.lang.Thread")
                || className.startsWith("de.robv.android.xposed")
                || className.startsWith("io.github.libxposed")
                || className.startsWith("io.github.kwensiu.dpis.ForceTextSizeHookInstaller")
                || "android.graphics.Paint" == className
                || "android.text.TextPaint" == className
            ) {
                continue
            }
            if (builder.length > 0) {
                builder.append(" <- ")
            }
            builder.append(className)
                .append("#")
                .append(element.methodName)
                .append(":")
                .append(element.lineNumber)
            added++
            if (added >= MAX_STACK_FRAMES) {
                break
            }
        }
        return builder.toString()
    }

    internal fun bridgeLog(xposed: HookBackend?, message: String?) {
        if (xposed == null || (!BuildConfig.DEBUG && !DpisLog.isLoggingEnabled())) {
            return
        }
        try {
            xposed.log(Log.INFO, DpisLog.TAG, BRIDGE_LOG_PREFIX + message)
        } catch (ignored: Throwable) {
            // Bridge evidence must not affect target app behavior.
        }
    }
}
