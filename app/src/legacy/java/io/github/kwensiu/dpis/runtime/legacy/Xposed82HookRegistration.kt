package io.github.kwensiu.dpis.runtime.legacy

import io.github.kwensiu.dpis.diagnostics.RegistrationAttemptIdentity
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodHook.MethodHookParam
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Member

/**
 * Yuki 1.5.1 classic registration swallows installation failures and always returns a handle.
 * Legacy once guards need a synchronous receipt so a failed zygote attempt can retry after fork.
 * Keep this native boundary until the public API reports registration success and failure.
 */
internal class Xposed82HookRegistration(
    private val registrationAttempt: RegistrationAttemptIdentity? = null,
    private val registerHook: (Member, XC_MethodHook) -> XC_MethodHook.Unhook = { target, callback ->
        XposedBridge.hookMethod(target, callback)
    },
) {
    private val registrationReceipt = Xposed82RegistrationReceipt(registrationAttempt)

    fun withRegistrationAttempt(attempt: RegistrationAttemptIdentity?): Xposed82HookRegistration =
        attempt?.let { Xposed82HookRegistration(it, registerHook) } ?: this
    fun hook(
        member: Member?,
        before: ((MethodHookParam) -> Unit)? = null,
        after: ((MethodHookParam) -> Unit)? = null,
    ): XC_MethodHook.Unhook = registrationReceipt.register(
        member = member,
        callbackFactory = {
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    before?.invoke(param)
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    after?.invoke(param)
                }
            }
        },
        nativeRegistration = { target, callback -> registerHook(target, callback) },
    )

    fun constructors(type: Class<*>, after: (MethodHookParam) -> Unit) {
        type.declaredConstructors.forEach { hook(it, after = after) }
    }
}
