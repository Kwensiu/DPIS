package io.github.kwensiu.dpis.runtime.delivery

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.PropertyKeys
import io.github.kwensiu.dpis.quirks.WechatDpiPropertyBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PendingRuntimePropertyClearsTest {
    private val owner = 10
    private val wechat = "com.tencent.mm"
    private val other = "com.example.removed"

    @Test
    fun noRootPreservesOwnerScopedWorkAndRecoveryClearsOnlyThatOwnersMirrors() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(FakePrefs(), owner)
        val pending = PendingRuntimePropertyClears(prefs, PackageRuntimeProperties(::unexpectedWrite))
        pending.record(owner, setOf(wechat))
        pending.record(owner, setOf(other))
        pending.retry(store, rootAvailable = false)
        pending.retry(DpisConfigStore(FakePrefs(), 100), rootAvailable = true)
        val actual = mutableListOf<String>()
        val writer = PackageRuntimeProperties { command ->
            val (exitStatus, writes) = runShell(command)
            actual.addAll(writes)
            exitStatus == 0
        }
        PendingRuntimePropertyClears(prefs, writer).retry(store, rootAvailable = true)

        val expected = buildList {
            addAll(expectedWrites(wechat))
            addAll(expectedWrites(other))
            add("${WechatDpiPropertyBridge.propertyNameForPackage(wechat, owner)}=0")
            add("${WechatDpiPropertyBridge.persistentPropertyNameForPackage(wechat, owner)}=0")
        }
        assertEquals(expected.sorted(), actual.sorted())
        pending.retry(store, rootAvailable = true)
    }

    @Test
    fun failedWriteLeavesWorkPendingUntilEveryWriteSucceeds() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(FakePrefs(), owner)
        val pending = PendingRuntimePropertyClears(prefs, PackageRuntimeProperties(::unexpectedWrite))
        pending.record(owner, setOf(other))
        val failingKey = PropertyKeys.name(other, owner, "vp")
        val failingWriter = PackageRuntimeProperties { command ->
            val (exitStatus, writes) = runShell(command, failingKey)
            assertEquals(listOf("$failingKey=0"), writes)
            exitStatus == 0
        }
        PendingRuntimePropertyClears(prefs, failingWriter).retry(store, rootAvailable = true)
        val actual = mutableListOf<String>()
        val writer = PackageRuntimeProperties { command ->
            val (exitStatus, writes) = runShell(command)
            actual.addAll(writes)
            exitStatus == 0
        }
        PendingRuntimePropertyClears(prefs, writer).retry(store, rootAvailable = true)
        assertEquals(expectedWrites(other).sorted(), actual.sorted())
        pending.retry(store, rootAvailable = true)
    }

    @Test
    fun reAddedPackageCancelsPendingWorkRatherThanClearingItsNewMirrors() {
        val prefs = FakePrefs()
        val configPrefs = FakePrefs()
        val store = DpisConfigStore(configPrefs, owner)
        val writer = PackageRuntimeProperties(::unexpectedWrite)
        val pending = PendingRuntimePropertyClears(prefs, writer)
        pending.record(owner, setOf(other))
        pending.retry(store, rootAvailable = false)
        assertTrue(store.setTargetTypefaceId(other, "font_readded"))
        PendingRuntimePropertyClears(prefs, writer).retry(store, rootAvailable = true)
        assertTrue(store.clearTargetPackageConfig(other))
        pending.retry(store, rootAvailable = true)
    }

    @Test
    fun recordingAnotherPackageDuringAClearPreservesTheNewWork() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(FakePrefs(), owner)
        val clearStarted = CountDownLatch(1)
        val recordFinished = CountDownLatch(1)
        val commands = mutableListOf<String>()
        val writer = PackageRuntimeProperties { command ->
            clearStarted.countDown()
            assertTrue("Concurrent record did not finish", recordFinished.await(5, TimeUnit.SECONDS))
            commands.add(command)
            true
        }
        val pending = PendingRuntimePropertyClears(prefs, writer)
        pending.record(owner, setOf(other))
        val executor = Executors.newSingleThreadExecutor()
        try {
            val retry = executor.submit { pending.retry(store, rootAvailable = true) }
            assertTrue("Pending clear did not start", clearStarted.await(5, TimeUnit.SECONDS))
            pending.record(owner, setOf(wechat))
            recordFinished.countDown()
            retry.get(5, TimeUnit.SECONDS)
            assertTrue(PropertyKeys.name(other, owner, "vp") in commands.single())
            commands.clear()

            pending.retry(store, rootAvailable = true)
            assertTrue(PropertyKeys.name(wechat, owner, "vp") in commands.single())
        } finally {
            recordFinished.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun successfulOlderWriteCannotAcknowledgeAnotherSaveOfTheSameScope() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(FakePrefs(), owner)
        val olderWriteStarted = CountDownLatch(1)
        val releaseOlderWrite = CountDownLatch(1)
        val olderResult = CompletableFuture<Boolean>()
        val newerResult = CompletableFuture<Boolean>()
        val typeface = PropertyKeys.name(other, owner, "typeface")
        val pendingRef = arrayOfNulls<PendingRuntimePropertyClears>(1)
        val writer = PackageRuntimeProperties({ command ->
            if ("'$typeface' 'serif'" in command) {
                olderWriteStarted.countDown()
                assertTrue(releaseOlderWrite.await(5, TimeUnit.SECONDS))
                true
            } else {
                false
            }
        }, { checkNotNull(pendingRef[0]) }, {})
        pendingRef[0] = PendingRuntimePropertyClears(prefs, writer)
        assertTrue(store.setTargetTypefaceId(other, "serif"))
        writer.syncTypefaceAsync(other, store, olderResult::complete)
        try {
            assertTrue(olderWriteStarted.await(5, TimeUnit.SECONDS))
            assertTrue(store.clearTargetTypefaceId(other))
            writer.syncTypefaceAsync(other, store, newerResult::complete)
            releaseOlderWrite.countDown()
            assertTrue(olderResult.get(5, TimeUnit.SECONDS))
            assertFalse(newerResult.get(5, TimeUnit.SECONDS))
        } finally {
            releaseOlderWrite.countDown()
        }

        val restarted = PendingRuntimePropertyClears(prefs, PackageRuntimeProperties { command ->
            val (status, writes) = runShell(command)
            val persistentTypeface = PropertyKeys.name(other, owner, "typeface", persistent = true)
            assertEquals(listOf("$typeface=0", "$persistentTypeface=0"), writes)
            status == 0
        })
        restarted.retry(store, rootAvailable = true)
        PendingRuntimePropertyClears(prefs, PackageRuntimeProperties(::unexpectedWrite))
            .retry(store, rootAvailable = true)
    }

    @Test
    fun middleSetpropFailureReportsFailedSyncEvenThoughTheLastSetpropWouldSucceed() {
        val store = DpisConfigStore(FakePrefs(), owner)
        val failingKey = PropertyKeys.name(other, owner, "vpcfg")
        val lastKey = PropertyKeys.name(other, owner, "hookdomains", persistent = true)
        val results = CompletableFuture<Boolean>()
        val attempts = mutableListOf<String>()
        val writer = PackageRuntimeProperties { command ->
            val (exitStatus, writes) = runShell(command, failingKey)
            attempts.addAll(writes)
            exitStatus == 0
        }
        assertTrue(store.setTargetTypefaceId(other, "serif"))

        writer.syncAfterSaveAsync(other, store, results::complete)

        assertFalse(results.get(5, TimeUnit.SECONDS))
        assertEquals(failingKey, attempts.last().substringBefore('='))
        assertTrue(attempts.size > 1)
        assertTrue(lastKey !in attempts.map { it.substringBefore('=') })
        assertEquals(0, runShell("setprop '$lastKey' '0'", failingKey).first)
        assertEquals("serif", store.getTargetTypefaceId(other))
    }

    @Test
    fun persistentFallbackFailureStillPublishesLivePropertiesAndReportsSuccess() {
        val store = DpisConfigStore(FakePrefs(), owner)
        val failingKey = PropertyKeys.name(other, owner, "vp", persistent = true)
        val lastKey = PropertyKeys.name(other, owner, "hookdomains", persistent = true)
        val results = CompletableFuture<Boolean>()
        val attempts = mutableListOf<String>()
        val writer = PackageRuntimeProperties { command ->
            val (exitStatus, writes) = runShell(command, failingKey)
            attempts.addAll(writes)
            exitStatus == 0
        }
        assertTrue(store.setTargetTypefaceId(other, "serif"))

        writer.syncAfterSaveAsync(other, store, results::complete)

        assertTrue(results.get(5, TimeUnit.SECONDS))
        assertTrue("$failingKey=0" in attempts)
        assertEquals(lastKey, attempts.last().substringBefore('='))
        assertEquals(expectedWrites(other, typefaceId = "serif").toSet(), attempts.toSet())
        assertEquals("serif", store.getTargetTypefaceId(other))
    }

    @Test
    fun batchReportsOnlyFailedSyncsAndKeepsBothSavedConfigs() {
        val store = DpisConfigStore(FakePrefs(), owner)
        val result = CompletableFuture<Int>()
        val recoveries = mutableListOf<Unit>()
        val failingKey = PropertyKeys.name(other, owner, "vp")
        val writer = PackageRuntimeProperties(
            { command -> runShell(command, failingKey).first == 0 },
            { null },
            { recoveries.add(Unit) },
        )
        assertTrue(store.setTargetTypefaceId(other, "serif"))
        assertTrue(store.setTargetTypefaceId(wechat, "sans"))

        writer.syncSavedPackagesAsync(listOf(other, wechat), store, result::complete)

        assertEquals(1, result.get(5, TimeUnit.SECONDS))
        assertEquals(1, recoveries.size)
        assertEquals("serif", store.getTargetTypefaceId(other))
        assertEquals("sans", store.getTargetTypefaceId(wechat))
    }

    @Test
    fun failedResetOfDeletedPackageSurvivesRestartAndRetriesOnlyWithRoot() {
        val prefs = FakePrefs()
        val config = FakePrefs()
        val store = DpisConfigStore(config, owner)
        val result = CompletableFuture<Boolean>()
        val recoveries = mutableListOf<Unit>()
        val pendingRef = arrayOfNulls<PendingRuntimePropertyClears>(1)
        val noRoot = PackageRuntimeProperties({ false }, { checkNotNull(pendingRef[0]) }, { recoveries.add(Unit) })
        val pending = PendingRuntimePropertyClears(prefs, noRoot)
        pendingRef[0] = pending
        assertTrue(store.setTargetTypefaceId(other, "serif"))
        assertTrue(store.clearTargetPackageConfig(other))
        assertTrue(other !in store.getConfiguredPackages())

        noRoot.syncAfterPackageClearAsync(other, store, result::complete)
        assertFalse(result.get(5, TimeUnit.SECONDS))
        assertEquals(1, recoveries.size)

        val writes = mutableListOf<String>()
        val restarted = PendingRuntimePropertyClears(prefs, PackageRuntimeProperties { command ->
            val (exitStatus, changed) = runShell(command)
            writes.addAll(changed)
            exitStatus == 0
        })
        val reloadedStore = DpisConfigStore(config, owner)
        restarted.retry(reloadedStore, rootAvailable = false)
        assertTrue(writes.isEmpty())
        restarted.retry(reloadedStore, rootAvailable = true)
        assertEquals(expectedWrites(other).sorted(), writes.sorted())
        restarted.retry(reloadedStore, rootAvailable = true)
        assertEquals(expectedWrites(other).size, writes.size)
    }

    @Test
    fun retryAcknowledgesOnlyTheSuccessfulScopeAndUsesTheLatestSavedTypeface() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(FakePrefs(), owner)
        assertTrue(store.setTargetFontScalePercent(other, 115))
        assertTrue(store.setTargetTypefaceId(other, "serif"))
        val scaleKey = PropertyKeys.name(other, owner, "font")
        val rustbinKey = PropertyKeys.name(other, owner, "rustbin")
        val typefaceKey = PropertyKeys.name(other, owner, "typeface")
        val writes = mutableListOf<List<String>>()
        val pending = PendingRuntimePropertyClears(prefs, PackageRuntimeProperties { command ->
            val (exitStatus, changed) = runShell(command, typefaceKey)
            writes.add(changed)
            exitStatus == 0
        })
        assertTrue(store.clearTargetFontScalePercent(other))
        assertTrue(store.clearTargetTypefaceId(other))
        pending.record(owner, setOf(other), PendingRuntimePropertyClears.Scope.FONT_SCALE)
        pending.record(owner, setOf(other), PendingRuntimePropertyClears.Scope.TYPEFACE)
        pending.retry(store, rootAvailable = true)
        val (fontScaleWrites, typefaceWrites) = writes
        assertTrue("$scaleKey=0" in fontScaleWrites)
        assertTrue("$rustbinKey=0" in fontScaleWrites)
        assertEquals(listOf("$typefaceKey=0"), typefaceWrites)
        assertTrue(store.setTargetTypefaceId(other, "new_typeface"))
        writes.clear()

        val restarted = PendingRuntimePropertyClears(prefs, PackageRuntimeProperties { command ->
            val (exitStatus, changed) = runShell(command)
            writes.add(changed)
            exitStatus == 0
        })
        restarted.retry(store, rootAvailable = true)
        val persistentTypeface = PropertyKeys.name(other, owner, "typeface", persistent = true)
        assertEquals(listOf("$typefaceKey=new_typeface", "$persistentTypeface=new_typeface"), writes.single())
        restarted.retry(store, rootAvailable = true)
        assertEquals(1, writes.size)
    }

    private fun expectedWrites(packageName: String, typefaceId: String = "0") = buildList {
        val zeroFields = listOf("vp", "vpscale", "vpcfg", "forcefont", "compatfont", "typeface", "hookdomains")
        val offFields = listOf("vptype", "vpmode", "fontmode")
        for (persistent in listOf(false, true)) {
            for (field in zeroFields) {
                val value = if (field == "typeface") typefaceId else "0"
                add("${PropertyKeys.name(packageName, owner, field, persistent)}=$value")
            }
            for (field in offFields) add("${PropertyKeys.name(packageName, owner, field, persistent)}=off")
        }
        for (field in listOf("font", "rustbin")) add("${PropertyKeys.name(packageName, owner, field)}=0")
    }

    private fun unexpectedWrite(command: String): Boolean =
        throw AssertionError("Unexpected property write: $command")

    private fun runShell(command: String, failingKey: String = ""): Pair<Int, List<String>> {
        val process = ProcessBuilder("sh", "-s").redirectErrorStream(true).start()
        try {
            process.outputStream.bufferedWriter().use { writer ->
                writer.write($$"setprop() { printf '%s=%s\\n' \"$1\" \"$2\"; test \"$1\" != '$$failingKey'; }\n")
                writer.write(command)
                writer.newLine()
            }
            assertTrue("Cleanup script did not exit", process.waitFor(10, TimeUnit.SECONDS))
            return process.exitValue() to process.inputStream.bufferedReader().use { it.readLines() }
        } finally {
            process.destroyForcibly()
        }
    }
}
