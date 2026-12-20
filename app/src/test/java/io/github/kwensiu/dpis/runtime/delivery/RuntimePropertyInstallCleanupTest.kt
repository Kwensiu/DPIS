package io.github.kwensiu.dpis.runtime.delivery

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.runtime.PropertyKeys
import io.github.kwensiu.dpis.quirks.WechatDpiPropertyBridge
import io.github.kwensiu.dpis.viewport.ViewportPropertyBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class RuntimePropertyInstallCleanupTest {
    private val packageName = "com.tencent.mm"
    private val owner = 10

    @Test
    fun clearsOnlyWhitelistedPropertiesForTheCurrentOwner() {
        val prefs = FakePrefs()
        val zeroFields = listOf("vp", "vpscale", "vpcfg", "forcefont", "compatfont", "typeface", "hookdomains")
        val offFields = listOf("vptype", "vpmode", "fontmode")
        val expected = buildMap {
            for (persistent in listOf(false, true)) {
                for (field in zeroFields) put(key(field, persistent), "0")
                for (field in offFields) put(key(field, persistent), "off")
            }
            put(key("font"), "0")
            put(key("rustbin"), "0")
            put(WechatDpiPropertyBridge.propertyNameForPackage(packageName, owner), "0")
            put(WechatDpiPropertyBridge.persistentPropertyNameForPackage(packageName, owner), "0")
        }
        val ignored = listOf(
            ViewportPropertyBridge.propertyNameForPackage(packageName, 0),
            ViewportPropertyBridge.propertyNameForPackage(packageName, 100),
            ViewportPropertyBridge.persistentPropertyNameForPackage(packageName, 100),
            key("font", persistent = true),
            key("vp.extra"),
            "debug.dpis.global_log_enabled",
            "debug.dpis.vp.010.12345678",
            "debug.dpis.vp.10.1234567",
            "debug.dpis.vp.10.1234567g",
            "debug.dpis.vp.10.1234567A",
            "debug.dpis.vp.10.123456789",
            "debug.dpis.vp.10.12345678.extra",
        )

        val writes = initialize(prefs, ignored + expected.keys)

        assertEquals(expected.entries.map { "${it.key}=${it.value}" }.sorted(), writes.sorted())
        assertCompleted(prefs)
    }

    @Test
    fun noMatchingPropertiesStillCompletesInitialization() {
        val prefs = FakePrefs()

        assertEquals(emptyList<String>(), initialize(prefs, listOf("debug.dpis.vp.100.12345678")))
        assertCompleted(prefs)
    }

    @Test
    fun failedEnumerationDoesNotWritePartialOutputAndCanBeRetried() {
        val prefs = FakePrefs()
        val property = key("vp")

        assertEquals(emptyList<String>(), initialize(prefs, listOf(property), getpropExit = 1))
        assertEquals(listOf("$property=0"), initialize(prefs, listOf(property)))
        assertCompleted(prefs)
    }

    @Test
    fun failedWriteIsNotMaskedByLaterSuccessfulWriteAndCanBeRetried() {
        val prefs = FakePrefs()
        val failing = key("vp")
        val succeeding = key("fontmode", persistent = true)
        val properties = listOf(failing, succeeding)
        val expected = listOf("$failing=0", "$succeeding=off")

        assertEquals(expected, initialize(prefs, properties, failedWrite = failing))
        assertEquals(expected, initialize(prefs, properties))
        assertCompleted(prefs)
    }

    private fun key(field: String, persistent: Boolean = false): String =
        PropertyKeys.name(packageName, owner, field, persistent)

    private fun assertCompleted(prefs: FakePrefs) {
        RuntimePropertyInstallCleanup.initializeOnce(prefs, owner) {
            throw AssertionError("Completed cleanup must not run again")
        }
    }

    private fun initialize(
        prefs: FakePrefs,
        properties: List<String>,
        getpropExit: Int = 0,
        failedWrite: String = "",
    ): List<String> {
        var writes = emptyList<String>()
        RuntimePropertyInstallCleanup.initializeOnce(prefs, owner) { command ->
            val script = buildString {
                appendLine("getprop() {")
                for (property in properties) appendLine("  printf '%s\\n' '[$property]: [old value]'")
                appendLine("  return $getpropExit")
                appendLine("}")
                appendLine("setprop() {")
                appendLine("  printf '%s=%s\\n' \"\$1\" \"\$2\"")
                appendLine("  test \"\$1\" != '$failedWrite'")
                appendLine("}")
                appendLine(command)
            }
            // Execute the production script against controlled getprop/setprop implementations.
            val process = ProcessBuilder("sh", "-s").redirectErrorStream(true).start()
            try {
                process.outputStream.bufferedWriter().use { it.write(script) }
                assertTrue("Cleanup script did not exit", process.waitFor(10, TimeUnit.SECONDS))
                writes = process.inputStream.bufferedReader().use { it.readLines() }
                process.exitValue() == 0
            } finally {
                process.destroyForcibly()
            }
        }
        return writes
    }
}
