package io.github.kwensiu.dpis.runtime.legacy

import io.github.kwensiu.dpis.diagnostics.RegistrationAttemptIdentity
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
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
