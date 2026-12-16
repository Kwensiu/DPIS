package io.github.kwensiu.dpis.config
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.DebugFontOverride
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackagePlanTest {
    @Test
    fun explicitDefaultFontSizeInstallsInBothFlavorsOnlyWithAnEnabledMode() {
        val packageName = "com.example.app"
        val prefs = FakePrefs()
        val store =
            DpisConfigStore(prefs).apply {
                setTargetFontScalePercent(packageName, DEFAULT_FONT_SCALE_PERCENT)
                setSystemServerHooksEnabled(true)
            }
        val policy = HookRuntimePolicy.fromStore(store)
        val legacyImplicitMode = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
        assertEquals(FontApplyMode.SYSTEM_EMULATION, buildPlan(legacyImplicitMode, policy).resolvedFontMode)

        for (mode in listOf(FontApplyMode.FIELD_REWRITE, FontApplyMode.SYSTEM_EMULATION, FontApplyMode.OFF)) {
            // The mode setter removes OFF, which otherwise implies the legacy font mode.
            prefs.edit().putString("package_config.$packageName.font.mode", mode).commit()
            val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
            val executionPlan = buildPlan(packagePlan, HookRuntimePolicy.fromStore(store))
            val enabled = mode != FontApplyMode.OFF

            assertEquals(mode, executionPlan.resolvedFontMode)
            assertEquals("Modern $mode", enabled, packagePlan.shouldInstallHooks(executionPlan))
            assertEquals("Legacy $mode", enabled, packagePlan.shouldInstallLegacyHooks(executionPlan))
        }
    }

    @Test
    fun effectiveRuntimePolicyOwnsViewportAndFontDecisionsDespiteStoredPolicyMismatch() {
        val packageName = "com.example.app"
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetDpisEnabled(packageName, true)
            setTargetViewportWidthDp(packageName, 411)
            setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
            setTargetFontScalePercent(packageName, 120)
            setTargetFontApplyMode(packageName, FontApplyMode.SYSTEM_EMULATION)
            setSystemServerHooksEnabled(false)
        }
        val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
        val effectivePolicy = HookRuntimePolicy.fromStore(DpisConfigStore(FakePrefs()).apply {
            setSystemServerHooksEnabled(true)
        })
        val executionPlan = buildPlan(packagePlan, effectivePolicy)
        assertEquals("system_emulation", executionPlan.resolvedFontMode)
        assertTrue(packagePlan.viewportConfigured)
        assertTrue(packagePlan.fontScaleActive)
        assertTrue(executionPlan.viewportEnabled)
        assertEquals(ViewportApplyMode.SYSTEM, executionPlan.resolvedViewportMode)
        assertEquals("system_emulation", executionPlan.resolvedFontMode)
        assertTrue(packagePlan.shouldInstallHooks(executionPlan))

        val storedEffectivePlan = buildPlan(packagePlan, HookRuntimePolicy.fromStore(store))
        assertFalse(storedEffectivePlan.viewportEnabled)
        assertEquals(io.github.kwensiu.dpis.hooks.FontMode.OFF.name.lowercase(), storedEffectivePlan.resolvedFontMode)
    }

    @Test
    fun disabledTargetWinsOverEffectiveRoutes() {
        val packageName = "com.example.app"
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetViewportWidthDp(packageName, 411)
            setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            setTargetTypefaceId(packageName, "font_abcd1234")
            setTargetDpisEnabled(packageName, false)
        }
        val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
        val executionPlan = buildPlan(packagePlan, HookRuntimePolicy.fromStore(store))

        assertTrue(executionPlan.viewportEnabled)
        assertFalse(packagePlan.shouldInstallHooks(executionPlan))
        assertFalse(packagePlan.shouldInstallLegacyHooks(executionPlan))
    }

    @Test
    fun legacyKeepsFieldRewriteOnlyEligibilityWhenSharedFontModeIsOff() {
        val packageName = "com.example.app"
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent(packageName, 120)
            setTargetFontApplyMode(packageName, FontApplyMode.FIELD_REWRITE)
            setSystemServerHooksEnabled(false)
        }
        val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
        val executionPlan = buildPlan(packagePlan, HookRuntimePolicy.fromStore(store))

        assertEquals(io.github.kwensiu.dpis.hooks.FontMode.FIELD_REWRITE.name.lowercase(), executionPlan.resolvedFontMode)
        assertTrue(packagePlan.shouldInstallHooks(executionPlan))
        assertTrue(packagePlan.shouldInstallLegacyHooks(executionPlan))
    }

    @Test
    fun typefaceConfigurationRemainsAnIndependentEligibleRoute() {
        val packageName = "com.example.app"
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetTypefaceId(packageName, "font_abcd1234")
        }
        val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
        val executionPlan = buildPlan(packagePlan, HookRuntimePolicy.fromStore(store))

        assertTrue(packagePlan.typefaceActive)
        assertTrue(packagePlan.shouldInstallHooks(executionPlan))
        assertTrue(packagePlan.shouldInstallLegacyHooks(executionPlan))
    }

    @Test
    fun debugFontOverridesRemainInEffectiveHookPlan() {
        val packageName = "com.example.app"
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent(packageName, 120)
            setTargetFontApplyMode(packageName, FontApplyMode.FIELD_REWRITE)
        }
        val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
        val executionPlan = buildPlan(
            packagePlan,
            HookRuntimePolicy.fromStore(store),
            DebugFontOverride.of(false, false, true),
        )

        assertTrue(executionPlan.debugDisableTextViewAbsoluteRewrite)
        assertTrue(executionPlan.textViewHooksEnabled)
        assertFalse(executionPlan.fontDomainPlan.textViewAbsoluteRewriteEnabled)
    }

    @Test
    fun nullAndUnconfiguredSnapshotsRemainInactive() {
        assertFalse(ModulePackagePlan.resolve(null, "com.example.app").targetDpisEnabled)
        val store = DpisConfigStore(FakePrefs())
        val empty = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), "com.example.app")
        val executionPlan = buildPlan(empty, HookRuntimePolicy.fromStore(store))
        assertFalse(empty.shouldInstallHooks(executionPlan))
    }

    @Test
    fun viewportTargetSpecRemainsAvailableToTheEffectivePlan() {
        val packageName = "com.example.app"
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(150000))
            setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
        }
        val packagePlan = ModulePackagePlan.resolve(ConfigSnapshotLoader.fromStore(store), packageName)
        val executionPlan = buildPlan(packagePlan, HookRuntimePolicy.fromStore(store))

        assertTrue(packagePlan.targetViewportSpec.isEnabled())
        assertTrue(executionPlan.viewportEnabled)
    }

    private companion object {
        const val DEFAULT_FONT_SCALE_PERCENT = 100
    }

    private fun buildPlan(
        packagePlan: ModulePackagePlan,
        policy: HookRuntimePolicy,
        debugOverride: DebugFontOverride? = null,
    ) = HookExecutionPlanner.buildPlan(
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
}
