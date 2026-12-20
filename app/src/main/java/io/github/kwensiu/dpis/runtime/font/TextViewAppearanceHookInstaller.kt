package io.github.kwensiu.dpis.runtime.font

import android.content.Context
import android.graphics.Canvas
import android.widget.TextView
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration.FontDomainPlan
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities

internal object TextViewAppearanceHookInstaller {
    private const val HOOK_ID_TEXTVIEW_SET_TEXT_APPEARANCE_CONTEXT = "textview_set_text_appearance_context"
    private const val HOOK_ID_TEXTVIEW_SET_TEXT_APPEARANCE_RES = "textview_set_text_appearance_res"

    fun installTextAppearanceHooks(
        xposed: HookBackend,
        textViewClass: Class<*>,
        factor: Float,
        targetPercent: Int?,
        packageName: String?,
        domainPlan: FontDomainPlan?,
        apiCapabilities: HookCapabilities
    ) {
try {
            val setTextAppearanceCtx = textViewClass.getDeclaredMethod(
                "setTextAppearance", Context::class.java, Int::class.javaPrimitiveType
            )
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(setTextAppearanceCtx)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_TEXTVIEW_SET_TEXT_APPEARANCE_CONTEXT
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    val result = chain.proceed()
                    val thisObject = chain.thisObject
                    applyTextAppearanceOverride(xposed, thisObject, factor, targetPercent,
                        packageName, domainPlan, "text_appearance", HOOK_ID_TEXTVIEW_SET_TEXT_APPEARANCE_CONTEXT,
                        "text-appearance-ctx", "TextAppearance(Context,int) fallback applied")
                    result
                })
        } catch (ignored: Throwable) {
        }
        try {
            val setTextAppearanceRes =
                textViewClass.getDeclaredMethod("setTextAppearance", Int::class.javaPrimitiveType)
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(setTextAppearanceRes)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_TEXTVIEW_SET_TEXT_APPEARANCE_RES
            )
                .intercept(Hooker { chain: HookBackend.Chain ->
                    val result = chain.proceed()
                    val thisObject = chain.thisObject
                    applyTextAppearanceOverride(xposed, thisObject, factor, targetPercent,
                        packageName, domainPlan, "text_appearance_int", HOOK_ID_TEXTVIEW_SET_TEXT_APPEARANCE_RES,
                        "text-appearance-res", "TextAppearance(int) fallback applied")
                    result
                })
        } catch (ignored: Throwable) {
        }
    }

    private fun applyTextAppearanceOverride(
        xposed: HookBackend,
        thisObject: Any?,
        factor: Float,
        targetPercent: Int?,
        packageName: String?,
        domainPlan: FontDomainPlan?,
        eventName: String,
        hookId: String,
        logKey: String,
        appliedMessage: String
    ) {
        if (!TextSizePolicy.isTargetPercentActive(targetPercent) || thisObject !is TextView) return
        val detail = "view=${thisObject.javaClass.name}, factor=$factor, percent=$targetPercent"
        RuntimeHotPathEvents.begin(packageName, eventName, detail)
        try {
            if (ForceTextSizeTargets.applyTextViewSizeOverride(thisObject, factor, domainPlan)) {
                RuntimeHotPathEvents.applied(packageName, eventName, detail)
                ForceTextSizeDiagnostics.bridgeMutationAppliedIfChanged(
                    xposed,
                    packageName,
                    hookId,
                    appliedMessage
                )
            }
        } finally {
            RuntimeHotPathEvents.end(packageName, eventName, detail)
        }
        ForceTextSizeDiagnostics.logIfChanged(
            ForceTextSizeDiagnostics.buildFontLogKey(packageName, logKey),
            "DPIS_FONT TextAppearance override: view=${thisObject.javaClass.name}, factor=$factor, percent=$targetPercent"
        )
    }

    private fun installTextViewDrawHook(
        xposed: HookBackend,
        textViewClass: Class<*>,
        factor: Float,
        targetPercent: Int?,
        packageName: String?,
        domainPlan: FontDomainPlan?
    ) {
        try {
            val onDrawMethod = textViewClass.getDeclaredMethod("onDraw", Canvas::class.java)
            xposed.hook(onDrawMethod)
                .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                .intercept(Hooker { chain: HookBackend.Chain ->
                    if (TextSizePolicy.isTargetPercentActive(targetPercent)) {
                        val thisObject = chain.thisObject
                        if (thisObject is TextView
                            && true != ForceTextSizeHookRuntime.INTERNAL_UPDATE.get()
                        ) {
                            ForceTextSizeTargets.applyTextViewSizeOverride(
                                thisObject,
                                factor,
                                domainPlan
                            )
                        }
                    }
                    chain.proceed()
                })
            ForceTextSizeDiagnostics.logIfChanged(
                ForceTextSizeDiagnostics.buildFontLogKey(packageName, "textview-ondraw-hook"),
                "DPIS_FONT TextView onDraw guard enabled"
            )
        } catch (ignored: Throwable) {
        }
    }
}
