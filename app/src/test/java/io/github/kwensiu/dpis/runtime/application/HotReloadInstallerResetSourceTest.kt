package io.github.kwensiu.dpis.runtime.application

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertTrue
import org.junit.Test

class HotReloadInstallerResetSourceTest {
    @Test
    fun flutterDeferredCacheCallbacksAreCancelledByHotReloadGeneration() {
        val source = SourceSmokeTestPaths.read("src/main/java/io/github/kwensiu/dpis/runtime/font/FlutterProcessCacheDirectory.kt")
        val generationCapture = source.indexOf("val attachGeneration = lifecycle.snapshot()")
        val attachProceed = source.indexOf("val result = chain.proceed()", generationCapture)
        assertTrue(generationCapture in 0 until attachProceed)
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/FlutterProcessCacheDirectory.kt",
            "lifecycle.reset()",
            "if (hookGeneration != lifecycle.snapshot() || attachHookInstalled) return",
            "val attachGeneration = lifecycle.snapshot()",
            "val result = chain.proceed()",
            "attachGeneration,",
            "if (actionGeneration != lifecycle.snapshot()) return",
        )
    }

    @Test
    fun processScopedInstallersDeclareHotReloadReset() {
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/ActivityThreadFontHookInstaller.java",
            "public static void resetForHotReload()",
            "installedPid = -1;",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/chromium/ChromiumViewportProbeHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/viewport/platform/display/DisplayHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/viewport/platform/display/DisplayViewportFallback.kt",
            "fun resetForHotReload()",
            "currentPackageNameUnavailable = false",
            "currentPackageNameMethod = null",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/ForceTextSizeHookInstaller.kt",
            "fun resetForHotReload()",
            "ForceTextSizeHookRuntime.resetForHotReload()",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/ForceTextSizeHookRuntime.kt",
            "fun resetForHotReload()",
            "ForceTextSizeTargets.resetForHotReload()",
            "ForceTextSizeDiagnostics.resetForHotReload()",
            "MutationScheduler.resetForHotReload()",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/FlutterSettingsFontHookInstaller.kt",
            "fun resetForHotReload()",
            "FlutterClassLoaderHooks.resetForHotReload()",
            "FlutterSemanticHooks.resetForHotReload()",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/FlutterClassLoaderHooks.java",
            "resetForHotReload()",
            "CLASS_LOADER_HOOK_INSTALLED.set(false)",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/FlutterSemanticHooks.java",
            "resetForHotReload()",
            "HOOKED_CLASSES.clear()",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/FlutterTypefaceOverlay.java",
            "resetForHotReload()",
            "TYPEFACE_OVERLAY_PATHS.clear()",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/PaintTextSizeFallbackHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/resources/QqMetricsOwner.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
            "clearManagerHooksLocked()",
            "targetPackageName = null",
            "targetClassLoader = null",
            "DisplayMetricsProviderRegistry.clear()",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/systemserver/HookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/TypefaceOverrideHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/window/ViewRootProbeHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/WebViewFontHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/window/WindowManagerProbeHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/window/WindowMetricsHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/window/WindowSessionProbeHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
    }

    @Test
    fun appProcessResetterCentralizesHotReloadResetContract() {
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/application/AppProcessHotReloadResetter.kt",
            "fun resetAll()",
            "ActivityThreadFontHookInstaller.resetForHotReload()",
            "ChromiumViewportProbeHookInstaller.resetForHotReload()",
            "DisplayHookInstaller.resetForHotReload()",
            "ForceTextSizeHookInstaller.resetForHotReload()",
            "FlutterSettingsFontHookInstaller.resetForHotReload()",
            "HyperOsFlutterFontHookInstaller.resetForHotReload()",
            "QqMetricsOwner.resetForHotReload()",
            "ResourcesProbeHookInstaller.resetForHotReload()",
            "ResourcesManagerHooker.resetForHotReload()",
            "ResourcesImplHookInstaller.resetForHotReload()",
            "ResourcesReadHooker.resetForHotReload()",
            "TypefaceOverrideHookInstaller.resetForHotReload()",
            "ViewRootProbeHookInstaller.resetForHotReload()",
            "WebViewFontHookInstaller.resetForHotReload()",
            "WindowBoundsState.resetForHotReload()",
            "WebApkRuntimeOwnerBridge.resetForHotReload()",
            "WindowManagerProbeHookInstaller.resetForHotReload()",
            "WindowMetricsHookInstaller.resetForHotReload()",
            "WindowSessionProbeHookInstaller.resetForHotReload()",
        )
    }

    @Test
    fun sharedHookInstallersClearInstalledFlagsForHotReload() {
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/resources/impl/ResourcesImplHookInstaller.kt",
            "fun resetForHotReload()",
            "hookInstalled = false",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/resources/manager/ResourcesManagerHooker.kt",
            "fun resetForHotReload()",
            "hookInstalled = false",
        )
        assertSourceContains(
            "src/main/java/io/github/kwensiu/dpis/runtime/resources/read/ResourcesReadHooker.kt",
            "fun resetForHotReload()",
            "hookInstalled = false",
        )
    }

    private fun assertSourceContains(
        relativePath: String,
        vararg expected: String,
    ) {
        val source = SourceSmokeTestPaths.read(relativePath)
        for (snippet in expected) {
            assertTrue("$relativePath should contain: $snippet", source.contains(snippet))
        }
    }
}
