package io.github.kwensiu.dpis.hooks

import io.github.kwensiu.dpis.config.ConfigSnapshot
import io.github.kwensiu.dpis.config.DpisConfigStore

class HookRuntimePolicy private constructor(
    @JvmField val systemServerHooksEnabled: Boolean,
    @JvmField val systemServerHooksDesiredEnabled: Boolean,
    @JvmField val systemServerSafeModeEnabled: Boolean,
    @JvmField val globalLogEnabled: Boolean,
) {
    @JvmField
    // probeHooksEnabled gates app-process route/counter telemetry only
    // (RuntimeHotPathEvents.countRoute: ConcurrentHashMap + LongAdder, read-only).
    // It must not depend on systemServerSafeModeEnabled, which gates the
    // system_server mutation entries (see MutationPolicy.shouldInstallTarget).
    // Coupling them meant a device with safe mode on produced zero perf data.
    val probeHooksEnabled: Boolean = globalLogEnabled

    companion object {
        @JvmStatic
        fun fromStore(store: DpisConfigStore?): HookRuntimePolicy = store?.let {
            HookRuntimePolicy(
                it.isSystemServerHooksEnabled(),
                it.isSystemServerHooksEnabled(),
                it.isSystemServerSafeModeEnabled(),
                it.isGlobalLogEnabled(),
            )
        } ?: HookRuntimePolicy(true, true, true, false)

        @JvmStatic
        fun fromSnapshot(snapshot: ConfigSnapshot?): HookRuntimePolicy = snapshot?.let {
            HookRuntimePolicy(
                it.isSystemServerHooksEnabled(),
                it.isSystemServerHooksEnabled(),
                it.isSystemServerSafeModeEnabled(),
                it.isGlobalLogEnabled(),
            )
        } ?: HookRuntimePolicy(true, true, true, false)

        @JvmStatic
        fun fromNullableStore(store: DpisConfigStore?): HookRuntimePolicy =
            fromStore(store)

        @JvmStatic
        fun fromEffectiveSystemHookState(
            store: DpisConfigStore?,
            systemServerHooksEffectiveEnabled: Boolean,
        ): HookRuntimePolicy = store?.let {
            HookRuntimePolicy(
                systemServerHooksEffectiveEnabled,
                it.isSystemServerHooksEnabled(),
                it.isSystemServerSafeModeEnabled(),
                it.isGlobalLogEnabled(),
            )
        } ?: HookRuntimePolicy(systemServerHooksEffectiveEnabled, true, true, false)
    }
}
