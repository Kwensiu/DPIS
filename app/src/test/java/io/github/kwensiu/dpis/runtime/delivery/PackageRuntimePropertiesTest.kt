package io.github.kwensiu.dpis.runtime.delivery

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.hookdomain.PropertyBridge
import io.github.kwensiu.dpis.fonts.runtime.PropertyKeys
import io.github.kwensiu.dpis.hooks.HookDomainOverrideStore
import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.quirks.WechatDpiPropertyBridge
import io.github.kwensiu.dpis.runtime.transport.RootCommandRunner
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger

class PackageRuntimePropertiesTest {
    private val packageName = "com.example.app"
    private val owner = 10
    private val store = DpisConfigStore(FakePrefs(), owner)

    @Test
    fun inFlightPublishFinishesBeforeLaunchSyncWritesUpdatedConfig() {
        saveTargets(store, widthDp = 411, percent = 115)
        val root = ControlledRoot()
        val writer = PackageRuntimeProperties(root::run)
        val oldWrite = start { writer.sync(packageName, store) }
        try {
            await(root.firstCommandStarted)
            saveTargets(store, widthDp = 460, percent = 130)
            val domains = setOf("resources_font")
            assertTrue(HookDomainOverrideStore(store).save(packageName, domains, emptySet()))
            val launchSync = start { writer.sync(packageName, store) }
            launchSync.awaitLock()
            root.releaseFirstCommand.countDown()
            assertTrue(oldWrite.result())
            assertTrue(launchSync.result())
            assertEquals(2, root.callCount.get())
            assertMirror(root, "vp", "460")
            assertMirror(root, "compatfont", "130")
            assertMirror(root, "typeface", "serif")
            assertMirror(root, "hookdomains", PropertyBridge.encodeOverrideValue(packageName, domains))
        } finally {
            root.releaseFirstCommand.countDown()
        }
    }

    @Test
    fun launchSyncPublishesHookDomainsAndWechatDpiWithThePackageConfig() {
        val wechatPackage = WechatDpiConfig.PACKAGE_NAME
        val wechatStore = DpisConfigStore(FakePrefs(), owner)
        assertTrue(wechatStore.setTargetDpisEnabled(wechatPackage, true))
        assertTrue(wechatStore.setTargetViewportWidthDp(wechatPackage, 460))
        assertTrue(wechatStore.setTargetViewportApplyMode(wechatPackage, ViewportApplyMode.SYSTEM))
        assertTrue(wechatStore.setTargetFontScalePercent(wechatPackage, 130))
        assertTrue(wechatStore.setTargetTypefaceId(wechatPackage, "serif"))
        assertTrue(wechatStore.setWechatDpi(wechatPackage, 400))
        val domains = setOf("resources_font")
        assertTrue(HookDomainOverrideStore(wechatStore).save(wechatPackage, domains, emptySet()))
        val root = ControlledRoot()
        root.releaseFirstCommand.countDown()
        val writer = PackageRuntimeProperties(root::run)

        val result = writer.syncForLaunch(
            wechatPackage,
            wechatStore,
            System.nanoTime() + SECONDS.toNanos(5),
        ) { command, _ ->
            RootCommandRunner.TimedResult(
                success = root.run(command),
                timedOut = false,
            )
        }

        assertTrue(result.success)
        assertEquals("400", root.values[WechatDpiPropertyBridge.propertyNameForPackage(wechatPackage, owner)])
        assertEquals(
            "400",
            root.values[WechatDpiPropertyBridge.persistentPropertyNameForPackage(wechatPackage, owner)],
        )
        assertEquals(
            PropertyBridge.encodeOverrideValue(wechatPackage, domains),
            root.values[PropertyBridge.propertyNameForPackage(wechatPackage, owner)],
        )
        assertMirror(root, "vp", "460", wechatPackage)
    }

    @Test
    fun launchSyncDoesNotRunWriterWhenPackageLockTimesOut() {
        val root = ControlledRoot()
        val recoveryRequests = AtomicInteger()
        val writer = PackageRuntimeProperties(root::run, { null }, recoveryRequests::incrementAndGet)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = start {
            writer.withPackageLock(owner, packageName) {
                entered.countDown()
                await(release)
            }
        }
        assertTrue(entered.await(5, SECONDS))

        val result = writer.syncForLaunch(
            packageName,
            store,
            System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(50),
        ) { _, _ -> error("writer must not run") }
        release.countDown()
        holder.result()

        assertFalse(result.success)
        assertTrue(result.timedOut)
        assertTrue(root.commands.isEmpty())
        assertEquals(1, recoveryRequests.get())
    }

    @Test
    fun failedLaunchSyncRequestsRecoveryWhileSuccessfulSyncDoesNot() {
        val recoveryRequests = AtomicInteger()
        val writer = PackageRuntimeProperties({ true }, { null }, recoveryRequests::incrementAndGet)
        val deadline = System.nanoTime() + SECONDS.toNanos(5)

        val success = writer.syncForLaunch(packageName, store, deadline) { _, _ ->
            RootCommandRunner.TimedResult(success = true, timedOut = false)
        }
        assertTrue(success.success)
        assertEquals(0, recoveryRequests.get())

        val failure = writer.syncForLaunch(packageName, store, deadline) { _, _ ->
            RootCommandRunner.TimedResult(success = false, timedOut = false)
        }
        assertFalse(failure.success)
        assertEquals(1, recoveryRequests.get())
    }

    @Test
    fun boundedPackageLockTimesOutWithoutRunningWriter() {
        val writer = PackageRuntimeProperties { true }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = start {
            writer.withPackageLock(owner, packageName) {
                entered.countDown()
                await(release)
            }
        }
        assertTrue(entered.await(5, SECONDS))
        var wrote = false
        val result = writer.withPackageLock(
            owner,
            packageName,
            System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(50),
            onTimeout = { "timeout" },
            onInterrupted = { "interrupted" },
        ) {
            wrote = true
            "written"
        }
        release.countDown()
        holder.result()
        assertEquals("timeout", result)
        assertFalse(wrote)
    }

    @Test
    fun boundedPackageLockTimesOutBehindOwnerCleanup() {
        val writer = PackageRuntimeProperties { true }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = start {
            writer.withOwnerCleanupLock(owner) {
                entered.countDown()
                await(release)
            }
        }
        assertTrue(entered.await(5, SECONDS))
        var wrote = false
        val result = writer.withPackageLock(
            owner,
            packageName,
            System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(50),
            onTimeout = { "timeout" },
            onInterrupted = { "interrupted" },
        ) {
            wrote = true
            "written"
        }
        release.countDown()
        holder.result()
        assertEquals("timeout", result)
        assertFalse(wrote)
    }

    @Test
    fun reenablingRestoresOnlyTheSavedPackageBeforeRecovery() {
        saveTargets(store, widthDp = 411, percent = 115)
        assertTrue(store.setTargetFontScalePercent("com.example.other", 130))
        val root = ControlledRoot()
        root.releaseFirstCommand.countDown()
        val writer = PackageRuntimeProperties(root::run)
        assertTrue(store.setTargetDpisEnabled(packageName, false))
        val disabled = CompletableFuture<Boolean>()
        writer.syncAfterSaveAsync(packageName, store, disabled::complete)
        assertTrue(disabled.get(5, SECONDS))
        assertMirror(root, "compatfont", "0")
        assertMirror(root, "typeface", "0")

        assertTrue(store.setTargetDpisEnabled(packageName, true))
        val enabled = CompletableFuture<Int>()
        writer.syncSavedPackagesAsync(listOf(packageName), store, enabled::complete)

        assertEquals(0, enabled.get(5, SECONDS))
        assertEquals(2, root.callCount.get())
        assertMirror(root, "compatfont", "115")
        assertMirror(root, "fontmode", "system_emulation")
        assertMirror(root, "typeface", "serif")
    }

    @Test
    fun queuedRecoveryReadsClearedConfigAfterOlderPublish() {
        saveTargets(store, widthDp = 411, percent = 115)
        val root = ControlledRoot()
        root.values[key("font")] = "115"
        root.values[key("rustbin")] = "1"
        val writer = PackageRuntimeProperties(root::run)
        val oldWrite = start { writer.sync(packageName, store) }
        try {
            await(root.firstCommandStarted)
            val recovery = start { writer.sync(packageName, store) }
            recovery.awaitLock()
            assertTrue(store.setTargetDpisEnabled(packageName, false))
            val disable = CompletableFuture<Boolean>()
            writer.syncAfterPackageClearAsync(packageName, store, disable::complete)
            root.releaseFirstCommand.countDown()
            assertTrue(oldWrite.result())
            assertTrue(recovery.result())
            assertTrue(disable.get(5, SECONDS))
            assertEquals(listOf("411", "0", "0"), root.commands.map { it[key("vp")] })
            assertEquals(listOf(null, "0"), root.commands.drop(1).map { it[key("rustbin")] }.sortedBy { it != null })
            assertMirror(root, "vp", "0")
            assertMirror(root, "compatfont", "0")
            assertMirror(root, "typeface", "0")
            assertEquals("0", root.values[key("font")])
            assertEquals("0", root.values[key("rustbin")])
        } finally {
            root.releaseFirstCommand.countDown()
        }
    }

    @Test
    fun pendingClearRechecksReaddedPackageAndOtherOwnerCanWriteWhileOldWriteStalls() {
        val root = ControlledRoot()
        val writer = PackageRuntimeProperties(root::run)
        val pendingPrefs = FakePrefs()
        val pending = PendingRuntimePropertyClears(pendingPrefs, writer)
        // Record the removal and queue the retry while the old mirror owns the package lock.
        val oldWrite = start { writer.sync(packageName, store) }
        try {
            await(root.firstCommandStarted)
            start { pending.record(owner, setOf(packageName)) }.result()
            val retry = start { PendingRuntimePropertyClears(pendingPrefs, writer).retry(store, rootAvailable = true) }
            retry.awaitLock()
            saveTargets(store, widthDp = 460, percent = 130)
            val publish = start { writer.sync(packageName, store) }
            publish.awaitLock()
            val otherOwner = DpisConfigStore(FakePrefs(), 100)
            saveTargets(otherOwner, widthDp = 500, percent = 140)
            assertTrue(start { writer.sync(packageName, otherOwner) }.result())
            assertEquals("140", root.values[PropertyKeys.name(packageName, 100, "compatfont")])

            root.releaseFirstCommand.countDown()
            assertTrue(oldWrite.result())
            retry.result()
            assertTrue(publish.result())
            assertEquals(3, root.callCount.get())
            assertMirror(root, "vp", "460")
            assertMirror(root, "compatfont", "130")
        } finally {
            root.releaseFirstCommand.countDown()
        }
    }

    @Test
    fun clearingOnlyFontScaleLeavesIndependentTypefacePropertiesIntact() {
        saveTargets(store, widthDp = 411, percent = 115)
        val root = ControlledRoot()
        root.releaseFirstCommand.countDown()
        val writer = PackageRuntimeProperties(root::run)
        assertTrue(writer.sync(packageName, store))
        root.values[key("font")] = "115"
        root.values[key("rustbin")] = "1"
        assertTrue(store.clearTargetFontScalePercent(packageName))
        assertTrue(store.setTargetTypefaceId(packageName, "new_typeface"))

        assertTrue(writer.sync(packageName, store))
        assertEquals("115", root.values[key("font")])
        assertEquals("1", root.values[key("rustbin")])
        assertTrue(store.setTargetTypefaceId(packageName, "serif"))
        val synced = CompletableFuture<Boolean>()
        writer.syncFontScaleAsync(packageName, store, synced::complete)
        assertTrue(synced.get(5, SECONDS))

        assertEquals(3, root.callCount.get())
        assertMirror(root, "typeface", "new_typeface")
        assertMirror(root, "compatfont", "0")
        assertEquals("0", root.values[key("font")])
        assertEquals("0", root.values[key("rustbin")])
    }

    @Test
    fun failedWritesFromRecoveryDoNotRequestAnotherRecovery() {
        saveTargets(store, widthDp = 411, percent = 115)
        val requests = AtomicInteger()
        val writer = PackageRuntimeProperties({ false }, { null }, requests::incrementAndGet)

        assertFalse(writer.sync(packageName, store))
        assertEquals(1, requests.get())
        writer.replayConfigured(store)
        assertEquals(1, requests.get())
    }

    @Test
    fun batchTypefaceSyncMirrorsMixedFinalConfigToTransientAndPersistentProperties() {
        val packageWithoutTypeface = "com.example.cleared"
        assertTrue(store.setTargetTypefaceId(packageName, "restored_font"))
        assertTrue(store.setTargetTypefaceId(packageWithoutTypeface, "stale_font"))
        assertTrue(store.clearTargetTypefaceId(packageWithoutTypeface))
        val root = ControlledRoot()
        root.releaseFirstCommand.countDown()
        for (persistent in listOf(false, true)) {
            root.values[PropertyKeys.name(packageName, owner, "typeface", persistent)] = "0"
            root.values[PropertyKeys.name(packageWithoutTypeface, owner, "typeface", persistent)] = "stale_font"
        }
        val writer = PackageRuntimeProperties(root::run)
        val synced = CompletableFuture<Int>()

        writer.syncTypefacesAsync(listOf(packageName, packageWithoutTypeface), store, synced::complete)

        assertEquals(0, synced.get(5, SECONDS))
        assertMirror(root, "typeface", "restored_font")
        for (persistent in listOf(false, true)) {
            val clearedKey = PropertyKeys.name(packageWithoutTypeface, owner, "typeface", persistent)
            assertEquals("0", root.values[clearedKey])
        }
    }

    private fun saveTargets(store: DpisConfigStore, widthDp: Int, percent: Int) {
        assertTrue(store.setTargetViewportWidthDp(packageName, widthDp))
        assertTrue(store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM))
        assertTrue(store.setTargetFontScalePercent(packageName, percent))
        assertTrue(store.setTargetTypefaceId(packageName, "serif"))
    }

    private fun assertMirror(root: ControlledRoot, field: String, value: String) =
        assertMirror(root, field, value, packageName)

    private fun assertMirror(root: ControlledRoot, field: String, value: String, packageName: String) {
        assertEquals(value, PropertyKeys.name(packageName, owner, field).let(root.values::get))
        assertEquals(value, PropertyKeys.name(packageName, owner, field, persistent = true).let(root.values::get))
    }

    private fun key(field: String, persistent: Boolean = false) =
        PropertyKeys.name(packageName, owner, field, persistent)

    private class ControlledRoot {
        val firstCommandStarted = CountDownLatch(1)
        val releaseFirstCommand = CountDownLatch(1)
        val callCount = AtomicInteger()
        val values = ConcurrentHashMap<String, String>()
        val commands = ConcurrentLinkedQueue<Map<String, String>>()

        fun run(command: String): Boolean {
            if (callCount.incrementAndGet() == 1) {
                firstCommandStarted.countDown()
                await(releaseFirstCommand)
            }
            val writes = propertyWrite.findAll(command).associate { match ->
                val (key, value) = match.destructured
                key to value
            }
            values.putAll(writes)
            commands.add(writes)
            return true
        }
    }

    private class Worker<T>(action: () -> T) {
        private val task = FutureTask(action)
        private val thread = Thread(task).apply {
            isDaemon = true
            start()
        }

        fun result(): T = task.get(5, SECONDS)

        fun awaitLock() {
            val deadline = System.nanoTime() + SECONDS.toNanos(5)
            while (thread.state != Thread.State.WAITING && !task.isDone && System.nanoTime() < deadline) {
                Thread.yield()
            }
            assertFalse("Worker completed before the in-flight write released the package", task.isDone)
            assertEquals(Thread.State.WAITING, thread.state)
        }
    }

    private companion object {
        val propertyWrite = Regex("setprop '([^']+)' '([^']*)'")

        fun await(latch: CountDownLatch) {
            assertTrue("Timed out waiting for the controlled root command", latch.await(5, SECONDS))
        }

        fun <T> start(action: () -> T) = Worker(action)
    }
}
