package com.dpis.module

import org.junit.Assert.assertTrue
import org.junit.Test

/** Framework callbacks need wiring anchors; policy and projection behavior have callable tests. */
class Xposed82RuntimeContractSourceTest {
    @Test
    fun rejectedResourceCallbackCarriesGateResultToAfterHook() {
        val source = read("runtime/resources/ResourceWriteHooks.kt")

        assertTrue(
            source.contains("param.setObjectExtra(VIEWPORT_GATE_REJECTED_EXTRA, viewportGateRejected)"),
        )
        assertTrue(
            source.contains("param.getObjectExtra(VIEWPORT_GATE_REJECTED_EXTRA) as? Boolean ?: false"),
        )
        assertTrue(source.contains("viewportGateRejected = viewportGateRejected"))
    }

    @Test
    fun legacyResourceWritesUseTheResolvedViewportRoute() {
        assertTrue(
            read("entry/Xposed82Runtime.kt").contains("executionPlan.viewportEnabled")
        )
        assertTrue(
            read("runtime/resources/ResourceWriteHooks.kt").contains(
                "viewportHandlingEnabled = viewportHandlingEnabled,"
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
    fun resourcesReadMetricsPreserveResourceAndStoreContextForSettledReuse() {
        val source = read("runtime/resources/ResourceReadHooks.kt")

        assertTrue(
            Regex(
                """ResourcesReadHooker\.applyMetricsOverride\s*\(\s*thisObject,\s*result,\s*config,\s*activePackage,\s*activeStore,\s*\)""",
            ).containsMatchIn(source)
        )
        assertTrue(
            Regex(
                """ResourcesReadHooker\.applyMetricsOverride\s*\(\s*result,\s*result\.displayMetrics,\s*config,\s*activePackage,\s*activeStore,\s*\)""",
            ).containsMatchIn(source)
        )
    }

    @Test
    fun displayCallbacksUseTheSharedDisplayMutation() {
        assertTrue(
            read("viewport/platform/display/DisplayHooks.kt").contains(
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
