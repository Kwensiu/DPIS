package io.github.kwensiu.dpis.hooks

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.ConfigSnapshotLoader
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.ModulePackagePlan
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeInstallPlannerTest {
    @Test
    fun appliesConfiguredPackageOnlyForItsOwnerUser() {
        val unconfiguredStore = DpisConfigStore(FakePrefs())
        val packageName = "com.example.app"
        val unconfiguredPlan = packagePlan(unconfiguredStore, packageName)
        val unconfigured = appPlan(unconfiguredStore, unconfiguredPlan, packageName, "com.example.app")
        val ownerStore = DpisConfigStore(FakePrefs(), 10).apply {
            setTargetFontScalePercent(packageName, 120)
        }
        val snapshot = ConfigSnapshotLoader.fromStore(ownerStore)
        val configuredPlan = ModulePackagePlan.resolve(snapshot, packageName)
        val plan = RuntimeInstallPlanner.appProcessPlan(
            snapshot, configuredPlan, 10, "com.example.app:worker", buildPlan(configuredPlan, HookRuntimePolicy.fromStore(ownerStore)).viewportEnabled,
        )
        val wrongOwner = RuntimeInstallPlanner.appProcessPlan(
            snapshot, configuredPlan, 0, "com.example.app:worker", buildPlan(configuredPlan, HookRuntimePolicy.fromStore(ownerStore)).viewportEnabled,
        )

        assertEquals(RuntimeInstallPlanner.SkipReason.UNCONFIGURED, unconfigured.skipReason)
        assertEquals(null, plan.skipReason)
        assertEquals(packageName, plan.packagePlan.packageName)
        assertEquals(120, plan.packagePlan.targetFontScalePercent)
        assertFalse(plan.secondaryViewportSuppressed)
        assertEquals(RuntimeInstallPlanner.SkipReason.UNCONFIGURED, wrongOwner.skipReason)
    }

    @Test
    fun rejectsDisabledTargetBeforeSecondaryRouteDecision() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent("com.example.app", 120)
            setTargetDpisEnabled("com.example.app", false)
        }
        val packagePlan = packagePlan(store, "com.example.app")
        val plan = appPlan(store, packagePlan, "com.example.app", "com.example.app:worker")

        assertEquals(RuntimeInstallPlanner.SkipReason.DPIS_DISABLED, plan.skipReason)
        assertFalse(plan.secondaryViewportSuppressed)
    }

    @Test
    fun onlySuppressesViewportForNamedSecondaryProcessesWithEffectiveRoute() {
        val store = viewportStore()
        val packagePlan = packagePlan(store, "com.example.app")
        val snapshot = ConfigSnapshotLoader.fromStore(store)
        val effectiveViewportEnabled = buildPlan(packagePlan, HookRuntimePolicy.fromStore(store)).viewportEnabled
        val primary = RuntimeInstallPlanner.appProcessPlan(
            snapshot, packagePlan, 0, "com.example.app", effectiveViewportEnabled,
        )
        val packageProcess = RuntimeInstallPlanner.appProcessPlan(
            snapshot, packagePlan, 0, "com.example.app:worker", effectiveViewportEnabled,
        )
        val ineffectiveRoute = RuntimeInstallPlanner.appProcessPlan(
            snapshot, packagePlan, 0, "com.example.app.worker", false,
        )

        assertFalse(primary.secondaryViewportSuppressed)
        assertFalse(packageProcess.secondaryViewportSuppressed)
        assertFalse(ineffectiveRoute.secondaryViewportSuppressed)
        assertEquals(null, ineffectiveRoute.suppressedViewportMode)

        listOf(null, "", " \t").forEach { processName ->
            val plan = RuntimeInstallPlanner.appProcessPlan(
                snapshot, packagePlan, 0, processName, effectiveViewportEnabled,
            )
            assertFalse(plan.secondaryViewportSuppressed)
            assertEquals(null, plan.suppressedViewportMode)
        }
        listOf(null, "", " \t").forEach { packageName ->
            val plan = RuntimeInstallPlanner.appProcessPlan(
                snapshot,
                ModulePackagePlan.resolve(snapshot, packageName),
                0,
                "com.example.app.worker",
                effectiveViewportEnabled,
            )
            assertFalse(plan.secondaryViewportSuppressed)
            assertEquals(RuntimeInstallPlanner.SkipReason.UNCONFIGURED, plan.skipReason)
        }
    }

    @Test
    fun secondaryProcessKeepsFontRouteAfterEffectiveViewportSuppression() {
        val store = viewportStore().apply {
            setTargetFontScalePercent("com.example.app", 120)
            setTargetFontApplyMode("com.example.app", FontApplyMode.FIELD_REWRITE)
        }
        val packagePlan = packagePlan(store, "com.example.app")
        val snapshot = ConfigSnapshotLoader.fromStore(store)
        val plan = RuntimeInstallPlanner.appProcessPlan(
            snapshot, packagePlan, 0, "com.example.app.worker", buildPlan(packagePlan, HookRuntimePolicy.fromStore(store)).viewportEnabled,
        )
        val finalExecutionPlan = buildPlan(plan.packagePlan, HookRuntimePolicy.fromStore(store))

        assertEquals(null, plan.skipReason)
        assertTrue(plan.secondaryViewportSuppressed)
        assertEquals(packagePlan.targetViewportMode, plan.suppressedViewportMode)
        assertFalse(finalExecutionPlan.viewportEnabled)
        assertTrue(finalExecutionPlan.resolvedFontMode != "off")
    }

    @Test
    fun modernRejectsViewportOnlySecondaryProcessAfterSuppression() {
        val store = viewportStore()
        val packagePlan = packagePlan(store, "com.example.app")
        val plan = appPlan(store, packagePlan, "com.example.app", "com.example.app.worker")
        val executionPlan = buildPlan(plan.packagePlan, HookRuntimePolicy.fromStore(store))

        assertEquals(null, plan.skipReason)
        assertTrue(plan.secondaryViewportSuppressed)
        assertFalse(plan.packagePlan.shouldInstallHooks(executionPlan))
    }

    @Test
    fun legacyKeepsSystemEmulationEligibilityAfterEffectiveModeTurnsOffInSecondaryProcess() {
        val store = viewportStore().apply {
            setTargetFontScalePercent("com.example.app", 120)
            setTargetFontApplyMode("com.example.app", FontApplyMode.SYSTEM_EMULATION)
            setSystemServerHooksEnabled(false)
        }
        val packagePlan = packagePlan(store, "com.example.app")
        val plan = appPlan(store, packagePlan, "com.example.app", "com.example.app.worker")
        val executionPlan = buildPlan(plan.packagePlan, HookRuntimePolicy.fromStore(store))

        assertEquals(null, plan.skipReason)
        assertTrue(plan.secondaryViewportSuppressed)
        assertEquals("off", executionPlan.resolvedFontMode)
        assertTrue(plan.packagePlan.shouldInstallLegacyHooks(executionPlan))
    }


    @Test
    fun retainsLegacyFieldRewriteEligibilityWhenModernSafeRouteIsRejected() {
        val store = viewportStore().apply {
            setTargetFontScalePercent("com.example.app", 120)
            setTargetFontApplyMode("com.example.app", FontApplyMode.FIELD_REWRITE)
        }
        val packagePlan = packagePlan(store, "com.example.app")
        val plan = appPlan(store, packagePlan, "com.example.app", "com.example.app.worker")
        val executionPlan = buildPlan(plan.packagePlan, HookRuntimePolicy.fromStore(store))

        assertTrue(plan.secondaryViewportSuppressed)
        assertTrue(plan.packagePlanBeforeSecondarySuppression.shouldInstallLegacyHooks(
            packagePlanBeforePlan(plan, store),
        ))
        assertTrue(plan.packagePlan.shouldInstallLegacyHooks(executionPlan))
    }

    @Test
    fun secondarySuppressionUsesEffectiveViewportDecisionNotStoredDesiredPolicy() {
        val store = viewportStore().apply { setSystemServerHooksEnabled(false) }
        val packagePlan = packagePlan(store, "com.example.app")
        val effectivePolicy = HookRuntimePolicy.fromStore(DpisConfigStore(FakePrefs()).apply {
            setSystemServerHooksEnabled(true)
        })
        val effectivePlan = buildPlan(packagePlan, effectivePolicy, DebugFontOverride.none())
        val plan = RuntimeInstallPlanner.appProcessPlan(
            ConfigSnapshotLoader.fromStore(store),
            packagePlan,
            0,
            "com.example.app.worker",
            effectivePlan.viewportEnabled,
        )

        assertTrue(plan.secondaryViewportSuppressed)
        assertEquals(ViewportApplyMode.OFF, plan.packagePlan.targetViewportMode)
    }

    private fun appPlan(
        store: DpisConfigStore,
        packagePlan: ModulePackagePlan,
        packageName: String,
        processName: String,
    ) = RuntimeInstallPlanner.appProcessPlan(
        ConfigSnapshotLoader.fromStore(store),
        packagePlan,
        store.packageConfigOwnerUserId(),
        processName,
        buildPlan(packagePlan, HookRuntimePolicy.fromStore(store)).viewportEnabled,
    )

    private fun packagePlan(store: DpisConfigStore, packageName: String) =
        ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
    private fun buildPlan(
        packagePlan: ModulePackagePlan,
        policy: HookRuntimePolicy,
        debugOverride: DebugFontOverride? = null,
    ): HookExecutionPlan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = policy,
            packageName = packagePlan.packageName,
            viewportConfigured = packagePlan.viewportConfigured,
            viewportMode = packagePlan.targetViewportMode,
            fontScaleActive = packagePlan.fontScaleActive,
            fontMode = packagePlan.targetFontMode,
            flutterSettingsFontEnabled = packagePlan.flutterSettingsFontEnabled,
            hyperOsNativeFlutterEnabled = packagePlan.hyperOsNativeFlutterFontEnabled,
            hookDomainOverride = packagePlan.hookDomainOverride,
            debugOverride = debugOverride,
        ))

    private fun packagePlanBeforePlan(plan: RuntimeInstallPlanner.AppProcessInstallPlan, store: DpisConfigStore) =
        buildPlan(plan.packagePlanBeforeSecondarySuppression, HookRuntimePolicy.fromStore(store))

    private fun viewportStore() = DpisConfigStore(FakePrefs()).apply {
        setTargetViewportSpec("com.example.app", ViewportTargetSpec.relativeScale(150000))
        setTargetViewportApplyMode("com.example.app", ViewportApplyMode.COMPAT)
    }
}
