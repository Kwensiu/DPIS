package com.dpis.module

import org.junit.Assert.assertTrue
import org.junit.Test

/** Framework callbacks need wiring anchors; policy and projection behavior have callable tests. */
class LegacyRuntimeContractSourceTest {
    @Test
    fun resourcesImplCommitsStoredMetricsAfterFrameworkUpdate() {
        assertTrue(
            read("runtime/resources/LegacyResourceWriteHooks.kt").contains(
                "ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(",
            )
        )
    }

    @Test
    fun resourcesReadFallbackUsesTheSharedProjectionPolicy() {
        assertTrue(
            read("runtime/resources/LegacyResourceReadHooks.kt").contains(
                "ResourcesReadHooker.applyConfigurationOverride(",
            )
        )
    }

    @Test
    fun displayCallbacksUseTheSharedDisplayMutation() {
        assertTrue(
            read("runtime/display/LegacyDisplayHooks.kt").contains(
                "DisplayHookInstaller.applyDisplayMetrics(",
            )
        )
    }

    @Test
    fun fieldRewriteAvoidsDoubleScalingTextViewDelegation() {
        assertTrue(
            read("runtime/font/LegacyFieldRewriteHooks.kt").contains(
                "ForceTextSizeHookRuntime.isSpAlreadyCoveredByScaledDensity(",
            )
        )
    }

    @Test
    fun typefaceLoadingKeepsThePublishedFileFallback() {
        assertTrue(
            read("runtime/font/LegacyTypefaceHooks.kt").contains(
                "PublishedFontFileResolver.resolve(typefaceId)",
            )
        )
    }

    @Test
    fun rustProcessCallbacksUseTheSharedArgumentMutation() {
        assertTrue(
            read("runtime/hyperos/LegacyRustProcessHooks.kt").contains(
                "HyperOsRustProcessHookInstaller.applyEnvironmentArgsForLegacy(",
            )
        )
    }

    @Test
    fun wechatRouteUsesTheSharedMethodLocator() {
        assertTrue(
            read("wechat/LegacyWechatDpiHooks.kt").contains(
                "WechatDpiMethodLocator.locate(",
            )
        )
    }

    private fun read(path: String): String =
        SourceSmokeTestPaths.read("src/legacy/java/com/dpis/module/$path")
}
