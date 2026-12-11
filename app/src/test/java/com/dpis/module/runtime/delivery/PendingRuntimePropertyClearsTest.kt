package com.dpis.module.runtime.delivery

import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.runtime.PropertyKeys
import com.dpis.module.quirks.WechatDpiPropertyBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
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

        val expected = expectedWrites(wechat) + expectedWrites(other) + listOf(
            "${WechatDpiPropertyBridge.propertyNameForPackage(wechat, owner)}=0",
            "${WechatDpiPropertyBridge.persistentPropertyNameForPackage(wechat, owner)}=0",
        )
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

    private fun expectedWrites(packageName: String) = buildList {
        val zeroFields = listOf("vp", "vpscale", "vpcfg", "forcefont", "compatfont", "typeface", "hookdomains")
        val offFields = listOf("vptype", "vpmode", "fontmode")
        for (persistent in listOf(false, true)) {
            for (field in zeroFields) add("${PropertyKeys.name(packageName, owner, field, persistent)}=0")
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
                writer.write("setprop() { printf '%s=%s\\n' \"\$1\" \"\$2\"; test \"\$1\" != '$failingKey'; }\n")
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
