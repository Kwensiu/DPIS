package io.github.kwensiu.dpis.runtime.font

import android.graphics.Paint
import android.util.TypedValue
import android.widget.TextView
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.legacy.Xposed82HookRegistration
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.debug
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.error
import de.robv.android.xposed.XC_MethodHook.MethodHookParam
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

internal class FieldRewriteHooks(private val registration: Xposed82HookRegistration) {
    companion object {
        private val FONT_FIELD_REWRITE_INSTALLED = AtomicBoolean(false)
        private val FONT_TEXTVIEW_UPDATE = ThreadLocal.withInitial { false }
    }

    fun installFontFieldRewriteHooks(packageName: String?, store: DpisConfigStore?) {
        val targetPercent =
            packageName?.let {
                PaintTextSizeFallbackHookInstaller.resolveFieldRewriteTargetPercent(store, it)
            } ?: return
        val factor = TextSizePolicy.factorForTargetPercent(targetPercent)
        val unscaledSp = TextSizePolicy.isUnscaledTarget(targetPercent)
        if (!FONT_FIELD_REWRITE_INSTALLED.compareAndSet(
                false,
                true
            )
        ) {
            return
        }
        try {
            val bootClassLoader: ClassLoader? = ClassLoader.getSystemClassLoader()
            val textViewClass: Class<*> =
                Class.forName("android.widget.TextView", false, bootClassLoader)
            val setTextSizeWithUnit: Method? = textViewClass.getDeclaredMethod(
                "setTextSize", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType
            )
            registration.hook(
                setTextSizeWithUnit,
                before = before@{ param ->
                    if (FONT_TEXTVIEW_UPDATE.get() == true) {
                        return@before
                    }
                    val unit: Int = param.args[0] as Int
                    if (unscaledSp) {
                        rewriteUnscaledSpWithUnit(param, unit)
                        return@before
                    }
                    if (unit == TypedValue.COMPLEX_UNIT_SP
                        && ForceTextSizeHookRuntime.isSpAlreadyCoveredByScaledDensity(
                            param.thisObject as? TextView,
                            factor,
                        )
                    ) {
                        FONT_TEXTVIEW_UPDATE.set(true)
                        return@before
                    }
                    if (shouldScaleTextUnit(unit)) {
                        param.args[1] = (param.args[1] as Float?)!! * factor
                        FONT_TEXTVIEW_UPDATE.set(
                            true
                        )
                    }
                },

                after = {
                    FONT_TEXTVIEW_UPDATE.remove()
                },
            )
            val setTextSizeSp: Method? =
                textViewClass.getDeclaredMethod("setTextSize", Float::class.javaPrimitiveType)
            registration.hook(
                setTextSizeSp,
                before = before@{ param ->
                    if (FONT_TEXTVIEW_UPDATE.get() == true) {
                        return@before
                    }
                    if (unscaledSp) {
                        rewriteUnscaledSpWithoutUnit(param)
                        return@before
                    }
                    // Android's one-argument TextView#setTextSize delegates to the
                    // two-argument overload on AOSP. The shared guard keeps legacy
                    // field rewrite to one scale pass across that nested call chain.
                    if (ForceTextSizeHookRuntime.isSpAlreadyCoveredByScaledDensity(
                            param.thisObject as? TextView,
                            factor,
                        )
                    ) {
                        FONT_TEXTVIEW_UPDATE.set(true)
                        return@before
                    }
                    param.args[0] = (param.args[0] as Float?)!! * factor
                    FONT_TEXTVIEW_UPDATE.set(true)
                },

                after = after@{ param ->
                    FONT_TEXTVIEW_UPDATE.remove()
                },
            )
            installPaintTextSizeHook(factor)
        } catch (throwable: Throwable) {
            FONT_FIELD_REWRITE_INSTALLED.set(false)
            error(
                ("legacy font field rewrite hooks failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    private fun installPaintTextSizeHook(factor: Float) {
        // Paint receives raw pixels, not SP with a known unscaled base.
        if (!TextSizePolicy.isScaleFactorActive(factor)) return
        val paintSetTextSize =
            Paint::class.java.getDeclaredMethod(
                "setTextSize",
                Float::class.javaPrimitiveType,
            )
        registration.hook(
            paintSetTextSize,
            before = before@{ param ->
                if (FONT_TEXTVIEW_UPDATE.get() == true) {
                    return@before
                }
                param.args[0] = (param.args[0] as Float?)!! * factor
            },
        )
        debug("legacy font field rewrite hooks installed: factor=" + factor)
    }

    private fun rewriteUnscaledSpWithUnit(
        param: MethodHookParam,
        unit: Int,
    ) {
        if (unit != TypedValue.COMPLEX_UNIT_SP) return
        val textView = param.thisObject as? TextView ?: return
        val targetPx = unscaledSpTargetPx(textView, param.args[1] as Float)
        if (targetPx > 0f) {
            param.args[0] = TypedValue.COMPLEX_UNIT_PX
            param.args[1] = targetPx
            FONT_TEXTVIEW_UPDATE.set(true)
        }
    }

    private fun rewriteUnscaledSpWithoutUnit(param: MethodHookParam) {
        val textView = param.thisObject as? TextView ?: return
        val targetPx = unscaledSpTargetPx(textView, param.args[0] as Float)
        if (targetPx > 0f) {
            FONT_TEXTVIEW_UPDATE.set(true)
            try {
                textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, targetPx)
                param.result = null
            } finally {
                FONT_TEXTVIEW_UPDATE.remove()
            }
        }
    }

    private fun unscaledSpTargetPx(
        textView: TextView,
        sizeSp: Float,
    ): Float {
        val metrics = textView.resources.displayMetrics
        val incomingPx = FontScaleOverride.toPx(TypedValue.COMPLEX_UNIT_SP, sizeSp, metrics)
        return TextSizePolicy.unscaledSpTargetPx(sizeSp, metrics.density, incomingPx)
    }

    private fun shouldScaleTextUnit(unit: Int): Boolean {
        return unit == TypedValue.COMPLEX_UNIT_SP || unit == TypedValue.COMPLEX_UNIT_PX || unit == TypedValue.COMPLEX_UNIT_DIP || unit == TypedValue.COMPLEX_UNIT_PT || unit == TypedValue.COMPLEX_UNIT_IN || unit == TypedValue.COMPLEX_UNIT_MM
    }
}
