package com.dpis.module.runtime.legacy

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodHook.MethodHookParam
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Member

/**
 * Yuki 1.5.1 classic registration swallows installation failures and always returns a handle.
 * Legacy once guards need a synchronous receipt so a failed zygote attempt can retry after fork.
 * Keep this native boundary until the public API reports registration success and failure.
 */
internal class Xposed82HookRegistration {
    fun hook(
        member: Member?,
        before: ((MethodHookParam) -> Unit)? = null,
        after: ((MethodHookParam) -> Unit)? = null,
    ): XC_MethodHook.Unhook = requireNotNull(
        XposedBridge.hookMethod(requireNotNull(member), object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                before?.invoke(param)
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                after?.invoke(param)
            }
        }),
    )

    fun constructors(type: Class<*>, after: (MethodHookParam) -> Unit) {
        type.declaredConstructors.forEach { hook(it, after = after) }
    }
}
