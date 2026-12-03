package com.dpis.module.runtime.planning

import com.dpis.module.FakePrefs
import com.dpis.module.config.ConfigSnapshotLoader
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeInstallPlannerTest {
    @Test
    fun appliesConfiguredPackageOnlyForItsOwnerUser() {
        val unconfigured = RuntimeInstallPlanner.appProcessPlan(
            ConfigSnapshotLoader.fromStore(DpisConfigStore(FakePrefs())),
            "com.example.app",
            0,
            "com.example.app",
        )
        val ownerStore = DpisConfigStore(FakePrefs(), 10).apply {
            setTargetFontScalePercent("com.example.app", 120)
        }
        val snapshot = ConfigSnapshotLoader.fromStore(ownerStore)
        val plan = RuntimeInstallPlanner.appProcessPlan(
            snapshot,
            "com.example.app",
            ownerStore.packageConfigOwnerUserId(),
            "com.example.app:worker",
        )
        val wrongOwner = RuntimeInstallPlanner.appProcessPlan(
            snapshot,
            "com.example.app",
            0,
            "com.example.app:worker",
        )

        assertEquals(RuntimeInstallPlanner.SkipReason.UNCONFIGURED, unconfigured.skipReason)
        assertEquals(null, plan.skipReason)
        assertEquals("com.example.app", plan.packagePlan.packageName)
        assertEquals(120, plan.packagePlan.targetFontScalePercent)
        assertTrue(plan.packagePlan.shouldInstallHooks())
        assertFalse(plan.secondaryViewportSuppressed)
        assertEquals(RuntimeInstallPlanner.SkipReason.UNCONFIGURED, wrongOwner.skipReason)
    }

    @Test
    fun plannerLeavesFinalRouteEligibilityToModernAdapter() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontApplyMode("com.example.app", FontApplyMode.FIELD_REWRITE)
        }

        val plan = RuntimeInstallPlanner.appProcessPlan(
            ConfigSnapshotLoader.fromStore(store),
            "com.example.app",
            0,
            "com.example.app",
        )

        assertEquals(null, plan.skipReason)
        assertTrue(plan.packagePlan.targetDpisEnabled)
        assertFalse(plan.packagePlan.shouldInstallHooks())
    }


    @Test
    fun rejectsDisabledTargetBeforeSecondaryRouteDecision() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent("com.example.app", 120)
            setTargetDpisEnabled("com.example.app", false)
        }

        val plan = RuntimeInstallPlanner.appProcessPlan(
            ConfigSnapshotLoader.fromStore(store),
            "com.example.app",
            0,
            "com.example.app:worker",
        )

        assertEquals(RuntimeInstallPlanner.SkipReason.DPIS_DISABLED, plan.skipReason)
        assertFalse(plan.secondaryViewportSuppressed)
    }

    @Test
    fun keepsViewportRouteForPrimaryAndPackagePrefixedProcesses() {
        val snapshot = viewportSnapshot()

        val primary = RuntimeInstallPlanner.appProcessPlan(
            snapshot, "com.example.app", 0, "com.example.app",
        )
        val packageProcess = RuntimeInstallPlanner.appProcessPlan(
            snapshot, "com.example.app", 0, "com.example.app:worker",
        )

        assertFalse(primary.secondaryViewportSuppressed)
        assertFalse(packageProcess.secondaryViewportSuppressed)
    }

    @Test
    fun secondaryProcessKeepsFontRouteAfterViewportSuppression() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetViewportSpec("com.example.app", ViewportTargetSpec.relativeScale(150000))
            setTargetViewportApplyMode("com.example.app", ViewportApplyMode.COMPAT)
            setTargetFontScalePercent("com.example.app", 120)
            setTargetFontApplyMode("com.example.app", FontApplyMode.FIELD_REWRITE)
        }

        val plan = RuntimeInstallPlanner.appProcessPlan(
            ConfigSnapshotLoader.fromStore(store),
            "com.example.app",
            0,
            "com.example.app.worker",
        )

        assertEquals(null, plan.skipReason)
        assertTrue(plan.secondaryViewportSuppressed)
        assertFalse(plan.packagePlan.viewportEnabled)
        assertTrue(plan.packagePlan.hasSecondaryProcessSafeRoute())
    }

    @Test
    fun rejectsViewportOnlySecondaryProcessAfterSuppression() {
        val plan = RuntimeInstallPlanner.appProcessPlan(
            viewportSnapshot(),
            "com.example.app",
            0,
            "com.example.app.worker",
        )

        assertEquals(RuntimeInstallPlanner.SkipReason.NO_SAFE_SECONDARY_ROUTE, plan.skipReason)
        assertTrue(plan.secondaryViewportSuppressed)
        assertFalse(plan.packagePlan.shouldInstallHooks())
    }

    @Test
    fun retainsLegacyFieldRewriteEligibilityWhenSharedSafeRouteIsRejected() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetViewportSpec("com.example.app", ViewportTargetSpec.relativeScale(150000))
            setTargetViewportApplyMode("com.example.app", ViewportApplyMode.COMPAT)
            setTargetFontScalePercent("com.example.app", 120)
            setTargetFontApplyMode("com.example.app", FontApplyMode.FIELD_REWRITE)
        }

        val plan = RuntimeInstallPlanner.appProcessPlan(
            ConfigSnapshotLoader.fromStore(store),
            "com.example.app",
            0,
            "com.example.app.worker",
        )

        assertTrue(plan.secondaryViewportSuppressed)
        assertTrue(plan.packagePlanBeforeSecondarySuppression.shouldInstallLegacyHooks())
        assertTrue(plan.packagePlan.shouldInstallLegacyHooks())
    }

    private fun viewportSnapshot() = DpisConfigStore(FakePrefs()).apply {
        setTargetViewportSpec("com.example.app", ViewportTargetSpec.relativeScale(150000))
        setTargetViewportApplyMode("com.example.app", ViewportApplyMode.COMPAT)
    }.let(ConfigSnapshotLoader::fromStore)
}
