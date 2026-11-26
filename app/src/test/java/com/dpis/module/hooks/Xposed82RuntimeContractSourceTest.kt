package com.dpis.module

import org.junit.Assert.assertTrue
import org.junit.Test

/** Framework callbacks need wiring anchors; policy and projection behavior have callable tests. */
class Xposed82RuntimeContractSourceTest {
    @Test
    fun resourcesImplCommitsStoredMetricsAfterFrameworkUpdate() {
        assertTrue(
            read("runtime/resources/ResourceWriteHooks.kt").contains(
                "ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(",
            )
        )
    }

    @Test
    fun resourcesReadFallbackUsesTheSharedProjectionPolicy() {
        assertTrue(
            read("runtime/resources/ResourceReadHooks.kt").contains(
                "ResourcesReadHooker.applyConfigurationOverride(",
            )
        )
    }

    @Test
    fun displayCallbacksUseTheSharedDisplayMutation() {
        assertTrue(
            read("runtime/display/DisplayHooks.kt").contains(
                "DisplayHookInstaller.applyDisplayMetrics(",
            )
        )
    }

    @Test
    fun fieldRewriteAvoidsDoubleScalingTextViewDelegation() {
        assertTrue(
            read("runtime/font/FieldRewriteHooks.kt").contains(
                "ForceTextSizeHookRuntime.isSpAlreadyCoveredByScaledDensity(",
            )
        )
    }

    @Test
    fun typefaceLoadingKeepsThePublishedFileFallback() {
        assertTrue(
            read("runtime/font/TypefaceHooks.kt").contains(
                "PublishedFontFileResolver.resolve(typefaceId)",
            )
        )
    }

    @Test
    fun rustProcessCallbacksUseTheSharedArgumentMutation() {
        assertTrue(
            read("runtime/hyperos/RustProcessHooks.kt").contains(
                "HyperOsRustProcessHookInstaller.applyEnvironmentArgsForLegacy(",
            )
        )
    }

    @Test
    fun wechatRouteUsesTheSharedMethodLocator() {
        assertTrue(
            read("wechat/WechatDpiHooks.kt").contains(
                "WechatDpiMethodLocator.locate(",
            )
        )
    }

    private fun read(path: String): String =
        SourceSmokeTestPaths.read("src/legacy/java/com/dpis/module/$path")
}
