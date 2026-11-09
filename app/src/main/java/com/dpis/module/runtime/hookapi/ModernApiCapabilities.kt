package com.dpis.module.runtime.hookapi

import io.github.libxposed.api.XposedInterface

interface ModernApiCapabilities {
    fun apiVersion(): Int

    fun supportsStableHookIds(): Boolean

    fun supportsHotReloadCallbacks(): Boolean

    fun <T : XposedInterface.HookBuilder> applyStableHookId(
        builder: T,
        hookId: String?,
    ): T

    /** Replaces an existing API 102 hook without creating a second chain entry. */
    fun replaceHook(
        handle: XposedInterface.HookHandle,
        hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle?

    /** Reads the API 102 hook id without putting the newer method in the API 101 verifier path. */
    fun readHookId(handle: XposedInterface.HookHandle): String?
}
