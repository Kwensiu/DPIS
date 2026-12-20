package io.github.kwensiu.dpis.runtime.font

import android.util.TypedValue
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration.FontDomainPlan

/** Pure routing decisions shared by the TextView and Paint hook installers. */
internal object TextSizePolicy {
    private const val UNSCALED_PERCENT = 100

    fun isUnscaledTarget(targetPercent: Int): Boolean = targetPercent == UNSCALED_PERCENT

    fun factorForTargetPercent(targetPercent: Int): Float = targetPercent / UNSCALED_PERCENT.toFloat()

    fun shouldForceTextUnit(unit: Int, domainPlan: FontDomainPlan?): Boolean {
        if (unit == TypedValue.COMPLEX_UNIT_SP) {
            return domainPlan == null || domainPlan.textViewSpRewriteEnabled
        }
        return shouldRewriteAbsoluteTextSize(domainPlan) && unit in setOf(
            TypedValue.COMPLEX_UNIT_PX,
            TypedValue.COMPLEX_UNIT_DIP,
            TypedValue.COMPLEX_UNIT_PT,
            TypedValue.COMPLEX_UNIT_IN,
            TypedValue.COMPLEX_UNIT_MM
        )
    }

    fun shouldRewriteAbsoluteTextSize(domainPlan: FontDomainPlan?): Boolean =
        domainPlan == null || domainPlan.textViewAbsoluteRewriteEnabled

    fun shouldInstallCurrentPxTextViewFallbacks(domainPlan: FontDomainPlan?): Boolean =
        domainPlan == null || domainPlan.textViewCurrentPxFallbackEnabled

    fun isTargetPercentActive(targetPercent: Int?): Boolean =
        targetPercent != null && targetPercent > 0 && !isUnscaledTarget(targetPercent)

    fun isScaleFactorActive(factor: Float): Boolean = factor > 0f && factor != 1.0f

    /** Reset SP with a known unscaled density; raw/current pixels provide no such base. */
    fun unscaledSpTargetPx(
        sizeSp: Float,
        density: Float,
        incomingPx: Float,
    ): Float {
        if (sizeSp <= 0f || density <= 0f || incomingPx <= 0f) return 0f
        val targetPx = sizeSp * density
        return if (kotlin.math.abs(targetPx - incomingPx) > FontScaleOverride.EPSILON) targetPx else 0f
    }
}
