package io.github.kwensiu.dpis.runtime.hooks

internal class NonReloadableHookCapabilities(
    private val version: Int,
) : HookCapabilities {
    override fun apiVersion(): Int = version

    override fun supportsStableHookIds(): Boolean = false

    override fun supportsHotReloadCallbacks(): Boolean = false

    override fun <T : HookBackend.HookBuilder> applyStableHookId(
        builder: T,
        hookId: String?,
    ): T = builder

    override fun replaceHook(
        handle: HookBackend.HookHandle,
        hooker: HookBackend.Hooker,
    ): HookBackend.HookHandle? = null

    override fun readHookId(handle: HookBackend.HookHandle): String? = null
}
