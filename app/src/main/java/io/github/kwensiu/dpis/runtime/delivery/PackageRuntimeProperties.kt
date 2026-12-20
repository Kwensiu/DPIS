package io.github.kwensiu.dpis.runtime.delivery

import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.hookdomain.Decision
import io.github.kwensiu.dpis.fonts.hookdomain.PropertyCommands
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookDomainOverrideStore
import io.github.kwensiu.dpis.quirks.WechatDpiPropertySyncer
import io.github.kwensiu.dpis.runtime.delivery.PendingRuntimePropertyClears.Scope
import io.github.kwensiu.dpis.runtime.font.FontRuntimePropertySyncer
import io.github.kwensiu.dpis.runtime.transport.RootCommandRunner
import io.github.kwensiu.dpis.viewport.ViewportPropertySyncer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.withLock
import kotlin.concurrent.write

/** Reconciles an app-side package mirror against its owner's persisted configuration. */
internal class PackageRuntimeProperties(
    private val runCommand: (String) -> Boolean,
    private val pendingClears: () -> PendingRuntimePropertyClears?,
    private val requestRecovery: () -> Unit,
) {
    constructor(runCommand: (String) -> Boolean) : this(runCommand, { null }, {})

    private val owners = ConcurrentHashMap<Int, OwnerLocks>()

    fun sync(packageName: String?, store: DpisConfigStore?): Boolean {
        if (packageName.isNullOrBlank() || store == null) return false
        return publish(packageName, store, fromRecovery = false)
    }

    fun syncAfterSaveAsync(
        packageName: String?,
        store: DpisConfigStore?,
        onComplete: ((Boolean) -> Unit)? = null,
    ) = syncRecordedAsync(packageName, store, Scope.PACKAGE, onComplete)

    fun syncSavedPackagesAsync(
        packages: Collection<String>,
        store: DpisConfigStore,
        onComplete: ((Int) -> Unit)? = null,
    ) = syncRecordedAsync(packages, store, Scope.PACKAGE, onComplete)

    fun replayConfigured(store: DpisConfigStore) {
        val configuredPackages = store.getConfiguredPackages()
        for (packageName in configuredPackages) {
            if (!packageName.isNullOrBlank()) publish(packageName, store, fromRecovery = true)
        }
        if (WechatDpiConfig.PACKAGE_NAME !in configuredPackages) {
            publish(WechatDpiConfig.PACKAGE_NAME, store, fromRecovery = true)
        }
    }

    fun syncAfterPackageClearAsync(
        packageName: String,
        store: DpisConfigStore,
        onComplete: ((Boolean) -> Unit)? = null,
    ) = syncAfterSaveAsync(packageName, store, onComplete)

    fun syncAfterPackageClearAsync(
        packages: Collection<String>,
        store: DpisConfigStore,
        onComplete: ((Int) -> Unit)? = null,
    ) = syncSavedPackagesAsync(packages, store, onComplete)

    fun syncFontScaleAsync(
        packageName: String?,
        store: DpisConfigStore?,
        onComplete: ((Boolean) -> Unit)? = null,
    ) = syncRecordedAsync(packageName, store, Scope.FONT_SCALE, onComplete)

    fun syncTypefaceAsync(
        packageName: String?,
        store: DpisConfigStore?,
        onComplete: ((Boolean) -> Unit)? = null,
    ) = syncRecordedAsync(packageName, store, Scope.TYPEFACE, onComplete)

    fun syncTypefacesAsync(
        packages: Collection<String>,
        store: DpisConfigStore,
        onComplete: ((Int) -> Unit)? = null,
    ) = syncRecordedAsync(packages, store, Scope.TYPEFACE, onComplete)

    private fun publish(packageName: String, store: DpisConfigStore, fromRecovery: Boolean): Boolean {
        val owner = store.packageConfigOwnerUserId()
        val synced = withPackageLock(owner, packageName) {
            runChecked(packageCommand(packageName, store, owner, clearMissingFontScale = false))
        }
        if (!synced && !fromRecovery) requestRecovery()
        return synced
    }

    fun syncForLaunch(
        packageName: String,
        store: DpisConfigStore,
        deadlineNanos: Long,
    ): RootCommandRunner.TimedResult = syncForLaunch(
        packageName,
        store,
        deadlineNanos,
        RootCommandRunner::runWithTimeout,
    )

    internal fun syncForLaunch(
        packageName: String,
        store: DpisConfigStore,
        deadlineNanos: Long,
        runCommandWithTimeout: (String, Long) -> RootCommandRunner.TimedResult,
    ): RootCommandRunner.TimedResult {
        val owner = store.packageConfigOwnerUserId()
        val result = withPackageLock(
            owner,
            packageName,
            deadlineNanos,
            onTimeout = {
                RootCommandRunner.TimedResult(success = false, timedOut = true)
            },
            onInterrupted = {
                RootCommandRunner.TimedResult(success = false, timedOut = false)
            },
        ) {
            val remainingMillis = java.util.concurrent.TimeUnit.NANOSECONDS
                .toMillis(deadlineNanos - System.nanoTime())
            if (remainingMillis <= 0) {
                RootCommandRunner.TimedResult(success = false, timedOut = true)
            } else {
                runCommandWithTimeout(
                    "set -e\n${packageCommand(packageName, store, owner, clearMissingFontScale = true)}",
                    remainingMillis,
                )
            }
        }
        if (!result.success) requestRecovery()
        return result
    }

    private fun syncRecordedAsync(
        packageName: String?,
        store: DpisConfigStore?,
        scope: Scope,
        onComplete: ((Boolean) -> Unit)?,
    ) {
        if (packageName.isNullOrBlank() || store == null) {
            onComplete?.invoke(false)
            return
        }
        syncRecordedAsync(listOf(packageName), store, scope) { onComplete?.invoke(it == 0) }
    }

    private fun syncRecordedAsync(
        packages: Collection<String>,
        store: DpisConfigStore,
        scope: Scope,
        onComplete: ((Int) -> Unit)?,
    ) {
        if (packages.isEmpty()) return
        val targets = packages.toSet()
        val pending = pendingClears()
        pending?.record(store.packageConfigOwnerUserId(), targets, scope)
        dispatch {
            val failed = writeRecorded(targets, store, scope, pending)
            onComplete?.invoke(failed)
        }
    }

    private fun writeRecorded(
        packages: Collection<String>,
        store: DpisConfigStore,
        scope: Scope,
        pending: PendingRuntimePropertyClears?,
    ): Int {
        val owner = store.packageConfigOwnerUserId()
        val failed = packages.count { packageName ->
            !withPackageLock(owner, packageName) {
                pending?.write(packageName, owner, scope) { writeScope(packageName, store, owner, scope) }
                    ?: writeScope(packageName, store, owner, scope)
            }
        }
        if (failed != 0) requestRecovery()
        return failed
    }

    fun <T> withPackageLock(ownerUserId: Int, packageName: String, action: () -> T): T {
        val locks = owners.computeIfAbsent(ownerUserId) { OwnerLocks() }
        return locks.installCleanup.read {
            // Keep the lock instance stable even if another request already holds its reference.
            locks.packages.computeIfAbsent(packageName) { ReentrantLock() }.withLock(action)
        }
    }

    fun <T> withPackageLock(
        ownerUserId: Int,
        packageName: String,
        deadlineNanos: Long,
        onTimeout: () -> T,
        onInterrupted: () -> T,
        action: () -> T,
    ): T {
        val locks = owners.computeIfAbsent(ownerUserId) { OwnerLocks() }
        val remainingForRead = deadlineNanos - System.nanoTime()
        if (remainingForRead <= 0) return onTimeout()
        try {
            if (!locks.installCleanup.readLock().tryLock(remainingForRead, java.util.concurrent.TimeUnit.NANOSECONDS)) {
                return onTimeout()
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return onInterrupted()
        }
        try {
            val remainingForPackage = deadlineNanos - System.nanoTime()
            if (remainingForPackage <= 0) return onTimeout()
            val packageLock = locks.packages.computeIfAbsent(packageName) { ReentrantLock() }
            try {
                if (!packageLock.tryLock(remainingForPackage, java.util.concurrent.TimeUnit.NANOSECONDS)) {
                    return onTimeout()
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return onInterrupted()
            }
            try {
                return action()
            } finally {
                packageLock.unlock()
            }
        } finally {
            locks.installCleanup.readLock().unlock()
        }
    }

    fun <T> withOwnerCleanupLock(ownerUserId: Int, action: () -> T): T =
        owners.computeIfAbsent(ownerUserId) { OwnerLocks() }.installCleanup.write(action)

    // Both foreground writes and recovery invoke this under the package lock.
    fun writeScope(packageName: String, store: DpisConfigStore, owner: Int, scope: Scope): Boolean {
        val command = when (scope) {
            Scope.REMOVED_PACKAGE -> {
                if (packageName in store.getConfiguredPackages()) return true
                clearPackageCommand(packageName, owner)
            }
            Scope.PACKAGE -> if (store.isTargetDpisEnabled(packageName) && store.hasRealPackageConfig(packageName)) {
                packageCommand(packageName, store, owner, clearMissingFontScale = true)
            } else {
                clearPackageCommand(packageName, owner)
            }
            Scope.FONT_SCALE -> fontScaleCommand(packageName, store, owner, clearMissingFontScale = true)
            Scope.TYPEFACE -> typefaceCommand(packageName, store, owner)
        }
        return runChecked(command)
    }

    private fun runChecked(command: String): Boolean = runCommand("set -e; $command")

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
        val shared = PackageRuntimeProperties(
            RootCommandRunner::run,
            { RuntimePropertyRecoveryCoordinator.pendingClears },
            { RuntimePropertyRecoveryCoordinator.requestAfterWriteFailure() },
        )

        private fun dispatch(action: () -> Unit) {
            Thread(action, "DPIS-package-runtime-properties").apply { isDaemon = true }.start()
        }
    }
}
