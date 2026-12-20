package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.ConfigSnapshotLoader
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.ModulePackagePlan
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.runtime.installation.ViewportInstallIntent
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RuntimeBridgePlanEventTest {
    @Before
    fun setUp() {
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeTransport.cancel { ShellResult(0, "") }
        RuntimeBridgeEvents.flushForTest()
    }

    @After
    fun tearDown() {
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeTransport.cancel { ShellResult(0, "") }
        RuntimeBridgeEvents.flushForTest()
    }

    @Test
    fun emitsFlavorResolvedViewportIntentBeforeRegistrationOnlyWhenCaptureAndBridgeAreAvailable() {
        val (packagePlan, executionPlan) = selectedPlan()
        val bridgeLines = mutableListOf<String>()

        RuntimeTransport.start(PACKAGE) { ShellResult(0, "") }
        assertTrue(
            RuntimeBridgeEvents.emitViewportInstallIntent(
                PACKAGE,
                OWNER_USER_ID,
                PROCESS,
                "modern-package-ready",
                packagePlan,
                executionPlan,
                ViewportInstallIntent.modern(executionPlan, PACKAGE),
            ) == null,
        )
        assertTrue(bridgeLines.isEmpty())

        RuntimeBridgeEvents.setBridgeSink(bridgeLines::add)
        RuntimeTransport.cancel { ShellResult(0, "") }
        assertTrue(
            RuntimeBridgeEvents.emitViewportInstallIntent(
                PACKAGE,
                OWNER_USER_ID,
                PROCESS,
                "modern-package-ready",
                packagePlan,
                executionPlan,
                ViewportInstallIntent.modern(executionPlan, PACKAGE),
            ) == null,
        )
        assertTrue(bridgeLines.isEmpty())

        RuntimeTransport.start(PACKAGE) { ShellResult(0, "") }
        val attempt = requireNotNull(
            RuntimeBridgeEvents.emitViewportInstallIntent(
                PACKAGE,
                OWNER_USER_ID,
                PROCESS,
                "modern-package-ready",
                packagePlan,
                executionPlan,
                ViewportInstallIntent.modern(executionPlan, PACKAGE),
            ),
        )
        val event = bridgeLines.single()
        assertTrue(event.contains("DPIS_DIAG_PLAN"))
        assertTrue(event.contains("source=target-process-plan"))
        assertTrue(event.contains("category=viewport_install_intent"))
        assertTrue(event.contains("route=viewport_install_intent"))
        assertTrue(event, event.contains("compatDisplayDensity=skipped:system-route-selected"))
        assertTrue(attempt.route == "viewport_install_intent")
        assertTrue(event.contains("stage=selected/pre-install"))
        assertTrue(event.contains("package=$PACKAGE"))
        assertTrue(event.contains("process=$PROCESS"))
        assertTrue(event.contains("attemptId=${attempt.attemptId}"))
        assertTrue(event.contains("sessionId=${attempt.correlationId}"))
        assertTrue(event.contains("correlationId=${attempt.correlationId}"))
        assertTrue(attempt.packageName == PACKAGE)
        assertTrue(attempt.ownerUserId == OWNER_USER_ID)
        assertTrue(attempt.processName == PROCESS)
        assertTrue(attempt.source == "modern-package-ready")
        assertTrue(event.contains("ownerUserId=$OWNER_USER_ID"))
        assertTrue(event.contains("installSource=modern-package-ready"))
        assertTrue(event.contains("requestedViewportMode=auto"))
        assertTrue(event.contains("resolvedViewportMode=system"))
        assertTrue(event.contains("viewportEnabled=true"))
        assertTrue(event.contains("requestedFontMode=${FontApplyMode.FIELD_REWRITE}"))
        assertTrue(event.contains("resolvedFontMode=${executionPlan.resolvedFontMode}"))
        assertTrue(event.contains("fontEnabled=true"))
        assertTrue(event.contains("resourcesHooksEnabled=${executionPlan.resourcesHooksEnabled}"))
        assertTrue(event.contains("resourcesWriteHooksEnabled=${executionPlan.resourcesWriteHooksEnabled}"))
        assertTrue(event.contains("resourcesImplHookEnabled=${executionPlan.resourcesImplHookEnabled}"))
        assertTrue(event.contains("resourcesReadHooksEnabled=${executionPlan.resourcesReadHooksEnabled}"))
        assertTrue(event.contains("hookDomains=${executionPlan.hookDomains}"))
        assertTrue(event.contains("hookDomainSource=${executionPlan.hookDomainSource}"))
        assertTrue(event.contains("builtinDomains=${executionPlan.builtinDomains}"))
        assertTrue(event.contains("unknownCustomDomains=${executionPlan.unknownCustomDomains}"))
        assertTrue(!event.contains("registered=true"))

        RuntimeBridgeEvents.emitRegistrationReceipt(
            attempt,
            "modern",
            "handle_returned",
            "dpis.selected.plan",
            String::class.java.getDeclaredMethod("length"),
        )
        val receipt = bridgeLines.last()
        assertTrue(receipt.contains("stage=registration/receipt"))
        assertTrue(receipt.contains("attemptId=${attempt.attemptId}"))
        assertTrue(receipt.contains("registrationFlavor=modern"))
        assertTrue(receipt.contains("registrationOutcome=handle_returned"))
        assertTrue(receipt.contains("hookId=dpis.selected.plan"))
        assertTrue(receipt.contains("process=$PROCESS"))
        assertTrue(receipt.contains("installSource=modern-package-ready"))

        val oldSessionEventCount = bridgeLines.size
        RuntimeTransport.cancel { ShellResult(0, "") }
        RuntimeTransport.start(PACKAGE) { ShellResult(0, "") }
        RuntimeBridgeEvents.emitRegistrationReceipt(
            attempt,
            "modern",
            "handle_returned",
            "dpis.stale.attempt",
            String::class.java.getDeclaredMethod("length"),
        )
        assertTrue(bridgeLines.size == oldSessionEventCount)

        val retry = requireNotNull(
            RuntimeBridgeEvents.emitViewportInstallIntent(
                PACKAGE,
                OWNER_USER_ID,
                PROCESS,
                "modern-retry",
                packagePlan,
                executionPlan,
                ViewportInstallIntent.modern(executionPlan, PACKAGE),
            ),
        )
        assertTrue(retry.attemptId != attempt.attemptId)
        assertTrue(retry.correlationId != attempt.correlationId)
        assertTrue(bridgeLines.last().contains("installSource=modern-retry"))

        assertTrue(
            RuntimeBridgeEvents.emitViewportInstallIntent(
                PACKAGE,
                OWNER_USER_ID,
                "system_server",
                "invalid-system-process",
                packagePlan,
                executionPlan,
                ViewportInstallIntent.modern(executionPlan, PACKAGE),
            ) == null,
        )
        assertTrue(
            RuntimeBridgeEvents.emitViewportInstallIntent(
                "com.example.other",
                OWNER_USER_ID,
                PROCESS,
                "mismatched-process",
                packagePlan,
                executionPlan,
                ViewportInstallIntent.modern(executionPlan, PACKAGE),
            ) == null,
        )
        assertTrue(bridgeLines.size == oldSessionEventCount + 1)
    }

    @Test
    fun flutterSupplementLifecycleAttemptsHaveDistinctNonPlanIdentityAndCaptureFields() {
        val bridgeLines = mutableListOf<String>()
        RuntimeTransport.start(PACKAGE) { ShellResult(0, "") }
        RuntimeBridgeEvents.setBridgeSink(bridgeLines::add)

        val packageReady = requireNotNull(
            RuntimeBridgeEvents.emitFlutterSupplementAttempt(
                PACKAGE, OWNER_USER_ID, PROCESS, "package-ready",
            ),
        )
        val hotReload = requireNotNull(
            RuntimeBridgeEvents.emitFlutterSupplementAttempt(
                PACKAGE, OWNER_USER_ID, PROCESS, "hot-reload-replay",
            ),
        )

        assertTrue(packageReady.attemptId != hotReload.attemptId)
        assertTrue(packageReady.attemptId != "execution_plan")
        assertTrue(packageReady.route == "flutter_package_ready_supplement")
        assertTrue(packageReady.ownerUserId == OWNER_USER_ID)
        assertTrue(packageReady.processName == PROCESS)
        assertTrue(packageReady.correlationId == hotReload.correlationId)
        assertTrue(bridgeLines[0].contains("stage=supplement/invocation-began"))
        assertTrue(bridgeLines[0].contains("route=flutter_package_ready_supplement"))
        assertTrue(bridgeLines[0].contains("source=target-process-flutter-supplement"))
        assertTrue(bridgeLines[0].contains("installSource=package-ready"))
        assertTrue(bridgeLines[1].contains("installSource=hot-reload-replay"))
        assertTrue(bridgeLines.all { it.contains("ownerUserId=$OWNER_USER_ID") })
        assertTrue(bridgeLines.all { it.contains("process=$PROCESS") && it.contains("package=$PACKAGE") })
    }

    @Test
    fun typefaceSupplementLifecycleAttemptsHaveDistinctNonPlanIdentityAndCaptureFields() {
        val bridgeLines = mutableListOf<String>()
        RuntimeTransport.start(PACKAGE) { ShellResult(0, "") }
        RuntimeBridgeEvents.setBridgeSink(bridgeLines::add)

        val packageReady = requireNotNull(
            RuntimeBridgeEvents.emitTypefaceSupplementAttempt(
                PACKAGE, OWNER_USER_ID, PROCESS, "package-ready",
            ),
        )
        val hotReload = requireNotNull(
            RuntimeBridgeEvents.emitTypefaceSupplementAttempt(
                PACKAGE, OWNER_USER_ID, PROCESS, "hot-reload-replay",
            ),
        )

        assertTrue(packageReady.attemptId != hotReload.attemptId)
        assertTrue(packageReady.attemptId != "execution_plan")
        assertTrue(packageReady.route == "typeface_package_ready_supplement")
        assertTrue(packageReady.ownerUserId == OWNER_USER_ID)
        assertTrue(packageReady.processName == PROCESS)
        assertTrue(packageReady.correlationId == hotReload.correlationId)
        assertTrue(bridgeLines[0].contains("stage=supplement/invocation-began"))
        assertTrue(bridgeLines[0].contains("route=typeface_package_ready_supplement"))
        assertTrue(bridgeLines[0].contains("source=target-process-typeface-supplement"))
        assertTrue(bridgeLines[0].contains("installSource=package-ready"))
        assertTrue(bridgeLines[1].contains("installSource=hot-reload-replay"))
        assertTrue(bridgeLines.all { it.contains("ownerUserId=$OWNER_USER_ID") })
        assertTrue(bridgeLines.all { it.contains("process=$PROCESS") && it.contains("package=$PACKAGE") })
    }

    @Test
    fun typefaceSupplementAttemptRemainsCaptureAndTargetProcessGated() {
        val bridgeLines = mutableListOf<String>()
        RuntimeBridgeEvents.setBridgeSink(bridgeLines::add)
        assertTrue(
            RuntimeBridgeEvents.emitTypefaceSupplementAttempt(
                PACKAGE, OWNER_USER_ID, PROCESS, "package-ready",
            ) == null,
        )

        RuntimeTransport.start(PACKAGE) { ShellResult(0, "") }
        assertTrue(
            RuntimeBridgeEvents.emitTypefaceSupplementAttempt(
                PACKAGE, OWNER_USER_ID, "system_server", "package-ready",
            ) == null,
        )
        assertTrue(bridgeLines.isEmpty())
    }
    @Test
    fun qqManagerMetricsSupplementAttemptsPreserveLifecycleIdentityAndCapture() {
        val bridgeLines = mutableListOf<String>()
        val packageName = "com.tencent.mobileqq"
        val processName = "$packageName:msf"
        RuntimeTransport.start(packageName) { ShellResult(0, "") }
        RuntimeBridgeEvents.setBridgeSink(bridgeLines::add)

        val packageReady = requireNotNull(
            RuntimeBridgeEvents.emitQqManagerMetricsSupplementAttempt(
                packageName,
                OWNER_USER_ID,
                processName,
                "package-ready",
            ),
        )
        val hotReload = requireNotNull(
            RuntimeBridgeEvents.emitQqManagerMetricsSupplementAttempt(
                packageName,
                OWNER_USER_ID,
                processName,
                "hot-reload-replay",
            ),
        )

        assertTrue(packageReady.attemptId != hotReload.attemptId)
        assertTrue(packageReady.attemptId != "execution_plan")
        assertTrue(packageReady.route == "qq_manager_metrics_supplement")
        assertTrue(packageReady.ownerUserId == OWNER_USER_ID)
        assertTrue(packageReady.processName == processName)
        assertTrue(packageReady.correlationId == hotReload.correlationId)
        assertTrue(bridgeLines.size == 2)
        assertTrue(bridgeLines.all {
            it.contains("source=target-process-qq-manager-metrics-supplement") &&
                    it.contains("ownerUserId=$OWNER_USER_ID") &&
                    it.contains("process=$processName") &&
                    it.contains("package=$packageName")
        })
        assertTrue(bridgeLines[0].contains("stage=supplement/invocation-began"))
        assertTrue(bridgeLines[0].contains("installSource=package-ready"))
        assertTrue(bridgeLines[1].contains("installSource=hot-reload-replay"))
        assertTrue(bridgeLines.all { it.contains("correlationId=${packageReady.correlationId}") })
    }

    @Test
    fun qqManagerMetricsSupplementAttemptsRemainCaptureAndTargetProcessGated() {
        val bridgeLines = mutableListOf<String>()
        RuntimeBridgeEvents.setBridgeSink(bridgeLines::add)

        assertTrue(
            RuntimeBridgeEvents.emitQqManagerMetricsSupplementAttempt(
                "com.tencent.mobileqq",
                OWNER_USER_ID,
                "com.tencent.mobileqq:msf",
                "package-ready",
            ) == null,
        )
        RuntimeTransport.start("com.tencent.mobileqq") { ShellResult(0, "") }
        assertTrue(
            RuntimeBridgeEvents.emitQqManagerMetricsSupplementAttempt(
                "com.tencent.mobileqq",
                OWNER_USER_ID,
                "system_server",
                "package-ready",
            ) == null,
        )
        assertTrue(bridgeLines.isEmpty())
    }


    private fun selectedPlan(): Pair<ModulePackagePlan, HookExecutionPlan> {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetDpisEnabled(PACKAGE, true)
            setTargetViewportSpec(PACKAGE, ViewportTargetSpec.relativeScale(110_000))
            setTargetViewportApplyMode(PACKAGE, ViewportApplyMode.AUTO)
            setTargetFontScalePercent(PACKAGE, 120)
            setTargetFontApplyMode(PACKAGE, FontApplyMode.FIELD_REWRITE)
            setSystemServerHooksEnabled(true)
        }
        val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), PACKAGE)
        val executionPlan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
                policy = HookRuntimePolicy.fromStore(store),
                packageName = PACKAGE,
                viewportConfigured = packagePlan.viewportConfigured,
                viewportMode = packagePlan.targetViewportMode,
                fontScaleActive = packagePlan.fontScaleActive,
                fontMode = packagePlan.targetFontMode,
                flutterSettingsFontEnabled = packagePlan.flutterSettingsFontEnabled,
                hyperOsNativeFlutterEnabled = packagePlan.hyperOsNativeFlutterFontEnabled,
                hookDomainOverride = packagePlan.hookDomainOverride,
                debugOverride = null,
            ),
        )
        return packagePlan to executionPlan
    }

    private companion object {
        const val PACKAGE = "com.example.selected.plan"
        const val PROCESS = "$PACKAGE:worker"
        const val OWNER_USER_ID = 10
    }
}
