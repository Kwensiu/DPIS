package io.github.kwensiu.dpis.runtime.hooks

import io.github.kwensiu.dpis.diagnostics.DpisLog

object ModernApi102Capabilities : HookCapabilities {
    override fun apiVersion(): Int = HookCapabilitiesResolver.API_102

    override fun supportsStableHookIds(): Boolean = true

    override fun supportsHotReloadCallbacks(): Boolean = true

    override fun <T : HookBackend.HookBuilder> applyStableHookId(
        builder: T,
        hookId: String?,
    ): T {
        if (!hookId.isNullOrBlank()) builder.setId(hookId)
        return builder
    }

    override fun replaceHook(
        handle: HookBackend.HookHandle,
        hooker: HookBackend.Hooker,
    ): HookBackend.HookHandle? = try {
        handle.replaceHook(hooker)
        handle
    } catch (throwable: Throwable) {
        DpisLog.e("modern api 102 replaceHook failed", throwable)
        null
    }

    override fun readHookId(handle: HookBackend.HookHandle): String = handle.id
}
