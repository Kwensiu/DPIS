package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.runtime.webapk.WebApkCarrierResolver

object ViewportModePolicy {
    @JvmStatic
    fun resolve(store: DpisConfigStore?, packageName: String?): String {
        if (store == null || packageName.isNullOrEmpty()) return ViewportApplyMode.OFF
        return resolve(store.isSystemServerHooksEnabled(), store, packageName)
    }

    @JvmStatic
    fun resolve(policy: HookRuntimePolicy?, store: DpisConfigStore?, packageName: String?): String {
        if (store == null || packageName.isNullOrEmpty()) return ViewportApplyMode.OFF
        return resolve(policy?.systemServerHooksEnabled ?: true, store, packageName)
    }

    private fun resolve(
        systemHooksEnabled: Boolean,
        store: DpisConfigStore,
        packageName: String
    ): String =
        EffectiveModeResolver.resolveViewportMode(
            store.getTargetViewportApplyMode(packageName),
            systemHooksEnabled
        )

    /**
     * COMPAT projects app-process Resources while preserving the incoming Configuration density.
     *
     * The route decision is shared by every package; stored ResourcesImpl metrics carry the
     * target density separately. Revisit this contract only if COMPAT ownership moves out of
     * the app process or resource creation can no longer preserve the original density.
     */
    @JvmStatic
    fun shouldWriteTargetConfigurationDensity(viewportMode: String?): Boolean =
        ViewportApplyMode.normalize(viewportMode) != ViewportApplyMode.COMPAT

    @JvmStatic
    fun shouldApplyConfigurationOverride(store: DpisConfigStore?, packageName: String?): Boolean {
        if (shouldApplyWebApkOwnerConfigurationOverride(store, packageName)) return true
        return ViewportApplyMode.COMPAT == resolve(store, packageName)
    }

    @JvmStatic
    fun shouldApplyConfigurationOverride(
        policy: HookRuntimePolicy?,
        store: DpisConfigStore?,
        packageName: String?,
    ): Boolean {
        if (shouldApplyWebApkOwnerConfigurationOverride(store, packageName)) return true
        return ViewportApplyMode.COMPAT == resolve(policy, store, packageName)
    }

    @JvmStatic
    fun shouldApplyConfigurationOverride(
        store: DpisConfigStore?,
        packageName: String?,
        resolution: ViewportTargetResolution?,
        viewportNeedsUpdate: Boolean,
    ): Boolean {
        if (shouldApplyConfigurationOverride(store, packageName)) return true
        if (!viewportNeedsUpdate || store == null || packageName.isNullOrEmpty() ||
            resolution == null || !resolution.hasTarget()
        ) return false
        val requestedMode =
            ViewportApplyMode.normalize(store.getTargetViewportApplyMode(packageName))
        return ViewportApplyMode.AUTO == requestedMode && store.isSystemServerHooksEnabled()
    }

    @JvmStatic
    fun shouldApplyConfigurationOverride(
        policy: HookRuntimePolicy?,
        store: DpisConfigStore?,
        packageName: String?,
        resolution: ViewportTargetResolution?,
        viewportNeedsUpdate: Boolean,
    ): Boolean {
        if (shouldApplyConfigurationOverride(policy, store, packageName)) return true
        if (!viewportNeedsUpdate || store == null || packageName.isNullOrEmpty() ||
            resolution == null || !resolution.hasTarget()
        ) return false
        val requestedMode =
            ViewportApplyMode.normalize(store.getTargetViewportApplyMode(packageName))
        val systemHooksEnabled = policy?.systemServerHooksEnabled ?: true
        return ViewportApplyMode.AUTO == requestedMode && systemHooksEnabled
    }

    private fun shouldApplyWebApkOwnerConfigurationOverride(
        store: DpisConfigStore?,
        packageName: String?,
    ): Boolean {
        // WebAPK owner routing is an app-process bridge and remains compat-capable.
        return store != null && packageName != null &&
                WebApkCarrierResolver.isWebApkOwnerPackage(packageName) &&
                store.isTargetDpisEnabled(packageName) &&
                store.getTargetViewportSpec(packageName).isEnabled()
    }
}
