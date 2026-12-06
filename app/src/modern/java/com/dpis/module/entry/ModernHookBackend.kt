package com.dpis.module.entry

import android.util.Log
import com.dpis.module.diagnostics.RegistrationAttemptIdentity
import com.dpis.module.diagnostics.RuntimeBridgeEvents
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.InstallAttemptAwareHookBackend
import com.dpis.module.runtime.hooks.OriginalCallGuard
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Executable

class ModernHookBackend(
    private val api: XposedInterface,
    private val registrationAttempt: RegistrationAttemptIdentity? = null,
) : HookBackend, InstallAttemptAwareHookBackend {
    override val apiVersion: Int
        get() = api.apiVersion

    override fun hook(executable: Executable): HookBackend.HookBuilder = Builder(executable)

    override fun log(priority: Int, tag: String, message: String) = api.log(priority, tag, message)

    override fun forInstallAttempt(attempt: RegistrationAttemptIdentity): HookBackend =
        ModernHookBackend(api, attempt)

    private fun emitRegistrationReceipt(executable: Executable, outcome: String, hookId: String?) {
        val attempt = registrationAttempt ?: return
        RuntimeBridgeEvents.emitRegistrationReceipt(
            attempt = attempt,
            flavor = "modern",
            outcome = outcome,
            hookId = hookId.orEmpty(),
            executable = executable,
        )
    }

    fun adoptOldHandles(param: XposedModuleInterface.HotReloadedParam): List<HookBackend.HookHandle> =
        param.oldHookHandles.map { NativeHandle(it, HookBackend.ExceptionMode.PROTECTIVE) }

    private inner class Builder(private val executable: Executable) : HookBackend.HookBuilder {
        private var priority: Int? = null
        private var id: String? = null
        private var mode = HookBackend.ExceptionMode.PROTECTIVE

        override fun setPriority(priority: Int): HookBackend.HookBuilder =
            apply { this.priority = priority }

        override fun setId(id: String): HookBackend.HookBuilder = apply { this.id = id }

        override fun setExceptionMode(mode: HookBackend.ExceptionMode): HookBackend.HookBuilder =
            apply {
                this.mode = mode
            }

        override fun intercept(hooker: HookBackend.Hooker): HookBackend.HookHandle {
            // Every caller uses the returned handle as a synchronous registration receipt.
            // Yuki 1.5.1 swallows installation failures and its onHooked/onHookingFailure observers
            // are no-ops, so the public DSL cannot satisfy this contract even at package-ready.
            // Keep this adapter until public APIs preserve receipts, IDs, priorities and old handles.
            val builder =
                api.hook(executable).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
            priority?.let { builder.setPriority(it) }
            id?.let { builder.setId(it) }
            val nativeHandle = try {
                builder.intercept { chain ->
                    invoke(
                        hooker,
                        mode,
                        NativeChain(chain)
                    )
                }
            } catch (throwable: Throwable) {
                emitRegistrationReceipt(executable, "intercept_threw", id)
                throw throwable
            }
            emitRegistrationReceipt(executable, "handle_returned", id)
            return NativeHandle(nativeHandle, mode)
        }
    }

    // Yuki also has no public factory for adopting a previous generation's native handle.
    // Retain native handles here until its public API can preserve replacement identity.
    private inner class NativeHandle(
        private var handle: XposedInterface.HookHandle,
        private val mode: HookBackend.ExceptionMode,
    ) : HookBackend.HookHandle {
        override val id: String = handle.id.orEmpty()
        override val executable: Executable = handle.executable

        override fun unhook() = handle.unhook()

        override fun replaceHook(hooker: HookBackend.Hooker) {
            check(apiVersion >= 102) { "Hook replacement requires API 102" }
            handle = handle.replaceHook { chain -> invoke(hooker, mode, NativeChain(chain)) }
        }
    }

    private fun invoke(
        hooker: HookBackend.Hooker,
        mode: HookBackend.ExceptionMode,
        chain: HookBackend.Chain
    ): Any? {
        if (mode == HookBackend.ExceptionMode.NONE) return hooker.intercept(chain)
        val guard = OriginalCallGuard()
        val guarded = object : HookBackend.Chain by chain {
            override fun proceed(): Any? = guard.invoke { chain.proceed() }

            override fun proceed(args: Array<Any?>): Any? = guard.invoke { chain.proceed(args) }
        }
        return try {
            hooker.intercept(guarded)
        } catch (failure: Throwable) {
            runCatching { log(Log.ERROR, "DPIS-HookBackend", "Hook callback failed: " + failure) }
            guard.recover(failure) { chain.proceed() }
        }
    }

    private class NativeChain(private val chain: XposedInterface.Chain) : HookBackend.Chain {
        override val thisObject: Any?
            get() = chain.thisObject
        override val args: List<Any?>
            get() = chain.args

        override fun getArg(index: Int): Any? = chain.getArg(index)

        override fun proceed(): Any? = chain.proceed()

        override fun proceed(args: Array<Any?>): Any? = chain.proceed(args)
    }
}
