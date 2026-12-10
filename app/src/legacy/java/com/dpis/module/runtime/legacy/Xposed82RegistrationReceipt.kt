package com.dpis.module.runtime.legacy

import com.dpis.module.diagnostics.RegistrationAttemptIdentity
import com.dpis.module.diagnostics.RuntimeBridgeEvents
import java.lang.reflect.Member

internal class Xposed82RegistrationReceipt(
    private val attempt: RegistrationAttemptIdentity?,
) {
    fun <Callback, Result> register(
        member: Member?,
        callbackFactory: (Member) -> Callback,
        nativeRegistration: (Member, Callback) -> Result,
    ): Result {
        val target = requireNotNull(member)
        val callback = callbackFactory(target)
        val result = try {
            nativeRegistration(target, callback)
        } catch (throwable: Throwable) {
            emitRegistrationReceipt(target, "hook_method_threw")
            throw throwable
        }
        emitRegistrationReceipt(target, "unhook_returned")
        return result
    }

    private fun emitRegistrationReceipt(member: Member, outcome: String) {
        val identity = attempt ?: return
        RuntimeBridgeEvents.emitRegistrationReceipt(
            attempt = identity,
            flavor = "legacy",
            outcome = outcome,
            hookId = member.toString(),
            executable = member,
        )
    }
}
