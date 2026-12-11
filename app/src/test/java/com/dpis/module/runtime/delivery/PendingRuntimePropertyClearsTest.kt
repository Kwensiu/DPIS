package com.dpis.module.runtime.delivery

import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.runtime.PropertyKeys
import com.dpis.module.quirks.WechatDpiPropertyBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class PendingRuntimePropertyClearsTest {
    private val owner = 10
    private val wechat = "com.tencent.mm"
    private val other = "com.example.removed"

    @Test
    fun noRootPreservesOwnerScopedWorkAndRecoveryClearsOnlyThatOwnersMirrors() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(FakePrefs(), owner)
        val pending = PendingRuntimePropertyClears(prefs)
        pending.record(owner, setOf(wechat))
        pending.record(owner, setOf(other))

        pending.retry(store, rootAvailable = false, ::unexpectedWrite)
        pending.retry(DpisConfigStore(FakePrefs(), 100), rootAvailable = true, ::unexpectedWrite)

        val actual = mutableListOf<String>()
        PendingRuntimePropertyClears(prefs).retry(store, rootAvailable = true) { command ->
            val (exitStatus, writes) = runShell(command)
            actual.addAll(writes)
            exitStatus == 0
        }

        val expected = expectedWrites(wechat) + expectedWrites(other) + listOf(
            "${WechatDpiPropertyBridge.propertyNameForPackage(wechat, owner)}=0",
            "${WechatDpiPropertyBridge.persistentPropertyNameForPackage(wechat, owner)}=0",
        )
        assertEquals(expected.sorted(), actual.sorted())
        PendingRuntimePropertyClears(prefs).retry(store, rootAvailable = true, ::unexpectedWrite)
    }

    @Test
    fun failedWriteLeavesWorkPendingUntilEveryWriteSucceeds() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(FakePrefs(), owner)
        val pending = PendingRuntimePropertyClears(prefs)
        pending.record(owner, setOf(other))
        val failingKey = PropertyKeys.name(other, owner, "vp")

        pending.retry(store, rootAvailable = true) { command ->
            val (exitStatus, writes) = runShell(command, failingKey)
            assertEquals(listOf("$failingKey=0"), writes)
            exitStatus == 0
        }

        val actual = mutableListOf<String>()
        PendingRuntimePropertyClears(prefs).retry(store, rootAvailable = true) { command ->
            val (exitStatus, writes) = runShell(command)
            actual.addAll(writes)
            exitStatus == 0
        }
        assertEquals(expectedWrites(other).sorted(), actual.sorted())
        pending.retry(store, rootAvailable = true, ::unexpectedWrite)
    }

    @Test
    fun reAddedPackageCancelsPendingWorkRatherThanClearingItsNewMirrors() {
        val prefs = FakePrefs()
        val configPrefs = FakePrefs()
        val store = DpisConfigStore(configPrefs, owner)
        val pending = PendingRuntimePropertyClears(prefs)
        pending.record(owner, setOf(other))
        pending.retry(store, rootAvailable = false, ::unexpectedWrite)
        assertTrue(store.setTargetTypefaceId(other, "font_readded"))

        PendingRuntimePropertyClears(prefs).retry(store, rootAvailable = true, ::unexpectedWrite)

        assertTrue(store.clearTargetPackageConfig(other))
        pending.retry(store, rootAvailable = true, ::unexpectedWrite)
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
