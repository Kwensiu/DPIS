package com.dpis.module.runtime.planning

import com.dpis.module.FakePrefs
import com.dpis.module.config.ConfigSnapshotLoader
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.ModulePackagePlan
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.HookExecutionPlan
import com.dpis.module.hooks.HookExecutionPlanner
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.runtime.font.DebugFontOverride
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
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
    fun keepsViewportRouteForPrimaryAndPackagePrefixedProcesses() {
        val store = viewportStore()
        val packagePlan = packagePlan(store, "com.example.app")
        val snapshot = ConfigSnapshotLoader.fromStore(store)
        val primary = RuntimeInstallPlanner.appProcessPlan(
            snapshot, packagePlan, 0, "com.example.app", buildPlan(packagePlan, HookRuntimePolicy.fromStore(store)).viewportEnabled,
        )
        val packageProcess = RuntimeInstallPlanner.appProcessPlan(
            snapshot, packagePlan, 0, "com.example.app:worker", buildPlan(packagePlan, HookRuntimePolicy.fromStore(store)).viewportEnabled,
        )

        assertFalse(primary.secondaryViewportSuppressed)
        assertFalse(packageProcess.secondaryViewportSuppressed)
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
