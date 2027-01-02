package io.github.kwensiu.dpis.hooks

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory

class ModuleManifestMetadataTest {
    @Test
    @Throws(IOException::class)
    fun modernFlavorDeclaresSingleYukiEntryWithAutomaticReloadAndApi102Target() {
        val entry = read("src/modern/java/io/github/kwensiu/dpis/entry/ModernHookEntry.kt")

        assertEquals(1, Regex("@YukiHookLibXposedEntry\\(").findAll(entry).count())
        assertTrue(entry.contains("minApiVersion = 102"))
        assertTrue(entry.contains("targetApiVersion = 102"))
        assertTrue(entry.contains("scope = [\"system\"]"))
        assertTrue(entry.contains("staticScope = false"))
        assertTrue(entry.contains("hotReload = YukiHookLibXposedEntry.HotReload.AUTO"))
        assertFalse(entry.contains("javaEntries"))
    }

    @Test
    @Throws(IOException::class)
    fun legacyFrameworkLifecycleRegistersEarlyAndReusesOneRuntime() {
        val entry = read("src/legacy/java/io/github/kwensiu/dpis/entry/LegacyHookEntry.kt")
        val lifecycleIsRegisteredFromInit =
            entry.contains("override fun onHook() = encase {") &&
                    entry.contains("loadZygote { runtime.onZygote() }")
        val oneRuntimeInstanceServesRegisteredEvents =
            Regex("Xposed82Runtime\\(\\)").findAll(entry).count() == 1 &&
                    Regex("runtime\\.").findAll(entry).count() >= 2

        assertEquals(1, Regex("@YukiHookXposed82Entry\\(").findAll(entry).count())
        assertTrue(lifecycleIsRegisteredFromInit && oneRuntimeInstanceServesRegisteredEvents)
    }

    @Test
    @Throws(IOException::class)
    fun launcherAndModuleSettingsRemainExposed() {
        val manifest = read("src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android:name=\".MainActivityLauncher\""))
        assertTrue(manifest.contains("android:targetActivity=\".MainActivity\""))
        assertTrue(manifest.contains("de.robv.android.xposed.category.MODULE_SETTINGS"))
        assertTrue(manifest.contains("android.permission.QUERY_ALL_PACKAGES"))
    }

    @Test
    @Throws(IOException::class)
    fun mainActivityRetainsTheTaskWithoutClearingSecondaryPagesOnLauncherReentry() {
        val android = "http://schemas.android.com/apk/res/android"
        val manifest = DocumentBuilderFactory.newNSInstance().newDocumentBuilder()
            .parse(read("src/main/AndroidManifest.xml").byteInputStream())
        val activities = manifest.getElementsByTagName("activity")
        val main = (0 until activities.length)
            .map { activities.item(it) as Element }
            .single { it.getAttributeNS(android, "name") == ".MainActivity" }

        assertEquals("true", main.getAttributeNS(android, "alwaysRetainTaskState"))
        assertTrue(main.getAttributeNS(android, "launchMode") in listOf("", "standard", "singleTop"))
    }

    @Test
    @Throws(IOException::class)
    fun buildAndCiUseFlavorAwareTasks() {
        val build = read("build.gradle.kts")
        val ci = readRoot(".github/workflows/ci.yml")
        val release = readRoot(".github/workflows/release.yml")
        assertTrue(build.contains("testAllDebugUnitTests"))
        assertTrue(build.contains("testModernDebugUnitTest"))
        assertTrue(build.contains("isMinifyEnabled = true"))
        assertTrue(build.contains("getDefaultProguardFile(\"proguard-android-optimize.txt\")"))
        assertFalse(build.contains("compileLegacyApi100Entry"))
        assertTrue(ci.contains(":app:assembleModernDebug"))
        assertTrue(ci.contains(":app:assembleLegacyDebug"))
        assertFalse(ci.contains(":app:assembleDebug"))
        assertTrue(release.contains("app/build/outputs/apk/modern/release/\${APK_NAME}"))
        assertFalse(release.contains("app/build/outputs/apk/release/\${APK_NAME}"))
    }

    @Test
    @Throws(IOException::class)
    fun lifecycleRecoveryRequiresCompletedOnboardingAndDetectedRoot() {
        val manifest = read("src/main/AndroidManifest.xml")
        val app = read("src/main/java/io/github/kwensiu/dpis/DpisApplication.kt")
        val receiver =
            read("src/main/java/io/github/kwensiu/dpis/runtime/lifecycle/DpisPackageLifecycleReceiver.java")
        assertTrue(manifest.contains("android.permission.RECEIVE_BOOT_COMPLETED"))
        assertTrue(manifest.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(receiver.contains("DpisApplication.isOnboardingCompleted()"))
        assertTrue(receiver.contains("RootAccessProbe.refreshAsync"))
        assertTrue(receiver.contains("RuntimePropertyRecoveryCoordinator.resyncConfiguredTargetsAsync(context, recoveryStore)"))
        assertTrue(app.contains("if (hasCompletedOnboarding())"))
        assertTrue(app.contains("initializeRootRuntime(localStore)"))
    }

    private fun read(path: String): String = SourceSmokeTestPaths.read(path)

    private fun readRoot(path: String): String = SourceSmokeTestPaths.readRepositoryRoot(path)
}
