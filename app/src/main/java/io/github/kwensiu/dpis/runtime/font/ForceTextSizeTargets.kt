package io.github.kwensiu.dpis.runtime.font

import android.util.TypedValue
import android.view.View
import android.widget.TextView
import io.github.kwensiu.dpis.fonts.runtime.FieldRewriteMath
import io.github.kwensiu.dpis.fonts.runtime.MutationScheduler
import io.github.kwensiu.dpis.fonts.diagnostics.TextViewProvenanceTracker
import io.github.kwensiu.dpis.fonts.diagnostics.TextViewProvenanceTracker.UnitKind
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration.FontDomainPlan
import io.github.kwensiu.dpis.runtime.font.ForceTextSizeHookRuntime.INTERNAL_UPDATE
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

internal object ForceTextSizeTargets {
    private val TEXT_VIEW_BASE_TEXT_SIZES get() = TextSizeRuntimeState.textViewBaseTextSizes
    private val COMMENT_TEXT_BASE_TEXT_SIZES get() = TextSizeRuntimeState.commentTextBaseTextSizes
    private val LAST_TARGET_TEXT_SIZES: MutableMap<TextView?, TargetTextSize?> =
        Collections.synchronizedMap<TextView?, TargetTextSize?>(
            WeakHashMap<TextView?, TargetTextSize?>()
        )
    private const val SIZE_EPSILON_PX = 0.5f

    internal fun resetForHotReload() {
        LAST_TARGET_TEXT_SIZES.clear()
        TEXT_VIEW_BASE_TEXT_SIZES.clear()
        COMMENT_TEXT_BASE_TEXT_SIZES.clear()
        TextViewProvenanceTracker.resetForHotReload()
    }

    internal fun reinforceTextViewTarget(
        textView: TextView?,
        factor: Float,
        domainPlan: FontDomainPlan?
    ): Boolean {
        if (textView == null) {
            return false
        }
        val target = LAST_TARGET_TEXT_SIZES.get(textView)
        var desiredPx = if (target != null && target.matchesFactor(factor))
            target.px
        else
            null
        if (desiredPx == null || desiredPx <= 0f) {
            if (!isCommentLikeNode(textView) || !TextSizePolicy.isScaleFactorActive(factor)) {
                return false
            }
            if (TextViewProvenanceTracker.hasStrongerProvenanceForCurrentPxFallback(
                    textView, factor
                )
            ) {
                return false
            }
            val currentPx = textView.textSize
            desiredPx = FieldRewriteMath.resolveScaledTextSize<TextView?>(
                currentPx, factor, COMMENT_TEXT_BASE_TEXT_SIZES, textView
            )
            if (desiredPx <= 0f) {
                return false
            }
        }
        if (!shouldApplyTargetSize(textView, desiredPx)) {
            return false
        }
        INTERNAL_UPDATE.set(true)
        try {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, desiredPx)
            markAppliedTargetSize(textView, desiredPx, factor)
            return true
        } finally {
            INTERNAL_UPDATE.remove()
        }
    }

    internal fun expectedCurrentPxFallback(
        textView: TextView,
        factor: Float
    ): Float {
        return FieldRewriteMath.resolveScaledTextSize(
            textView.textSize, factor, TEXT_VIEW_BASE_TEXT_SIZES, textView
        )
    }

    private fun isCommentLikeNode(textView: TextView?): Boolean {
        if (textView == null) {
            return false
        }
        if (containsCommentHint(textView.javaClass.name)) {
            return true
        }
        try {
            val viewId = textView.id
            if (viewId != View.NO_ID) {
                val entryName = textView.resources.getResourceEntryName(viewId)
                if (containsCommentHint(entryName)) {
                    return true
                }
            }
        } catch (ignored: Throwable) {
        }
        var parent = textView.parent
        var depth = 0
        while (parent != null && depth < 4) {
            if (containsCommentHint(parent.javaClass.name)) {
                return true
            }
            parent = parent.parent
            depth++
        }
        return false
    }

    private fun containsCommentHint(text: String?): Boolean {
        return FieldRewriteMath.containsCommentHint(text)
    }

    internal fun applyTextViewSizeOverride(
        textView: TextView,
        factor: Float,
        domainPlan: FontDomainPlan?
    ): Boolean {
        val currentPx = textView.textSize
        if (isKnownAppliedTextSize(textView, currentPx, factor)) {
            return false
        }
        if (TextViewProvenanceTracker.hasStrongerProvenanceForCurrentPxFallback(
                textView, factor
            )
        ) {
            return false
        }
        val expectedPx = FieldRewriteMath.resolveScaledTextSize<TextView?>(
            currentPx, factor, TEXT_VIEW_BASE_TEXT_SIZES, textView
        )
        if (!shouldApplyTargetSize(textView, expectedPx)) {
            return false
        }
        INTERNAL_UPDATE.set(true)
        try {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, expectedPx)
            markAppliedTargetSize(textView, expectedPx, factor)
            TextViewProvenanceTracker.recordApplied(
                textView,
                currentPx,
                expectedPx,
                factor,
                TextViewProvenanceTracker.Source.TEXTVIEW_CURRENT_PX_FALLBACK,
                UnitKind.UNKNOWN
            )
            return true
        } finally {
            INTERNAL_UPDATE.remove()
        }
    }

    /**
     * Distinguishes a no-op owned by this fallback route from an observation
     * that was intentionally left to a stronger font domain.
     */
    internal fun shouldKeepCurrentTextViewFallback(
        textView: TextView,
        factor: Float
    ): Boolean {
        val currentPx = textView.textSize
        if (isKnownAppliedTextSize(textView, currentPx, factor)) {
            return true
        }
        if (TextViewProvenanceTracker.hasStrongerProvenanceForCurrentPxFallback(
                textView, factor
            )
        ) {
            return false
        }
        val expectedPx = FieldRewriteMath.resolveScaledTextSize<TextView?>(
            currentPx, factor, TEXT_VIEW_BASE_TEXT_SIZES, textView
        )
        return expectedPx > 0f && !shouldApplyTargetSize(textView, expectedPx)
    }

    internal fun shouldApplyTargetSize(textView: TextView?, targetPx: Float): Boolean {
        if (textView == null || targetPx <= 0f) {
            return false
        }
        val currentPx = textView.textSize
        return abs(currentPx - targetPx) >= SIZE_EPSILON_PX
    }

    internal fun shouldKeepCurrentTextViewTarget(
        textView: TextView?,
        incomingPx: Float,
        factor: Float
    ): Boolean {
        if (textView == null || incomingPx <= 0f) {
            return false
        }
        val currentPx = textView.textSize
        val target = LAST_TARGET_TEXT_SIZES.get(textView)
        var targetPx = if (target != null && target.matchesFactor(factor))
            target.px
        else
            null
        if (targetPx == null) {
            targetPx = TextViewProvenanceTracker.appliedTargetForFactor(textView, factor)
        }
        if (targetPx == null) {
            return false
        }
        val basePx = TEXT_VIEW_BASE_TEXT_SIZES.get(textView)
        return !(basePx == null
                || (!FieldRewriteMath.approximatelyEqual(incomingPx, basePx)
                && !FieldRewriteMath.approximatelyEqual(incomingPx, targetPx))) && MutationScheduler.decide(
            incomingPx,
            currentPx,
            targetPx,
            factor,
            false
        ).action() == MutationScheduler.Action.KEEP_CURRENT
    }

    internal fun markAppliedTargetSize(textView: TextView?, targetPx: Float, factor: Float) {
        if (textView == null || targetPx <= 0f) {
            return
        }
        val previous = LAST_TARGET_TEXT_SIZES.get(textView)
        if (previous != null && previous.px.compareTo(targetPx) == 0 && previous.matchesFactor(
                factor
            )
        ) {
            return
        }
        LAST_TARGET_TEXT_SIZES.put(textView, TargetTextSize(targetPx, factor))
    }

    internal fun isKnownAppliedTextSize(
        textView: TextView?,
        currentPx: Float,
        factor: Float
    ): Boolean {
        if (textView == null || currentPx <= 0f) {
            return false
        }
        val target = LAST_TARGET_TEXT_SIZES.get(textView)
        return target != null && target.matchesFactor(factor)
                && FieldRewriteMath.isKnownScaledTextSize(
            currentPx,
            factor,
            target.px
        )
    }

    internal fun recordTextViewBase(
        textView: TextView?,
        basePx: Float,
        factor: Float
    ) {
        if (textView == null || basePx <= 0f) {
            return
        }
        if (FieldRewriteMath.shouldRecordTextBase(
                basePx,
                factor,
                TEXT_VIEW_BASE_TEXT_SIZES.get(textView),
                targetPx(textView, factor)
            )
        ) {
            TEXT_VIEW_BASE_TEXT_SIZES.put(textView, basePx)
        }
    }

    private fun targetPx(textView: TextView?, factor: Float): Float? {
        val target = LAST_TARGET_TEXT_SIZES.get(textView)
        return if (target != null && target.matchesFactor(factor)) target.px else null
    }

    internal fun recordResourcesHandledTextSize(
        textView: TextView?,
        currentPx: Float,
        factor: Float
    ) {
        if (textView == null || currentPx <= 0f || !TextSizePolicy.isScaleFactorActive(factor)) {
            return
        }
        val inferredBasePx = currentPx / factor
        if (inferredBasePx > 0f) {
            TEXT_VIEW_BASE_TEXT_SIZES.put(textView, inferredBasePx)
        }
        markAppliedTargetSize(textView, currentPx, factor)
        TextViewProvenanceTracker.recordResourcesHandled(textView, currentPx, factor)
    }

    internal fun recordTextViewRewrite(
        textView: TextView?,
        originalPx: Float,
        forcedPx: Float,
        factor: Float,
        unit: Int
    ) {
        val source: TextViewProvenanceTracker.Source?
        val unitKind: UnitKind?
        if (unit == TypedValue.COMPLEX_UNIT_SP) {
            source = TextViewProvenanceTracker.Source.TEXTVIEW_SP_REWRITE
            unitKind = UnitKind.SP
        } else {
            source = TextViewProvenanceTracker.Source.TEXTVIEW_ABSOLUTE_REWRITE
            unitKind = UnitKind.ABSOLUTE
        }
        TextViewProvenanceTracker.recordApplied(
            textView,
            originalPx,
            forcedPx,
            factor,
            source,
            unitKind
        )
    }

    private class TargetTextSize(val px: Float, val factor: Float) {
        fun matchesFactor(candidate: Float): Boolean {
            return TextSizePolicy.isScaleFactorActive(factor)
                    && TextSizePolicy.isScaleFactorActive(candidate)
                    && abs(factor - candidate) <= 0.001f
        }
    }
}
