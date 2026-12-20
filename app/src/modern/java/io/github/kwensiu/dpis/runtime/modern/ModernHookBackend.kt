package io.github.kwensiu.dpis.runtime.modern

import android.util.Log
import io.github.kwensiu.dpis.diagnostics.RegistrationAttemptIdentity
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.InstallAttemptAwareHookBackend
import io.github.kwensiu.dpis.runtime.hooks.OriginalCallGuard
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Executable

class ModernHookBackend(
    private val api: XposedInterface,
    private val registrationAttempt: RegistrationAttemptIdentity? = null,
) : HookBackend, InstallAttemptAwareHookBackend {
    private val registrationScope = registrationAttempt?.let { RegistrationScope() }
    override val apiVersion: Int
        get() = api.apiVersion

    override fun hook(executable: Executable): HookBackend.HookBuilder = Builder(executable)

    override fun log(priority: Int, tag: String, message: String) = api.log(priority, tag, message)

    override fun forInstallAttempt(attempt: RegistrationAttemptIdentity): HookBackend =
        ModernHookBackend(api, attempt)

    override fun <T> withInstallAttemptScope(block: () -> T): T {
        val scope = registrationScope ?: return block()
        return scope.enter(block)
    }

    private fun emitRegistrationReceipt(executable: Executable, outcome: String, hookId: String?) {
        val attempt = registrationAttempt ?: return
        if (registrationScope?.receiptEligible() != true) return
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
                builder.intercept { chain -> invoke(hooker, mode, NativeChain(chain)) }
            } catch (throwable: Throwable) {
                emitRegistrationReceipt(executable, "intercept_threw", id)
                throw throwable
            }
            emitRegistrationReceipt(executable, "handle_returned", id)
            return NativeHandle(nativeHandle, mode)
        }
    }

    private class RegistrationScope {
        @Volatile
        private var closed = false
        @Volatile
        private var ownerThread: Thread? = null
        private val activeDepth = ThreadLocal.withInitial<Int> { 0 }
        private val callbackDepth = ThreadLocal.withInitial<Int> { 0 }

        fun <T> enter(block: () -> T): T {
            val currentThread = Thread.currentThread()
            val shouldTrack = synchronized(this) {
                when {
                    closed -> false
                    ownerThread == null -> {
                        ownerThread = currentThread
                        true
                    }
                    ownerThread === currentThread -> true
                    else -> false
                }
            }
            if (!shouldTrack) return block()

            val previousDepth = activeDepth.get() ?: 0
            activeDepth.set(previousDepth + 1)
            return try {
                block()
            } finally {
                if (previousDepth == 0) activeDepth.remove() else activeDepth.set(previousDepth)
                if (previousDepth == 0) {
                    synchronized(this) {
                        closed = true
                        ownerThread = null
                    }
                }
            }
        }

        fun <T> withCallback(block: () -> T): T {
            val previousDepth = callbackDepth.get() ?: 0
            callbackDepth.set(previousDepth + 1)
            return try {
                block()
            } finally {
                if (previousDepth == 0) callbackDepth.remove() else callbackDepth.set(previousDepth)
            }
        }

        fun receiptEligible(): Boolean =
            !closed && ownerThread === Thread.currentThread() &&
                    (activeDepth.get() ?: 0) > 0 && (callbackDepth.get() ?: 0) == 0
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
        chain: HookBackend.Chain,
    ): Any? {
        val scope = registrationScope ?: return invokeCallback(hooker, mode, chain)
        return scope.withCallback { invokeCallback(hooker, mode, chain) }
    }

    private fun invokeCallback(
        hooker: HookBackend.Hooker,
        mode: HookBackend.ExceptionMode,
        chain: HookBackend.Chain,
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
            runCatching { log(Log.ERROR, "DPIS-HookBackend", "Hook callback failed: $failure") }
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
