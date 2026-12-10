package com.dpis.module.hooks

import com.dpis.module.SourceSmokeTestPaths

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
            read("runtime/legacy/Xposed82Runtime.kt").contains("executionPlan.viewportEnabled")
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
            source.contains(
                """
                            thisObject,
                            result,
                            config,
                            activePackage,
                            activeStore,
                        """
            )
        )
        assertTrue(
            source.contains(
                """
                            result,
                            result.displayMetrics,
                            config,
                            activePackage,
                            activeStore,
                        """
            )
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

    @Test
    fun appProcessPlannerUsesTheLegacyStoreOwnerUser() {
        val source = read("runtime/legacy/Xposed82Runtime.kt")

        assertTrue(
            source.contains(
                "ownerUserId = store.packageConfigOwnerUserId(),",
            )
        )
    }

    @Test
    fun flavorResolvedViewportIntentPrecedesRegistrationAndUsesFinalExecutionPlan() {
        val legacy = read("runtime/legacy/Xposed82Runtime.kt")
        val legacyEligible = legacy.indexOf("if (!plan.shouldInstallLegacyHooks(executionPlan))")
        val legacyEvent = legacy.indexOf("RuntimeBridgeEvents.emitViewportInstallIntent(")
        val legacyRegistration = legacy.indexOf("ResourceWriteHooks(routeRegistration).installResourcesImplHook(")
        val legacyRouteRegistration = legacy.indexOf(
            "val routeRegistration = registration.withRegistrationAttempt(registrationAttempt)",
        )

        assertTrue(legacyEligible >= 0 && legacyEligible < legacyEvent)
        assertTrue(legacyEvent < legacyRouteRegistration && legacyRouteRegistration < legacyRegistration)
        assertTrue(legacy.substring(legacyEvent, legacyRegistration).contains("packagePlan = plan"))
        assertTrue(legacy.substring(legacyEvent, legacyRegistration).contains("executionPlan = executionPlan"))
        assertTrue(legacy.substring(legacyEvent, legacyRegistration).contains("viewportInstallIntent = viewportInstallIntent"))
        assertTrue(legacy.contains("if (resourcesImplRoute.selected || resourcesImplFontOnlyRoute.selected)"))
        assertTrue(legacy.contains("if (resourcesManagerRoute.selected || resourcesManagerFontOnlyRoute.selected)"))
        assertTrue(legacy.contains("if (readViewportRoute.selected || readFontRoute.selected)"))

        val modern = readMain("runtime/installation/RuntimeHookInstallation.kt")
        val modernEligible = modern.indexOf("if (!finalPackagePlan.shouldInstallHooks(executionPlan))")
        val modernEvent = modern.indexOf("RuntimeBridgeEvents.emitViewportInstallIntent(")
        val modernRegistration = modern.indexOf("AppProcessHookInstaller.install(", modernEvent)

        assertTrue(modernEligible >= 0 && modernEligible < modernEvent)
        assertTrue(modernEvent < modernRegistration)
        assertTrue(modern.substring(modernEvent, modernRegistration).contains("packagePlan = finalPackagePlan"))
        assertTrue(modern.substring(modernEvent, modernRegistration).contains("executionPlan = executionPlan"))
        assertTrue(modern.substring(modernEvent, modernRegistration).contains("viewportInstallIntent = viewportInstallIntent"))
    }


    private fun read(path: String): String =
        SourceSmokeTestPaths.read("src/legacy/java/com/dpis/module/$path")

    private fun readMain(path: String): String =
        SourceSmokeTestPaths.read("src/main/java/com/dpis/module/$path")
}
