package com.dpis.module.hooks

import com.dpis.module.SourceSmokeTestPaths

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RuntimeEntryWiringTest {
    @Test
    @Throws(IOException::class)
    fun generatedModernEntryDelegatesFrameworkLifecycleToRuntime() {
        val entry =
            SourceSmokeTestPaths.read("src/modern/java/com/dpis/module/entry/ModernHookEntry.kt")

        assertTrue(entry.contains("ModernRuntime") && !entry.contains("ModuleMain"))
    }

    @Test
    fun selfPackageReadyNotifiesTheHomeActivationBridge() {
        assertTrue(runtimeSource().contains("XposedSelfActivation.markIfSelfPackage("))
    }

    @Test
    fun packageReadyKeepsAppSpecificRouteIntegration() {
        assertTrue(runtimeSource().contains("WechatDpiRouteCoordinator.handlePackageReady("))
    }

    @Test
    fun packageReadyUpdatesQqMetricsOwnerClassLoader() {
        assertTrue(supplementsSource().contains("QqMetricsOwner.updateClassLoader("))
    }

    @Test
    fun packageReadyInstallsQqMetricsOwnerHooksWithTheAppClassLoader() {
        assertTrue(supplementsSource().contains("QqMetricsOwner.bindOwner("))
        assertTrue(runtimeSource().contains("supplements.bindQqManagerMetricsOwner("))
    }

    @Test
    fun resourcesProbeInstallerDelegatesMetricsSelectionWithoutQqOwnership() {
        val source = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/runtime/resources/ResourcesProbeHookInstaller.kt",
        )
        assertTrue(source.contains("DisplayMetricsProviderRegistry.select("))
        assertTrue(!source.contains("QQ") && !source.contains("qq"))
    }

    @Test
    fun resourcesProbePlansInstallQqCopyProbeOwnerWithoutMetricsIsolation() {
        val source = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/runtime/installation/HookPlanRunner.kt",
        )
        val ownerInstallStart = source.indexOf(
            "if (plan.resourcesProbeEnabled || qqMetricsOwnerIsolationEnabled)",
        )
        assertTrue(ownerInstallStart >= 0)
        val nextInstallBlock = source.indexOf("if (plan.viewportProbeEnabled)", ownerInstallStart)
        assertTrue(nextInstallBlock > ownerInstallStart)
        assertTrue(
            source.substring(ownerInstallStart, nextInstallBlock)
                .contains("QqMetricsOwner.installForProcess("),
        )
    }

    @Test
    fun packageReadyCanRetryFlutterHooksWithTheApplicationClassLoader() {
        assertTrue(supplementsSource().contains("FlutterSettingsFontHookInstaller.retryWithAppClassLoader("))
    }

    @Test
    fun packageReadyCanRetryTypefaceHooksIndependentOfFontScale() {
        assertTrue(supplementsSource().contains("AppProcessHookInstaller.installTypefaceHooks("))
    }

    @Test
    fun packageReadyAndHotReloadTypefaceAttemptsKeepLifecycleAndProcessIdentity() {
        val runtime = runtimeSource()
        val reload = SourceSmokeTestPaths.read(
            "src/modern/java/com/dpis/module/runtime/modern/ModernReloadSession.kt",
        )
        val supplements = supplementsSource()
        assertTrue(runtime.contains("processName = packageSupplements.processName"))
        assertTrue(runtime.contains("TypefaceRetryLifecycleSource.PACKAGE_READY"))
        assertTrue(reload.contains("request.processName"))
        assertTrue(reload.contains("TypefaceRetryLifecycleSource.HOT_RELOAD_REPLAY"))

        val methodStart = supplements.indexOf("fun retryTypefaceHooksWithPackageReady(")
        val methodEnd = supplements.indexOf("\n    fun retryTypefaceFlutterProbe", methodStart)
        val method = supplements.substring(methodStart, methodEnd)
        val processGate = method.indexOf("HostProcess.isSystemServer(processName, packageName)")
        val configGate = method.indexOf("if (!packagePlan.targetDpisEnabled || !packagePlan.typefaceActive)")
        val attempt = method.indexOf("RuntimeBridgeEvents.emitTypefaceSupplementAttempt(")
        val installer = method.indexOf("AppProcessHookInstaller.installTypefaceHooks(")
        assertTrue(processGate >= 0 && processGate < configGate)
        assertTrue(configGate < attempt && attempt < installer)
        assertTrue(method.contains("ownerUserId = store.packageConfigOwnerUserId()"))
    }

    @Test
    fun chromiumProbeInstallationRequiresTheDebugPackageGate() {
        assertTrue(supplementsSource().contains("DebugPackageOverride.matches(\"debug.dpis.webapk.chromium_probe_package\", packageName)"))
    }

    @Test
    fun nativeFontHookDelegatesToTheTestedTransportPolicy() {
        val source = SourceSmokeTestPaths.read("src/main/cpp/dpis_native.cpp")

        assertTrue(source.contains("dpis::select_font_config("))
    }

    @Test
    fun debugBuildKeepsRuntimeHookLogsVisible() {
        val source =
            SourceSmokeTestPaths.read("src/main/java/com/dpis/module/diagnostics/DpisLog.kt")

        assertTrue(source.contains("BuildConfig.DEBUG || isLoggingEnabled()"))
    }

    @Test
    fun wechatPackageReadyUsesItsAppSpecificRouteCoordinator() {
        val source =
            SourceSmokeTestPaths.read("src/modern/java/com/dpis/module/wechat/WechatDpiRouteCoordinator.kt")

        assertTrue(source.contains("fun handlePackageReady("))
        assertTrue(runtimeSource().contains("WechatDpiRouteCoordinator.handlePackageReady("))
    }

    private fun supplementsSource(): String =
        SourceSmokeTestPaths.read("src/main/java/com/dpis/module/runtime/installation/PackageReadySupplements.kt")

    private fun runtimeSource(): String =
        SourceSmokeTestPaths.read("src/modern/java/com/dpis/module/runtime/modern/ModernRuntime.kt")
}
