package io.github.kwensiu.dpis.runtime.font

import android.util.TypedValue
import android.widget.TextView
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport.isCaptureActive
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsReporter
import io.github.kwensiu.dpis.fonts.runtime.MutationScheduler
import io.github.kwensiu.dpis.fonts.diagnostics.ProvenanceTracker
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration.FontDomainPlan
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride.toPx
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import kotlin.math.max

/** Installs both TextView text-size overloads while preserving their shared depth guard. */
internal object TextViewTextSizeHookInstaller {
    private const val HOOK_ID_TEXTVIEW_SET_TEXT_SIZE_WITH_UNIT = "textview_set_text_size_with_unit"
    private const val HOOK_ID_TEXTVIEW_SET_TEXT_SIZE_DEFAULT_SP = "textview_set_text_size_default_sp"
    private const val HOT_LOG_INTERVAL = 32

    // Read the framework field to keep TextView scaling aligned with emulated metrics.
    @Suppress("DEPRECATION")
    fun install(
        xposed: HookBackend,
        textViewClass: Class<*>,
        factor: Float,
        targetPercent: Int,
        packageName: String?,
        domainPlan: FontDomainPlan?,
        apiCapabilities: HookCapabilities
    ) {
        val setTextSizeMethod = textViewClass.getDeclaredMethod(
                "setTextSize",
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType
            )
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(setTextSizeMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_TEXTVIEW_SET_TEXT_SIZE_WITH_UNIT
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    if (true == ForceTextSizeHookRuntime.INTERNAL_UPDATE.get()) {
                        return@Hooker chain.proceed()
                    }
                    if (TextSizePolicy.isUnscaledTarget(targetPercent)) {
                        return@Hooker applyUnscaledSpTarget(xposed, packageName, chain, domainPlan, hasUnit = true)
                    }
                    val unit = chain.getArg(0) as Int
                    val size = chain.getArg(1) as Float
                    if (size <= 0f) {
                        return@Hooker chain.proceed()
                    }
                    val thisObject = chain.thisObject
                    if (thisObject !is TextView) {
                        return@Hooker chain.proceed()
                    }
                    val originalPx = toPx(
                        unit, size, thisObject.resources.displayMetrics
                    )
                    if (ForceTextSizeTargets.shouldKeepCurrentTextViewTarget(
                            thisObject,
                            originalPx,
                            factor
                        )
                    ) {
                        RuntimeHotPathEvents.kept(
                            packageName,
                            ForceTextSizeHookRuntime.routeNameForTextViewSetTextSize(unit),
                            ("reason=current_target, view=" + thisObject.javaClass.name
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        return@Hooker null
                    }
                    val result =
                        ForceTextSizeHookRuntime.proceedInsideTextViewSetTextSize(chain)
                    if (true == ForceTextSizeHookRuntime.INTERNAL_UPDATE.get()) {
                        return@Hooker result
                    }
                    if (originalPx <= 0f) {
                        return@Hooker result
                    }
                    if (ForceTextSizeTargets.isKnownAppliedTextSize(
                            thisObject,
                            originalPx,
                            factor
                        )
                    ) {
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            ForceTextSizeHookRuntime.routeNameForTextViewSetTextSize(unit),
                            ("reason=known_applied, view=" + thisObject.javaClass.name
                                    + ", px=" + originalPx
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        ForceTextSizeTargets.markAppliedTargetSize(thisObject, originalPx, factor)
                        return@Hooker result
                    }
                    if (unit == TypedValue.COMPLEX_UNIT_SP
                        && ForceTextSizeHookRuntime.isSpAlreadyCoveredByScaledDensity(
                            thisObject,
                            factor
                        )
                    ) {
                        val metrics = thisObject.resources.displayMetrics
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            "textview_sp_rewrite",
                            ("reason=scaled_density_at_target, view=" + thisObject.javaClass.name
                                    + ", density=" + metrics.density
                                    + ", scaledDensity=" + metrics.scaledDensity
                                    + ", px=" + originalPx
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        ForceTextSizeTargets.recordResourcesHandledTextSize(
                            thisObject,
                            originalPx,
                            factor
                        )
                        return@Hooker result
                    }
                    val shouldForceUnit = TextSizePolicy.shouldForceTextUnit(unit, domainPlan)
                    if (!shouldForceUnit) {
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            ForceTextSizeHookRuntime.routeNameForTextViewSetTextSize(unit),
                            ("reason=domain_disabled, unit=" + unit
                                    + ", view=" + thisObject.javaClass.name
                                    + ", px=" + originalPx
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        ForceTextSizeTargets.recordTextViewBase(thisObject, originalPx, factor)
                        return@Hooker result
                    }
                    val forcedPx = originalPx * factor
                    val schedule = MutationScheduler.decide(
                        originalPx,
                        thisObject.textSize,
                        forcedPx,
                        factor,
                        false,
                        MutationScheduler.currentTransactionTarget(),
                        false
                    )
                    if (schedule.action() != MutationScheduler.Action.APPLY) {
                        if (schedule.action() == MutationScheduler.Action.KEEP_CURRENT) {
                            RuntimeHotPathEvents.kept(packageName, ForceTextSizeHookRuntime.routeNameForTextViewSetTextSize(unit),
                                "reason=scheduler_keep, view=" + thisObject.javaClass.name
                            )
                            return@Hooker null
                        }
                        return@Hooker result
                    }
                    if (!ForceTextSizeTargets.shouldApplyTargetSize(thisObject, forcedPx)) {
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            ForceTextSizeHookRuntime.routeNameForTextViewSetTextSize(unit),
                            ("reason=no_change, unit=" + unit
                                    + ", view=" + thisObject.javaClass.name
                                    + ", in=" + originalPx
                                    + ", out=" + forcedPx
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        return@Hooker result
                    }
                    val routeName = ForceTextSizeHookRuntime.routeNameForTextViewSetTextSize(unit)
                    val detail = ("unit=" + unit
                            + ", view=" + thisObject.javaClass.name
                            + ", in=" + originalPx
                            + ", out=" + forcedPx
                            + ", factor=" + factor
                            + ", percent=" + targetPercent)
                    applyForcedTextSizeAndRecord(
                        xposed,
                        packageName,
                        thisObject,
                        originalPx,
                        forcedPx,
                        factor,
                        unit,
                        routeName,
                        detail,
                        HOOK_ID_TEXTVIEW_SET_TEXT_SIZE_WITH_UNIT,
                        "textview setTextSize(unit) override applied"
                    )
                    if (ForceTextSizeDiagnostics.verboseFontLogsEnabled && DpisLog.isLoggingEnabled()) {
                        ForceTextSizeDiagnostics.logSampled(
                            ForceTextSizeDiagnostics.buildHotFontLogKey(
                                packageName,
                                "text-size-unit-$unit"
                            ),
                            ("DPIS_FONT ForceTextSize override: unit=" + unit
                                    + ", size=" + size
                                    + ", px=" + originalPx + " -> " + forcedPx
                                    + ", view=" + thisObject.javaClass.name
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent),
                            HOT_LOG_INTERVAL
                        )
                        ForceTextSizeDiagnostics.logCallerSample(packageName, "text-size-unit")
                    }
                    DebugStatsReporter.recordUnit(
                        unit,
                        thisObject.javaClass.name,
                        thisObject.context
                    )
                    result
                })
            val setTextSizeFloatMethod =
                textViewClass.getDeclaredMethod("setTextSize", Float::class.javaPrimitiveType)
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(setTextSizeFloatMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_TEXTVIEW_SET_TEXT_SIZE_DEFAULT_SP
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    if (true == ForceTextSizeHookRuntime.INTERNAL_UPDATE.get()) {
                        return@Hooker chain.proceed()
                    }
                    // Skip when this one-arg setTextSize(float) call is a nested
                    // forwarding call from the two-arg setTextSize(int, float)
                    // overload (observed on OEM ROMs where the unit overload
                    // delegates down to the float one). The depth ThreadLocal is
                    // maintained by the WITH_UNIT hook around its chain.proceed(),
                    // so depth > 0 here is equivalent to seeing >= 2 TextView#setTextSize
                    // frames on the stack, without the per-call getStackTrace() cost.
                    if (ForceTextSizeHookRuntime.isInsideTextViewSetTextSize) {
                        return@Hooker chain.proceed()
                    }
                    if (TextSizePolicy.isUnscaledTarget(targetPercent)) {
                        return@Hooker applyUnscaledSpTarget(xposed, packageName, chain, domainPlan, hasUnit = false)
                    }
                    val thisObject = chain.thisObject
                    if (thisObject !is TextView) {
                        return@Hooker chain.proceed()
                    }
                    val sizeSp = chain.getArg(0) as Float
                    if (sizeSp <= 0f) {
                        return@Hooker chain.proceed()
                    }
                    val originalPx = toPx(
                        TypedValue.COMPLEX_UNIT_SP,
                        sizeSp,
                        thisObject.resources.displayMetrics
                    )
                    if (ForceTextSizeTargets.shouldKeepCurrentTextViewTarget(
                            thisObject,
                            originalPx,
                            factor
                        )
                    ) {
                        RuntimeHotPathEvents.kept(
                            packageName,
                            "textview_sp_rewrite",
                            ("reason=current_target, view=" + thisObject.javaClass.name
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        return@Hooker null
                    }
                    val result =
                        ForceTextSizeHookRuntime.proceedInsideTextViewSetTextSize(chain)
                    if (true == ForceTextSizeHookRuntime.INTERNAL_UPDATE.get()) {
                        return@Hooker result
                    }
                    if (originalPx <= 0f) {
                        return@Hooker result
                    }
                    if (ForceTextSizeTargets.isKnownAppliedTextSize(
                            thisObject,
                            originalPx,
                            factor
                        )
                    ) {
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            "textview_sp_rewrite",
                            ("reason=known_applied, view=" + thisObject.javaClass.name
                                    + ", px=" + originalPx
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        ForceTextSizeTargets.markAppliedTargetSize(thisObject, originalPx, factor)
                        return@Hooker result
                    }
                    if (ForceTextSizeHookRuntime.isSpAlreadyCoveredByScaledDensity(
                            thisObject,
                            factor
                        )
                    ) {
                        val metrics = thisObject.resources.displayMetrics
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            "textview_sp_rewrite",
                            ("reason=scaled_density_at_target, view=" + thisObject.javaClass.name
                                    + ", density=" + metrics.density
                                    + ", scaledDensity=" + metrics.scaledDensity
                                    + ", px=" + originalPx
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        ForceTextSizeTargets.recordResourcesHandledTextSize(
                            thisObject,
                            originalPx,
                            factor
                        )
                        return@Hooker result
                    }
                    if (!(domainPlan == null || domainPlan.textViewSpRewriteEnabled)) {
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            "textview_sp_rewrite",
                            ("reason=domain_disabled, view=" + thisObject.javaClass.name
                                    + ", px=" + originalPx
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        ForceTextSizeTargets.recordTextViewBase(thisObject, originalPx, factor)
                        return@Hooker result
                    }
                    val forcedPx = originalPx * factor
                    val schedule = MutationScheduler.decide(
                        originalPx,
                        thisObject.textSize,
                        forcedPx,
                        factor,
                        false,
                        MutationScheduler.currentTransactionTarget(),
                        false
                    )
                    if (schedule.action() != MutationScheduler.Action.APPLY) {
                        if (schedule.action() == MutationScheduler.Action.KEEP_CURRENT) {
                            RuntimeHotPathEvents.kept(packageName, "textview_sp_rewrite",
                                "reason=scheduler_keep, view=" + thisObject.javaClass.name
                            )
                            return@Hooker null
                        }
                        return@Hooker result
                    }
                    if (!ForceTextSizeTargets.shouldApplyTargetSize(thisObject, forcedPx)) {
                        RuntimeHotPathEvents.skipped(
                            packageName,
                            "textview_sp_rewrite",
                            ("reason=no_change, view=" + thisObject.javaClass.name
                                    + ", in=" + originalPx
                                    + ", out=" + forcedPx
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent)
                        )
                        return@Hooker result
                    }
                    val detail = ("view=" + thisObject.javaClass.name
                            + ", in=" + originalPx
                            + ", out=" + forcedPx
                            + ", factor=" + factor
                            + ", percent=" + targetPercent)
                    applyForcedTextSizeAndRecord(
                        xposed,
                        packageName,
                        thisObject,
                        originalPx,
                        forcedPx,
                        factor,
                        TypedValue.COMPLEX_UNIT_SP,
                        "textview_sp_rewrite",
                        detail,
                        HOOK_ID_TEXTVIEW_SET_TEXT_SIZE_DEFAULT_SP,
                        "textview setTextSize(default sp) override applied"
                    )
                    if (ForceTextSizeDiagnostics.verboseFontLogsEnabled && DpisLog.isLoggingEnabled()) {
                        ForceTextSizeDiagnostics.logSampled(
                            ForceTextSizeDiagnostics.buildHotFontLogKey(
                                packageName,
                                "text-size-float"
                            ),
                            ("DPIS_FONT ForceTextSize override: unit=SP(default)"
                                    + ", size=" + sizeSp
                                    + ", px=" + originalPx + " -> " + forcedPx
                                    + ", view=" + thisObject.javaClass.name
                                    + ", factor=" + factor
                                    + ", percent=" + targetPercent),
                            HOT_LOG_INTERVAL
                        )
                        ForceTextSizeDiagnostics.logCallerSample(packageName, "text-size-float")
                    }
                    DebugStatsReporter.record(
                        "text-size-float",
                        thisObject.javaClass.name,
                        thisObject.context
                    )
                    result
                })
    }

    private fun applyUnscaledSpTarget(
        xposed: HookBackend,
        packageName: String?,
        chain: HookBackend.Chain,
        domainPlan: FontDomainPlan?,
        hasUnit: Boolean,
    ): Any? {
        val unit = TypedValue.COMPLEX_UNIT_SP
        val textView = chain.thisObject as? TextView
        val isSp = !hasUnit || chain.getArg(0) as Int == unit
        val sizeSp = if (isSp && textView != null) chain.getArg(if (hasUnit) 1 else 0) as Float else 0f
        if (textView == null || sizeSp <= 0f || !TextSizePolicy.shouldForceTextUnit(unit, domainPlan)) {
            return ForceTextSizeHookRuntime.proceedInsideTextViewSetTextSize(chain)
        }
        val metrics = textView.resources.displayMetrics
        val originalPx = toPx(unit, sizeSp, metrics)
        val targetPx = TextSizePolicy.unscaledSpTargetPx(sizeSp, metrics.density, originalPx)
        val result = ForceTextSizeHookRuntime.proceedInsideTextViewSetTextSize(chain)
        if (ForceTextSizeTargets.shouldApplyTargetSize(textView, targetPx)) {
            val hookId =
                if (hasUnit) HOOK_ID_TEXTVIEW_SET_TEXT_SIZE_WITH_UNIT else HOOK_ID_TEXTVIEW_SET_TEXT_SIZE_DEFAULT_SP
            applyForcedTextSizeAndRecord(
                xposed,
                packageName,
                textView,
                originalPx,
                targetPx,
                1.0f,
                unit,
                "textview_sp_rewrite",
                "percent=100, in=$originalPx, out=$targetPx",
                hookId,
                "textview setTextSize SP override applied",
            )
        }
        return result
    }

    private fun applyForcedTextSizeAndRecord(
        xposed: HookBackend,
        packageName: String?,
        textView: TextView,
        originalPx: Float,
        forcedPx: Float,
        factor: Float,
        unit: Int,
        routeName: String,
        detail: String,
        hookId: String,
        appliedMessage: String
    ) {
        RuntimeHotPathEvents.begin(packageName, routeName, detail)
        ForceTextSizeHookRuntime.INTERNAL_UPDATE.set(true)
        try {
            val diagnosticCaptureActive = isCaptureActive
            val frameworkStartedAt = if (diagnosticCaptureActive) System.nanoTime() else 0L
            MutationScheduler.withMutation(forcedPx, factor) {
                textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, forcedPx)
            }
            textView.paint?.let { paint ->
                ProvenanceTracker.recordApplied(paint, forcedPx, factor)
            }
            val frameworkDurationNs =
                if (diagnosticCaptureActive) max(0L, System.nanoTime() - frameworkStartedAt) else 0L
            val bookkeepingStartedAt = if (diagnosticCaptureActive) System.nanoTime() else 0L
            ForceTextSizeTargets.recordTextViewBase(textView, originalPx, factor)
            ForceTextSizeTargets.markAppliedTargetSize(textView, forcedPx, factor)
            ForceTextSizeTargets.recordTextViewRewrite(
                textView, originalPx, forcedPx, factor, unit
            )
            val bookkeepingDurationNs =
                if (diagnosticCaptureActive) max(
                    0L,
                    System.nanoTime() - bookkeepingStartedAt
                ) else 0L
            RuntimeHotPathEvents.applied(packageName, routeName, detail)
            ForceTextSizeDiagnostics.recordSlowTextMutationEvidence(
                packageName,
                routeName,
                detail,
                frameworkDurationNs,
                bookkeepingDurationNs,
                diagnosticCaptureActive
            )
            ForceTextSizeDiagnostics.bridgeMutationAppliedIfChanged(
                xposed,
                packageName,
                hookId,
                appliedMessage
            )
        } finally {
            ForceTextSizeHookRuntime.INTERNAL_UPDATE.remove()
            RuntimeHotPathEvents.end(packageName, routeName, detail)
        }
    }
}
