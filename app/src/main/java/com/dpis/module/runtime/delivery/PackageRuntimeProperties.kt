package com.dpis.module.runtime.delivery

import com.dpis.module.appconfig.WechatDpiConfig
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.hookdomain.Decision
import com.dpis.module.fonts.hookdomain.PropertyCommands
import com.dpis.module.fonts.runtime.FontApplyMode
import com.dpis.module.hooks.HookDomainOverrideStore
import com.dpis.module.quirks.WechatDpiPropertySyncer
import com.dpis.module.runtime.font.FontRuntimePropertySyncer
import com.dpis.module.runtime.transport.RootCommandRunner
import com.dpis.module.viewport.ViewportPropertySyncer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.withLock
import kotlin.concurrent.write

/** Reconciles an app-side package mirror against its owner's persisted configuration. */
internal class PackageRuntimeProperties(private val runCommand: (String) -> Boolean) {
    private val owners = ConcurrentHashMap<Int, OwnerLocks>()

    fun sync(
        packageName: String?,
        store: DpisConfigStore?,
        clearMissingFontScale: Boolean = false,
    ): Boolean = sync(packageName, store) { name, config, owner ->
        packageCommand(name, config, owner, clearMissingFontScale)
    }

    fun syncAsync(
        packageName: String?,
        store: DpisConfigStore?,
        clearMissingFontScale: Boolean = false,
    ) {
        if (packageName.isNullOrBlank() || store == null) return
        dispatch { sync(packageName, store, clearMissingFontScale) }
    }

    fun replayConfiguredAsync(store: DpisConfigStore) {
        dispatch {
            val configuredPackages = store.getConfiguredPackages()
            for (packageName in configuredPackages) {
                if (!packageName.isNullOrBlank()) sync(packageName, store)
            }
            if (WechatDpiConfig.PACKAGE_NAME !in configuredPackages) {
                sync(WechatDpiConfig.PACKAGE_NAME, store)
            }
        }
    }

    fun syncAfterPackageClearAsync(packageName: String, store: DpisConfigStore) {
        dispatch { syncAfterPackageClear(packageName, store) }
    }

    fun syncAfterPackageClearAsync(packages: Collection<String>, store: DpisConfigStore) {
        if (packages.isEmpty()) return
        dispatch { packages.forEach { syncAfterPackageClear(it, store) } }
    }

    fun syncAfterPackageClear(packageName: String, store: DpisConfigStore): Boolean =
        sync(packageName, store) { name, config, owner ->
            if (config.isTargetDpisEnabled(name) && config.hasRealPackageConfig(name)) {
                packageCommand(name, config, owner, clearMissingFontScale = false)
            } else {
                clearPackageCommand(name, owner)
            }
        }

    fun syncFontScale(packageName: String?, store: DpisConfigStore?): Boolean =
        sync(packageName, store) { name, config, owner ->
            fontScaleCommand(name, config, owner, clearMissingFontScale = true)
        }

    fun syncTypefaceAsync(packageName: String?, store: DpisConfigStore?) {
        if (packageName.isNullOrBlank() || store == null) return
        dispatch { sync(packageName, store, ::typefaceCommand) }
    }

    fun syncWechatAsync(packageName: String?, store: DpisConfigStore?) {
        if (packageName == null || !WechatDpiConfig.appliesTo(packageName) || store == null) return
        dispatch { sync(packageName, store, ::wechatCommand) }
    }

    private fun sync(
        packageName: String?,
        store: DpisConfigStore?,
        command: (String, DpisConfigStore, Int) -> String,
    ): Boolean {
        if (packageName.isNullOrBlank() || store == null) return false
        val owner = store.packageConfigOwnerUserId()
        return withPackageLock(owner, packageName) {
            runCommand(command(packageName, store, owner))
        }
    }

    fun <T> withPackageLock(ownerUserId: Int, packageName: String, action: () -> T): T {
        val locks = owners.computeIfAbsent(ownerUserId) { OwnerLocks() }
        return locks.installCleanup.read {
            // Keep the lock instance stable even if another request already holds its reference.
            locks.packages.computeIfAbsent(packageName) { ReentrantLock() }.withLock(action)
        }
    }

    fun <T> withOwnerCleanupLock(ownerUserId: Int, action: () -> T): T =
        owners.computeIfAbsent(ownerUserId) { OwnerLocks() }.installCleanup.write(action)

    // Called under the package lock after F9 has rechecked that the package is absent.
    fun clearPackage(packageName: String, ownerUserId: Int): Boolean =
        runCommand("set -e; " + clearPackageCommand(packageName, ownerUserId))

    private fun packageCommand(
        packageName: String,
        store: DpisConfigStore,
        owner: Int,
        clearMissingFontScale: Boolean,
    ): String = buildString {
        val enabled = store.isTargetDpisEnabled(packageName)
        val viewport = if (enabled) {
            ViewportPropertySyncer.buildCompatConfigCommand(
                packageName,
                store.getTargetViewportSpec(packageName),
                store.getTargetViewportApplyMode(packageName),
                owner,
            )
        } else {
            ViewportPropertySyncer.buildClearCommand(packageName, owner)
        }
        append(viewport)
        append("; ")
        append(fontScaleCommand(packageName, store, owner, clearMissingFontScale))
        append("; ")
        append(typefaceCommand(packageName, store, owner))
        append("; ")
        val override = if (enabled) HookDomainOverrideStore(store).read(packageName) else null
        append(
            if (override?.customPathEnabled == true) {
                PropertyCommands.buildPublish(packageName, override.enabledKnownDomains, owner)
            } else {
                PropertyCommands.buildClear(packageName, owner)
            },
        )
        if (WechatDpiConfig.appliesTo(packageName)) {
            append("; ")
            append(wechatCommand(packageName, store, owner))
        }
    }

    private fun clearPackageCommand(packageName: String, owner: Int): String = buildString {
        append(ViewportPropertySyncer.buildClearCommand(packageName, owner))
        append("; ")
        append(FontRuntimePropertySyncer.buildClearTargetCommand(packageName, owner))
        append("; ")
        append(PropertyCommands.buildClear(packageName, owner))
        if (WechatDpiConfig.appliesTo(packageName)) {
            append("; ")
            append(WechatDpiPropertySyncer.buildDpiCommand(packageName, null, owner))
        }
    }

    private fun fontScaleCommand(
        packageName: String,
        store: DpisConfigStore,
        owner: Int,
        clearMissingFontScale: Boolean,
    ): String {
        val enabled = store.isTargetDpisEnabled(packageName)
        val percent = if (enabled) store.getTargetFontScalePercent(packageName) else null
        if (percent == null && clearMissingFontScale) {
            return FontRuntimePropertySyncer.buildClearFontScaleCommand(packageName, owner)
        }
        val mode = if (percent != null) store.getTargetFontApplyMode(packageName) else FontApplyMode.OFF
        return FontRuntimePropertySyncer.buildTargetCommand(
            packageName,
            percent ?: 0,
            mode,
            percent != null && Decision.isHyperOsNativeFlutterEnabled(store, packageName),
            owner,
        )
    }

    private fun typefaceCommand(packageName: String, store: DpisConfigStore, owner: Int): String =
        FontRuntimePropertySyncer.buildTypefaceCommand(
            packageName,
            if (store.isTargetDpisEnabled(packageName)) store.getTargetTypefaceId(packageName) else null,
            owner,
        )

    private fun wechatCommand(packageName: String, store: DpisConfigStore, owner: Int): String =
        WechatDpiPropertySyncer.buildDpiCommand(
            packageName,
            if (store.isTargetDpisEnabled(packageName)) store.getWechatDpi(packageName) else null,
            owner,
        )

    private class OwnerLocks {
        val installCleanup = ReentrantReadWriteLock()
        val packages = ConcurrentHashMap<String, ReentrantLock>()
    }

    companion object {
        val shared = PackageRuntimeProperties(RootCommandRunner::run)

        private fun dispatch(action: () -> Unit) {
            Thread(action, "DPIS-package-runtime-properties").apply { isDaemon = true }.start()
        }
    }
}
