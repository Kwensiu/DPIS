package io.github.kwensiu.dpis.config

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import javax.xml.parsers.DocumentBuilderFactory

import org.junit.Assert.*
import org.junit.Test

/** Debug entrypoints need Android lifecycle objects, so keep only their deployment/wiring contracts. */
class DebugConfigBroadcastReceiverSourceTest {
    @Test
    fun debugControlIsExposedOnlyInDebugArtifacts() {
        val debug = read("src/debug/AndroidManifest.xml")
        val main = read("src/main/AndroidManifest.xml")
        assertTrue(debug.contains("io.github.kwensiu.dpis.DEBUG_SET_PACKAGE_CONFIG"))
        assertFalse(main.contains("DEBUG_SET_PACKAGE_CONFIG"))
        for (name in listOf("DebugConfigActivity", "DebugConfigBroadcastReceiver")) {
            assertTrue(debug.contains(name))
            assertFalse(main.contains(name))
        }
    }

    @Test
    fun bothExportedConfigEntrypointsRequireDumpPermission() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(read("src/debug/AndroidManifest.xml").byteInputStream())
        for ((tag, name) in listOf("activity" to ".DebugConfigActivity", "receiver" to ".DebugConfigBroadcastReceiver")) {
            val components = manifest.getElementsByTagName(tag)
            val entry = (0 until components.length).map { components.item(it).attributes }
                .single { it.getNamedItem("android:name").nodeValue == name }
            assertEquals(name, "true", entry.getNamedItem("android:exported")?.nodeValue)
            assertEquals(name, "android.permission.DUMP", entry.getNamedItem("android:permission")?.nodeValue)
        }
    }

    @Test
    fun activityAndBroadcastShareTheSameDebugMutationBoundary() {
        assertTrue(
            read("src/debug/java/io/github/kwensiu/dpis/DebugConfigActivity.java")
                .contains("DebugConfigApplier.apply(this, getIntent(), false)")
        )
        assertTrue(
            read("src/debug/java/io/github/kwensiu/dpis/DebugConfigBroadcastReceiver.java")
                .contains("DebugConfigApplier.apply(context, intent, true)")
        )
    }

    @Test
    fun debugRestartDelegatesToTheUserScopedExplicitLauncher() {
        val source = read("src/debug/java/io/github/kwensiu/dpis/DebugConfigApplier.kt")
        // RootAppProcessLauncherTest covers user and component resolution.
        assertTrue(Regex("RootAppProcessLauncher\\([^)]*\\)\\.restart\\(").containsMatchIn(source))
        assertFalse(source.contains("monkey"))
    }

    private fun read(path: String): String = SourceSmokeTestPaths.read(path)
}
