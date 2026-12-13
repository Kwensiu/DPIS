package com.dpis.module.runtime.application

import com.dpis.module.SourceSmokeTestPaths
import org.junit.Assert.assertTrue
import org.junit.Test

class HotReloadInstallerResetSourceTest {
    @Test
    fun flutterDeferredCacheCallbacksAreCancelledByHotReloadGeneration() {
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/FlutterProcessCacheDirectory.kt",
            "generation++",
            "if (hookGeneration != generation || attachHookInstalled) return",
            "if (actionGeneration != generation) return",
            "if (actionGeneration == generation) action(cacheDirectory)",
        )
    }

    @Test
    fun processScopedInstallersDeclareHotReloadReset() {
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/ActivityThreadFontHookInstaller.java",
            "public static void resetForHotReload()",
            "installedPid = -1;",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/chromium/ChromiumViewportProbeHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/viewport/platform/display/DisplayHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/viewport/platform/display/DisplayViewportFallback.kt",
            "fun resetForHotReload()",
            "currentPackageNameUnavailable = false",
            "currentPackageNameMethod = null",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/ForceTextSizeHookInstaller.kt",
            "fun resetForHotReload()",
            "ForceTextSizeHookRuntime.resetForHotReload()",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/ForceTextSizeHookRuntime.kt",
            "fun resetForHotReload()",
            "ForceTextSizeTargets.resetForHotReload()",
            "ForceTextSizeDiagnostics.resetForHotReload()",
            "MutationScheduler.resetForHotReload()",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/FlutterSettingsFontHookInstaller.kt",
            "fun resetForHotReload()",
            "FlutterClassLoaderHooks.resetForHotReload()",
            "FlutterSemanticHooks.resetForHotReload()",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/FlutterClassLoaderHooks.java",
            "resetForHotReload()",
            "CLASS_LOADER_HOOK_INSTALLED.set(false)",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/FlutterSemanticHooks.java",
            "resetForHotReload()",
            "HOOKED_CLASSES.clear()",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/FlutterTypefaceOverlay.java",
            "resetForHotReload()",
            "TYPEFACE_OVERLAY_PATHS.clear()",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/PaintTextSizeFallbackHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/resources/QqMetricsOwner.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
            "clearManagerHooksLocked()",
            "targetPackageName = null",
            "targetClassLoader = null",
            "DisplayMetricsProviderRegistry.clear()",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/systemserver/HookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/TypefaceOverrideHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/window/ViewRootProbeHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/font/WebViewFontHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/window/WindowManagerProbeHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/window/WindowMetricsHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/window/WindowSessionProbeHookInstaller.kt",
            "fun resetForHotReload()",
            "installedPid = -1",
        )
    }

    @Test
    fun appProcessResetterCentralizesHotReloadResetContract() {
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/application/AppProcessHotReloadResetter.kt",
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
            "src/main/java/com/dpis/module/runtime/resources/impl/ResourcesImplHookInstaller.kt",
            "fun resetForHotReload()",
            "hookInstalled = false",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/resources/manager/ResourcesManagerHooker.kt",
            "fun resetForHotReload()",
            "hookInstalled = false",
        )
        assertSourceContains(
            "src/main/java/com/dpis/module/runtime/resources/read/ResourcesReadHooker.kt",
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
