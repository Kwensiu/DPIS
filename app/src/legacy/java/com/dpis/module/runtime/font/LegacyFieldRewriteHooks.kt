package com.dpis.module.runtime.font

import android.graphics.Paint
import android.util.TypedValue
import android.widget.TextView
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.runtime.legacy.LegacyHookLog.debug
import com.dpis.module.runtime.legacy.LegacyHookLog.error
import com.dpis.module.runtime.legacy.LegacyHookRegistration
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

internal class LegacyFieldRewriteHooks(private val registration: LegacyHookRegistration) {
    companion object {
        private val FONT_FIELD_REWRITE_INSTALLED = AtomicBoolean(false)
        private val FONT_TEXTVIEW_UPDATE = ThreadLocal.withInitial { false }
    }

    fun installFontFieldRewriteHooks(packageName: String?, store: DpisConfigStore?) {
        if (!FONT_FIELD_REWRITE_INSTALLED.compareAndSet(
                false,
                true
            )
        ) {
            return
        }
        try {
            val factor: Float =
                PaintTextSizeFallbackHookInstaller.resolveFieldRewriteFactor(
                    store ?: return,
                    packageName ?: return
                )
            if (factor <= 0f || factor == 1.0f) {
                FONT_FIELD_REWRITE_INSTALLED.set(false)
                return
            }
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
            val paintSetTextSize: Method? = Paint::class.java.getDeclaredMethod(
                "setTextSize",
                Float::class.javaPrimitiveType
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
        } catch (throwable: Throwable) {
            FONT_FIELD_REWRITE_INSTALLED.set(false)
            error(
                ("legacy font field rewrite hooks failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    private fun shouldScaleTextUnit(unit: Int): Boolean {
        return unit == TypedValue.COMPLEX_UNIT_SP || unit == TypedValue.COMPLEX_UNIT_PX || unit == TypedValue.COMPLEX_UNIT_DIP || unit == TypedValue.COMPLEX_UNIT_PT || unit == TypedValue.COMPLEX_UNIT_IN || unit == TypedValue.COMPLEX_UNIT_MM
    }
}
