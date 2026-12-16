package io.github.kwensiu.dpis.hooks

import io.github.kwensiu.dpis.FakePrefs

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.fonts.hookdomain.Registry
import io.github.kwensiu.dpis.runtime.installation.HookPlanRunner
import io.github.kwensiu.dpis.runtime.installation.ViewportInstallIntent
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.policy.QqCompatReadRoutePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HookExecutionPlannerTest {
    @Test
    fun inactiveFontScaleDisablesFontRoutesEvenWithSupplementsRequested() {
        val plan = build(
            false,
            true,
            false,
            fontEnabled = false,
            fontMode = FontApplyMode.FIELD_REWRITE,
            flutterSettingsEnabled = true,
            hyperOsFlutterEnabled = true,
        )
        assertEquals(FontMode.OFF, plan.fontMode)
        assertFalse(plan.resourcesHooksEnabled)
        assertFalse(plan.activityThreadFontEnabled)
        assertFalse(plan.textViewHooksEnabled)
        assertFalse(plan.webViewTextZoomEnabled)
        assertFalse(plan.flutterSettingsEnabled)
        assertFalse(plan.hyperOsNativeFlutterEnabled)
    }

    @Test
    fun emulationEnablesSemanticRoutesAndSupplements() {
        val plan = build(
            false,
            true,
            false,
            fontEnabled = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION,
            flutterSettingsEnabled = true,
            hyperOsFlutterEnabled = true
        )
        assertEquals(FontMode.EMULATION, plan.fontMode)
        assertTrue(plan.resourcesHooksEnabled)
        assertTrue(plan.activityThreadFontEnabled)
        assertFalse(plan.textViewHooksEnabled)
        assertTrue(plan.webViewTextZoomEnabled)
        assertTrue(plan.flutterSettingsEnabled)
        assertTrue(plan.hyperOsNativeFlutterEnabled)
        assertTrue(plan.domainPlan.hasActivityThreadFont())
        assertTrue(plan.domainPlan.hasSystemServerFont())
        assertTrue(plan.domainPlan.hasFlutterSettings())
        assertTrue(plan.domainPlan.hasHyperOsNativeFlutter())
    }

    @Test
    fun fieldRewriteEnablesCoreTextViewDomainsAndDisablesActivityThreadRoute() {
        val plan =
            build(false, true, false, fontEnabled = true, fontMode = FontApplyMode.FIELD_REWRITE)
        assertEquals(FontMode.FIELD_REWRITE, plan.fontMode)
        assertFalse(plan.resourcesHooksEnabled)
        assertFalse(plan.activityThreadFontEnabled)
        assertTrue(plan.textViewHooksEnabled)
        assertTrue(plan.webViewTextZoomEnabled)
        assertFalse(plan.fontDomainPlan.resourcesFontEnabled)
        assertTrue(plan.fontDomainPlan.textViewSpRewriteEnabled)
        assertTrue(plan.fontDomainPlan.textViewAbsoluteRewriteEnabled)
        assertEquals(plan.domainPlan.enabledDomainsCsv(), plan.hookDomains)
        assertEquals(
            "textview_sp_rewrite,textview_absolute_rewrite,textview_current_px_fallback,paint_text_size_fallback,webview_text_zoom",
            plan.hookDomains,
        )
        assertEquals("field-rewrite-domain-plan", plan.fontDomainPlan.reason)
    }

    @Test
    fun fontSupplementsAreIndependentlyEnabled() {
        val flutterSettings = build(
            false,
            true,
            false,
            fontEnabled = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION,
            flutterSettingsEnabled = true,
        )
        val hyperOs = build(
            false,
            true,
            false,
            fontEnabled = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            hyperOsFlutterEnabled = true,
        )

        assertTrue(flutterSettings.flutterSettingsEnabled)
        assertFalse(flutterSettings.hyperOsNativeFlutterEnabled)
        assertFalse(hyperOs.flutterSettingsEnabled)
        assertTrue(hyperOs.hyperOsNativeFlutterEnabled)
        assertFalse(hyperOs.resourcesHooksEnabled)
    }

    @Test
    fun safeModeKeepsFieldRewriteRegardlessOfSystemHookAvailability() {
        val withSystemHooks = policy(safeMode = true, systemHooksEnabled = true)
        val withoutSystemHooks = policy(safeMode = true, systemHooksEnabled = false)

        assertEquals(
            FontMode.FIELD_REWRITE,
            HookExecutionPlanner.resolveFontMode(withSystemHooks, true, FontApplyMode.FIELD_REWRITE),
        )
        assertEquals(
            FontMode.FIELD_REWRITE,
            HookExecutionPlanner.resolveFontMode(withoutSystemHooks, true, FontApplyMode.FIELD_REWRITE),
        )
    }

    @Test
    fun safeModeKeepsEmulationWhenSystemHooksAreEnabled() {
        val withSystemHooks = policy(safeMode = true, systemHooksEnabled = true)

        assertEquals(
            FontMode.EMULATION,
            HookExecutionPlanner.resolveFontMode(withSystemHooks, true, FontApplyMode.SYSTEM_EMULATION),
        )
    }

    @Test
    fun viewportOnlyStillEnablesResourcesHooks() {
        val plan = build(
            false,
            true,
            false,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.FIELD_REWRITE
        )
        assertEquals(FontMode.OFF, plan.fontMode)
        assertTrue(plan.viewportEnabled)
        assertTrue(plan.resourcesHooksEnabled)
    }

    @Test
    fun qqOwnerMetricsIsolationDoesNotDependOnDiagnosticLogging() {
        val packageName = QqCompatReadRoutePolicy.QQ_PACKAGE
        val plan = build(
            false,
            false,
            false,
            packageName = packageName,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.AUTO,
        )

        assertFalse(plan.resourcesProbeEnabled)
        assertTrue(ViewportInstallIntent.modern(plan, packageName).routes.getValue("qqManagerMetricsSupplement").selected)
        assertFalse(ViewportInstallIntent.modern(plan, "com.example.other").routes.getValue("qqManagerMetricsSupplement").selected)
        val disabledPlan = build(false, false, false, packageName = packageName)
        assertFalse(ViewportInstallIntent.modern(disabledPlan, packageName).routes.getValue("qqManagerMetricsSupplement").selected)
    }

    @Test
    fun modernViewportIntentMatchesDispatchRoutesAndKeepsProbesOutOfEffects() {
        val system = build(
            false, true, false,
            packageName = "com.example.app",
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.SYSTEM,
        )
        val modernSystem = ViewportInstallIntent.modern(system, "com.example.app")
        assertTrue(modernSystem.routes.getValue("resourcesManager").selected)
        assertTrue(modernSystem.routes.getValue("display").selected)
        assertTrue(modernSystem.routes.getValue("windowMetrics").selected)
        assertFalse(modernSystem.routes.getValue("compatDisplayDensity").selected)
        assertEquals("system-route-selected", modernSystem.routes.getValue("compatDisplayDensity").reason)
        assertFalse(modernSystem.routes.containsKey("viewportProbe"))
        assertFalse(modernSystem.routes.containsKey("resourcesProbe"))

        val displayDebugSuppressed = ViewportInstallIntent.modern(system, "com.example.app") { property, _ ->
            property == "debug.dpis.viewport.disable_display_supplement_package"
        }
        assertFalse(displayDebugSuppressed.routes.getValue("display").selected)
        assertEquals("debug-disabled", displayDebugSuppressed.routes.getValue("display").reason)

        val autoSystem = build(
            false, true, false,
            packageName = "com.example.app",
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.AUTO,
        )
        assertEquals(ViewportApplyMode.SYSTEM, autoSystem.resolvedViewportMode)
        val compatFallback = ViewportInstallIntent.modern(autoSystem, "com.example.app") { property, _ ->
            property == "debug.dpis.viewport.disable_display_supplement_package"
        }
        assertFalse(compatFallback.routes.getValue("display").selected)
        assertTrue(compatFallback.routes.getValue("compatDisplayDensity").selected)
        assertEquals("compat-density-route", compatFallback.routes.getValue("compatDisplayDensity").reason)

        val compat = build(
            false, false, false,
            packageName = "com.example.app",
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.AUTO,
        )
        val modernCompat = ViewportInstallIntent.modern(compat, "com.example.app")
        assertEquals(ViewportApplyMode.COMPAT, compat.resolvedViewportMode)
        assertFalse(modernCompat.routes.getValue("display").selected)
        assertTrue(modernCompat.routes.getValue("compatDisplayDensity").selected)

        assertEquals("compat-density-route", modernCompat.routes.getValue("compatDisplayDensity").reason)
        val qq = ViewportInstallIntent.modern(compat, QqCompatReadRoutePolicy.QQ_PACKAGE)
        assertTrue(qq.routes.getValue("qqManagerMetricsSupplement").selected)
        assertTrue(qq.routes.getValue("qqManagerMetricsSupplement").reason!!.isNotBlank())

    }

    /**
     * `system` keeps the system_server owner, but the projection is delivered by
     * ResourcesImpl. That route owns the resolved configuration object and caches
     * per Resources identity; the read route resolved ownership and lane on every
     * `getDisplayMetrics` call, which showed up as scroll and click jank.
     * Writing the framework Configuration from `config-dispatch` is also barred:
     * it flips CONFIG_DENSITY_CHANGED and forces an Activity recreation.
     */
    @Test
    fun viewportAutoUsesSystemFirstRouteWithResourcesImplProjection() {
        val plan =
            build(false, true, false, viewportEnabled = true, viewportMode = ViewportApplyMode.AUTO)
        assertEquals(ViewportApplyMode.SYSTEM, plan.resolvedViewportMode)
        assertTrue(plan.viewportEnabled)
        assertTrue(plan.resourcesImplHookEnabled)
        assertTrue(plan.resourcesHooksEnabled)
        // AUTO keeps a guarded read candidate so an absent system route can fall back
        // without changing explicit SYSTEM's fail-closed owner contract.
        assertTrue(plan.requestedViewportMode == ViewportApplyMode.AUTO)
        assertTrue(plan.viewportCompatFallbackEnabled)
        assertTrue(plan.resourcesReadPolicy.viewportHandlingEnabled)
    }

    @Test
    fun viewportAutoFallsBackToCompatWhenSystemUnavailable() {
        val plan = build(
            false,
            false,
            false,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.AUTO
        )
        assertEquals(ViewportApplyMode.COMPAT, plan.resolvedViewportMode)
        assertTrue(plan.viewportEnabled)
        assertTrue(plan.resourcesHooksEnabled)
        assertTrue(plan.resourcesReadPolicy.viewportHandlingEnabled)
    }

    @Test
    fun debugForceFlutterSettingsKeepsOtherDomainsUnlessOnlyModeRequested() {
        val plan = build(
            false,
            true,
            false,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.FIELD_REWRITE,
            fontEnabled = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            flutterSettingsEnabled = true,
            hyperOsFlutterEnabled = true,
            debug = DebugFontOverride.of(true, false),
        )
        assertTrue(plan.debugForceFlutterSettings)
        assertFalse(plan.debugFlutterSettingsOnly)
        assertTrue(plan.flutterSettingsEnabled)
        assertTrue(plan.resourcesHooksEnabled)
        assertTrue(plan.textViewHooksEnabled)
        assertTrue(plan.hyperOsNativeFlutterEnabled)
        assertEquals("force-flutter-settings", plan.reason.debugOverride)
    }

    @Test
    fun debugFlutterSettingsOnlySuppressesNonFlutterSettingsRoutes() {
        val plan = build(
            false,
            true,
            true,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.FIELD_REWRITE,
            fontEnabled = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            debug = DebugFontOverride.of(true, true),
        )
        assertTrue(plan.debugFlutterSettingsOnly)
        assertTrue(plan.flutterSettingsEnabled)
        assertFalse(plan.resourcesHooksEnabled)
        assertFalse(plan.activityThreadFontEnabled)
        assertFalse(plan.textViewHooksEnabled)
        assertFalse(plan.webViewTextZoomEnabled)
        assertFalse(plan.hyperOsNativeFlutterEnabled)
        assertTrue(plan.viewportEnabled)
        assertFalse(plan.resourcesProbeEnabled)
        assertTrue(plan.viewportProbeEnabled)
        assertEquals("debug-flutter-settings-only", plan.reason.suppressed)
        assertEquals("flutter-settings-only", plan.reason.debugOverride)
    }

    @Test
    fun debugDisableTextViewAbsoluteRewriteKeepsSpRewriteRoute() {
        val plan = build(
            false, true, false, fontEnabled = true, fontMode = FontApplyMode.FIELD_REWRITE,
            debug = DebugFontOverride.of(false, false, true),
        )
        assertTrue(plan.debugDisableTextViewAbsoluteRewrite)
        assertTrue(plan.textViewHooksEnabled)
        assertTrue(plan.fontDomainPlan.textViewSpRewriteEnabled)
        assertFalse(plan.fontDomainPlan.textViewAbsoluteRewriteEnabled)
        assertEquals("disable-textview-absolute", plan.reason.debugOverride)
    }

    @Test
    fun debugDisableActivityThreadKeepsOtherEmulationRoutes() {
        val plan = build(
            false, true, false, fontEnabled = true, fontMode = FontApplyMode.SYSTEM_EMULATION,
            debug = DebugFontOverride.of(false, false, false, true),
        )
        assertEquals(FontMode.EMULATION, plan.fontMode)
        assertTrue(plan.debugDisableActivityThreadFont)
        assertTrue(plan.resourcesHooksEnabled)
        assertFalse(plan.activityThreadFontEnabled)
        assertTrue(plan.domainPlan.hasResourcesFont())
        assertTrue(plan.domainPlan.hasSystemServerFont())
        assertFalse(plan.domainPlan.hasActivityThreadFont())
        assertEquals("disable-activity-thread-font", plan.reason.debugOverride)
    }

    @Test
    fun probesFollowGlobalLoggingAndAreIndependentOfSafeMode() {
        val enabled = build(
            false,
            true,
            true,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.FIELD_REWRITE,
            fontEnabled = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION
        )
        val disabled = build(
            true,
            true,
            true,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.FIELD_REWRITE,
            fontEnabled = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION
        )
        assertTrue(enabled.resourcesProbeEnabled)
        assertTrue(enabled.viewportProbeEnabled)
        assertEquals("full", enabled.probeInstallMode)
        assertTrue(disabled.resourcesProbeEnabled)
        assertTrue(disabled.viewportProbeEnabled)
        assertEquals("full", disabled.probeInstallMode)
    }

    @Test
    fun systemHooksOffDisablesSystemEmulationButKeepsFieldRewrite() {
        val emulation = build(
            false,
            false,
            false,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.SYSTEM_EMULATION,
            fontEnabled = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION
        )
        val rewrite = build(
            false,
            false,
            false,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.FIELD_REWRITE,
            fontEnabled = true,
            fontMode = FontApplyMode.FIELD_REWRITE
        )
        assertFalse(emulation.viewportEnabled)
        assertEquals(FontMode.OFF, emulation.fontMode)
        assertEquals("viewport-system-hooks-off", emulation.reason.fallback)
        assertTrue(rewrite.viewportEnabled)
        assertEquals(FontMode.FIELD_REWRITE, rewrite.fontMode)
    }

    @Test
    fun customFieldRewritePathReplacesAutomaticDomainsAndRejectsActivityThread() {
        val plan = build(
            false, true, false, packageName = "com.example.app", fontEnabled = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            override = HookDomainOverride(
                true,
                setOf(
                    Registry.ID_TEXTVIEW_ABSOLUTE_REWRITE,
                    Registry.ID_ACTIVITY_THREAD_FONT
                ),
                setOf("removed_domain")
            ),
        )
        assertEquals("custom", plan.hookDomainSource)
        assertEquals("textview_absolute_rewrite", plan.hookDomains)
        assertEquals("removed_domain", plan.unknownCustomDomains)
        assertFalse(plan.resourcesHooksEnabled)
        assertFalse(plan.activityThreadFontEnabled)
        assertTrue(plan.textViewHooksEnabled)
        assertFalse(plan.webViewTextZoomEnabled)
    }

    @Test
    fun emptyCustomFieldRewritePathDisablesAllFontDomains() {
        val plan = build(
            false,
            true,
            false,
            packageName = "com.example.app",
            fontEnabled = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            override = HookDomainOverride(true, emptySet(), emptySet())
        )
        assertEquals("custom", plan.hookDomainSource)
        assertEquals("", plan.hookDomains)
        assertFalse(plan.resourcesHooksEnabled)
        assertFalse(plan.textViewHooksEnabled)
        assertFalse(plan.webViewTextZoomEnabled)
        assertFalse(plan.flutterSettingsEnabled)
    }

    @Test
    fun customDomainsAreIgnoredOutsideFieldRewriteRuntime() {
        val plan = build(
            false,
            true,
            false,
            packageName = "com.example.app",
            fontEnabled = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION,
            override = HookDomainOverride(
                true,
                setOf(Registry.ID_TEXTVIEW_ABSOLUTE_REWRITE),
                setOf("ignored_domain")
            )
        )
        assertEquals("auto", plan.hookDomainSource)
        assertEquals("ignored_domain", plan.unknownCustomDomains)
        assertTrue(plan.resourcesHooksEnabled)
        assertTrue(plan.activityThreadFontEnabled)
        assertFalse(plan.textViewHooksEnabled)
    }

    @Test
    fun builtinDomainsAreReplacedByCustomFieldRewritePath() {
        val builtin = setOf(Registry.ID_HYPEROS_NATIVE_FLUTTER)
        val automatic = HookExecutionPlanner.buildPlanWithBuiltinDomainsForTest(
            HookExecutionPlanner.BuildRequest(
                policy = policy(),
                packageName = "com.example.app",
                viewportConfigured = false,
                viewportMode = ViewportApplyMode.OFF,
                fontScaleActive = true,
                fontMode = FontApplyMode.FIELD_REWRITE,
                flutterSettingsFontEnabled = false,
                hyperOsNativeFlutterEnabled = false,
                hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
                debugOverride = DebugFontOverride.none(),
            ),
            builtin
        )
        val custom = HookExecutionPlanner.buildPlanWithBuiltinDomainsForTest(
            HookExecutionPlanner.BuildRequest(
                policy = policy(),
                packageName = "com.example.app",
                viewportConfigured = false,
                viewportMode = ViewportApplyMode.OFF,
                fontScaleActive = true,
                fontMode = FontApplyMode.FIELD_REWRITE,
                flutterSettingsFontEnabled = false,
                hyperOsNativeFlutterEnabled = false,
                hookDomainOverride = HookDomainOverride(true, setOf(Registry.ID_RESOURCES_FONT), emptySet()),
                debugOverride = DebugFontOverride.none(),
            ),
            builtin
        )
        assertEquals("hyperos_native_flutter", automatic.builtinDomains)
        assertTrue(automatic.hyperOsNativeFlutterEnabled)
        assertEquals("auto", automatic.hookDomainSource)
        assertEquals("", custom.builtinDomains)
        assertFalse(custom.hyperOsNativeFlutterEnabled)
        assertEquals("custom", custom.hookDomainSource)
        assertEquals("resources_font", custom.hookDomains)
    }

    @Test
    fun hyperOsDefaultPackagesReceiveNativeFlutterDomain() {
        for (packageName in listOf("com.miui.gallery", "com.miui.weather2")) {
            val plan = build(
                false,
                true,
                false,
                packageName = packageName,
                fontEnabled = true,
                fontMode = FontApplyMode.FIELD_REWRITE
            )
            assertEquals("hyperos_native_flutter", plan.builtinDomains)
            assertTrue(plan.hyperOsNativeFlutterEnabled)
        }
    }

    @Test
    fun bilibiliAndDouyinUseModeDrivenAutomaticDomainsOnly() {
        val generic = build(
            false,
            true,
            false,
            packageName = "com.example.video",
            fontEnabled = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION
        )
        for (packageName in listOf("tv.danmaku.bili", "com.ss.android.ugc.aweme")) {
            val plan = build(
                false,
                true,
                false,
                packageName = packageName,
                fontEnabled = true,
                fontMode = FontApplyMode.SYSTEM_EMULATION
            )
            assertEquals(generic.hookDomains, plan.hookDomains)
            assertEquals("", plan.builtinDomains)
            assertEquals("auto", plan.hookDomainSource)
            assertTrue(plan.domainPlan.hasSystemServerFont())
        }
    }

    @Test
    fun diagnosticQqAutoPlanUsesEffectiveCompatScope() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetDpisEnabled("com.tencent.mobileqq", true)
            it.setTargetViewportSpec(
                "com.tencent.mobileqq",
                io.github.kwensiu.dpis.viewport.ViewportTargetSpec.relativeScale(110000),
            )
            it.setTargetViewportApplyMode("com.tencent.mobileqq", ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }

        val plan =
            io.github.kwensiu.dpis.diagnostics.DiagnosticHookPlanResolver.resolveForEffectiveSystemHooks(
                store,
                "com.tencent.mobileqq",
                effectiveSystemHooksEnabled = false,
            )

        assertEquals(ViewportApplyMode.COMPAT, plan?.resolvedViewportMode)
        assertFalse(plan?.resourcesReadHooksEnabled == true)
        assertFalse(plan?.resourcesReadPolicy?.viewportHandlingEnabled == true)
    }

    @Test
    fun qqCompatDoesNotInstallViewportReadRoute() {
        val plan = build(
            false,
            false,
            false,
            packageName = "com.tencent.mobileqq",
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.AUTO,
        )

        assertEquals(ViewportApplyMode.COMPAT, plan.resolvedViewportMode)
        assertTrue(plan.resourcesImplHookEnabled)
        assertFalse(plan.resourcesReadPolicy.viewportHandlingEnabled)
    }

    private fun build(
        safeMode: Boolean,
        systemHooksEnabled: Boolean,
        globalLogEnabled: Boolean,
        packageName: String = "com.example.app",
        viewportEnabled: Boolean = false,
        viewportMode: String = ViewportApplyMode.OFF,
        fontEnabled: Boolean = false,
        fontMode: String = FontApplyMode.OFF,
        flutterSettingsEnabled: Boolean = false,
        hyperOsFlutterEnabled: Boolean = false,
        override: HookDomainOverride = HookDomainOverride.automatic(),
        debug: DebugFontOverride = DebugFontOverride.none(),
    ): HookExecutionPlan = HookExecutionPlanner.buildPlan(
        HookExecutionPlanner.BuildRequest(
            policy = policy(safeMode, systemHooksEnabled, globalLogEnabled),
            packageName = packageName,
            viewportConfigured = viewportEnabled,
            viewportMode = viewportMode,
            fontScaleActive = fontEnabled,
            fontMode = fontMode,
            flutterSettingsFontEnabled = flutterSettingsEnabled,
            hyperOsNativeFlutterEnabled = hyperOsFlutterEnabled,
            hookDomainOverride = override,
            debugOverride = debug,
        ),
    )

    private fun policy(
        safeMode: Boolean = false,
        systemHooksEnabled: Boolean = true,
        globalLogEnabled: Boolean = false
    ): HookRuntimePolicy {
        val store = DpisConfigStore(FakePrefs())
        store.setSystemServerSafeModeEnabled(safeMode)
        store.setSystemServerHooksEnabled(systemHooksEnabled)
        store.setGlobalLogEnabled(globalLogEnabled)
        return HookRuntimePolicy.fromStore(store)
    }
}
