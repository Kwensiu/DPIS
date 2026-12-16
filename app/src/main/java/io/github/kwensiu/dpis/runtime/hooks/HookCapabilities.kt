package io.github.kwensiu.dpis.runtime.hooks

interface HookCapabilities {
    fun apiVersion(): Int

    fun supportsStableHookIds(): Boolean

    fun supportsHotReloadCallbacks(): Boolean

    fun <T : HookBackend.HookBuilder> applyStableHookId(
        builder: T,
        hookId: String?,
    ): T

    /** Replaces an existing API 102 hook without creating a second chain entry. */
    fun replaceHook(
        handle: HookBackend.HookHandle,
        hooker: HookBackend.Hooker,
    ): HookBackend.HookHandle?

    /** Reads a stable ID only when the selected backend owns stable hook identities. */
    fun readHookId(handle: HookBackend.HookHandle): String?
}
