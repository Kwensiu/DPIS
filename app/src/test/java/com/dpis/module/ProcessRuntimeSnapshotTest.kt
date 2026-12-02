package com.dpis.module

import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.HookDomainOverride
import com.dpis.module.hooks.HookExecutionPlanner
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessRuntimeSnapshotTest {
    @After
    fun tearDown() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @Test
    fun systemViewportAndFontKeepIndependentOwners() {
        val plan = HookExecutionPlanner.buildPlan(
            HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            "com.example.app",
            true,
            ViewportApplyMode.SYSTEM,
            true,
            FontApplyMode.SYSTEM_EMULATION,
            false,
            false,
            HookDomainOverride.automatic(),
            com.dpis.module.runtime.font.DebugFontOverride.none(),
        )

        val snapshot = ProcessRuntimeSnapshotRegistry.install(
            "com.example.app",
            ViewportTargetSpec.relativeScale(80000),
            110,
            plan,
            systemViewportOwned = true,
        )!!

        assertEquals(RuntimeOwner.SYSTEM_SERVER, snapshot.viewport.owner)
        assertFalse(snapshot.viewport.fallbackAllowed)
        assertEquals(RuntimeOwner.SYSTEM_SERVER, snapshot.font.configurationOwner)
        assertEquals(RuntimeOwner.APP_PROCESS, snapshot.font.metricsOwner)
        assertEquals(1.1f, snapshot.font.targetFactor, 0.0001f)
    }

    @Test
    fun compatViewportOwnsResultInAppProcess() {
        val plan = HookExecutionPlanner.buildPlan(
            HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            "com.example.app",
            true,
            ViewportApplyMode.COMPAT,
            true,
            FontApplyMode.FIELD_REWRITE,
            false,
            false,
            HookDomainOverride.automatic(),
            com.dpis.module.runtime.font.DebugFontOverride.none(),
        )

        val snapshot = ProcessRuntimeSnapshotRegistry.install(
            "com.example.app",
            ViewportTargetSpec.relativeScale(80000),
            110,
            plan,
            systemViewportOwned = false,
        )!!

        assertEquals(RuntimeOwner.APP_PROCESS, snapshot.viewport.owner)
        assertFalse(snapshot.viewport.fallbackAllowed)
        assertEquals(RuntimeOwner.APP_PROCESS, snapshot.font.configurationOwner)
        assertEquals(RuntimeOwner.APP_PROCESS, snapshot.font.metricsOwner)
    }

    @Test
    fun unresolvedExplicitSystemViewportKeepsFallbackClosedWithoutClaimingOwnership() {
        val plan = HookExecutionPlanner.buildPlan(
            HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            "com.example.app",
            true,
            ViewportApplyMode.SYSTEM,
            false,
            FontApplyMode.OFF,
            false,
            false,
            HookDomainOverride.automatic(),
            com.dpis.module.runtime.font.DebugFontOverride.none(),
        )

        val snapshot = ProcessRuntimeSnapshotRegistry.install(
            "com.example.app",
            ViewportTargetSpec.relativeScale(80000),
            null,
            plan,
            systemViewportOwned = false,
        )!!

        assertEquals(RuntimeOwner.UNRESOLVED, snapshot.viewport.owner)
        assertFalse(snapshot.viewport.fallbackAllowed)
        assertFalse(snapshot.viewport.autoFallbackAllowed)
        assertEquals(RuntimeOwner.NONE, snapshot.font.configurationOwner)
    }

    @Test
    fun autoSystemRouteRetainsCompatFallbackWithoutClaimingSystemOwnership() {
        val plan = HookExecutionPlanner.buildPlan(
            HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            "com.example.auto-route",
            true,
            ViewportApplyMode.AUTO,
            false,
            FontApplyMode.OFF,
            false,
            false,
            HookDomainOverride.automatic(),
            com.dpis.module.runtime.font.DebugFontOverride.none(),
        )
        val snapshot = ProcessRuntimeSnapshotRegistry.install(
            "com.example.auto-route",
            ViewportTargetSpec.relativeScale(80000),
            null,
            plan,
            systemViewportOwned = false,
        )!!

        assertEquals(RuntimeOwner.UNRESOLVED, snapshot.viewport.owner)
        assertTrue(snapshot.viewport.autoFallbackAllowed)
        assertTrue(snapshot.viewport.appProcessProjectionCandidate)
        assertEquals(ViewportApplyMode.AUTO, snapshot.viewport.requestedMode)
        assertTrue(
            ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
                "com.example.auto-route",
                fallback = true,
            )
        )
    }

    @Test
    fun explicitSystemRouteRemainsClosedWhenOwnershipIsUnresolved() {
        val decision = com.dpis.module.viewport.policy.ViewportProjectionDecision.resolve(
            RuntimeOwner.UNRESOLVED,
            com.dpis.module.viewport.ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
        assertFalse(decision.allowsAppProcessResourceProjection)
    }

    @Test
    fun markerProbeEligibilityFollowsThePublishedViewportMode() {
        val target = ViewportTargetSpec.relativeScale(119000)
        val systemRoute = ProcessRuntimeSnapshotRegistry.installLegacy(
            "com.example.system-route", target, ViewportApplyMode.SYSTEM, null,
            FontApplyMode.OFF, true, true,
        )!!.viewport
        val compatRoute = ProcessRuntimeSnapshotRegistry.installLegacy(
            "com.example.compat-route", target, ViewportApplyMode.COMPAT, null,
            FontApplyMode.OFF, true, true,
        )!!.viewport
        val unresolvedPlan = HookExecutionPlanner.buildPlan(
            HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            "com.example.unresolved-route",
            true,
            ViewportApplyMode.SYSTEM,
            false,
            FontApplyMode.OFF,
            false,
            false,
            HookDomainOverride.automatic(),
            com.dpis.module.runtime.font.DebugFontOverride.none(),
        )
        val unresolvedSystemRoute = ProcessRuntimeSnapshotRegistry.install(
            "com.example.unresolved-route",
            target,
            null,
            unresolvedPlan,
            systemViewportOwned = false,
        )!!.viewport

        assertTrue(systemRoute.mayProbeSystemServerOwnership)
        assertFalse(compatRoute.mayProbeSystemServerOwnership)
        assertTrue(unresolvedSystemRoute.mayProbeSystemServerOwnership)
    }

    @Test
    fun unresolvedExplicitSystemViewportDeniesConfigurationFallbackButDoesNotOwnViewport() {
        val plan = HookExecutionPlanner.buildPlan(
            HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            "com.example.app",
            true,
            ViewportApplyMode.SYSTEM,
            false,
            FontApplyMode.OFF,
            false,
            false,
            HookDomainOverride.automatic(),
            com.dpis.module.runtime.font.DebugFontOverride.none(),
        )
        ProcessRuntimeSnapshotRegistry.install(
            "com.example.app",
            ViewportTargetSpec.relativeScale(80000),
            null,
            plan,
            systemViewportOwned = false,
        )

        assertFalse(
            ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
            "com.example.app",
            fallback = true,
        ))
        assertFalse(
            ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
                "com.example.other",
                fallback = false,
            )
        )
        assertEquals(
            RuntimeOwner.UNRESOLVED,
            ProcessRuntimeSnapshotRegistry.forPackage("com.example.app")!!.viewport.owner,
        )
        assertNull(ProcessRuntimeSnapshotRegistry.forPackage("com.example.other"))
    }

    @Test
    fun systemOwnedDisplayAllowsOnlyWindowLocalConfigurationProjection() {
        val plan = HookExecutionPlanner.buildPlan(
            HookRuntimePolicy.fromEffectiveSystemHookState(null, true),
            "com.example.app",
            true,
            ViewportApplyMode.SYSTEM,
            true,
            FontApplyMode.OFF,
            false,
            false,
            HookDomainOverride.automatic(),
            com.dpis.module.runtime.font.DebugFontOverride.none(),
        )
        ProcessRuntimeSnapshotRegistry.install(
            "com.example.app",
            ViewportTargetSpec.relativeScale(80000),
            null,
            plan,
            systemViewportOwned = true,
        )

        assertTrue(ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
            "com.example.app",
            fallback = false,
            windowScoped = true,
        ))
        assertFalse(ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
            "com.example.app",
            fallback = true,
            windowScoped = false,
        ))
    }

    @Test
    fun replacingPackageSnapshotAdvancesGeneration() {
        val first = ProcessRuntimeSnapshotRegistry.installFontOnly(
            "com.example.app",
            110,
            FontApplyMode.SYSTEM_EMULATION,
        )!!
        val second = ProcessRuntimeSnapshotRegistry.installFontOnly(
            "com.example.app",
            120,
            FontApplyMode.SYSTEM_EMULATION,
        )!!

        assertNotEquals(first.generation, second.generation)
        assertEquals(1.2f, ProcessRuntimeSnapshotRegistry.forPackage(
            "com.example.app",
        )!!.font.targetFactor, 0.0001f)
    }
}
