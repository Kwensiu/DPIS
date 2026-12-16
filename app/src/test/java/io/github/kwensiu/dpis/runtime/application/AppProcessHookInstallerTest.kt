package io.github.kwensiu.dpis.runtime.application

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.fonts.hookdomain.Registry
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.hooks.DebugFontOverride
import io.github.kwensiu.dpis.runtime.installation.ViewportInstallIntent
import io.github.kwensiu.dpis.runtime.installation.HookPlanRunner
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.runtime.resources.manager.ResourcesManagerHooker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppProcessHookInstallerTest {
    /**
     * `system` keeps the system_server owner but the projection must reach the
     * app through Resources: writing the framework Configuration from
     * `config-dispatch` flips CONFIG_DENSITY_CHANGED and recreates the Activity.
     */
    @Test
    fun absoluteSystemViewportRecordsWindowBounds() {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false, systemHooksEnabled = true),
            packageName = null,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.SYSTEM,
            fontScaleActive = false,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))

        assertTrue(plan.viewportEnabled)
        assertTrue(plan.resourcesHooksEnabled)
        // ResourcesImpl carries the system projection. The read hook is not installed: all
        // three of its gates are off here, so every callback would return at the first
        // check while still being charged to Resources.getDisplayMetrics, which QQ calls
        // from inside its asynchronous inflater.
        assertTrue(plan.resourcesImplHookEnabled)
        assertFalse(plan.resourcesReadHooksEnabled)
        assertFalse(plan.resourcesReadPolicy.viewportHandlingEnabled)
        assertTrue(ViewportInstallIntent.modern(plan, null).routes.getValue("display").selected)
        assertTrue(ViewportInstallIntent.modern(plan, null).routes.getValue("windowMetrics").selected)
    }

    @Test
    fun autoViewportDoesNotInstallDisplaySupplementHooksWhenSystemUnavailable() {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false, systemHooksEnabled = false),
            packageName = null,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.AUTO,
            fontScaleActive = false,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))

        assertTrue(plan.viewportEnabled)
        assertEquals(ViewportApplyMode.COMPAT, plan.resolvedViewportMode)
        assertFalse(ViewportInstallIntent.modern(plan, null).routes.getValue("display").selected)
        assertFalse(ViewportInstallIntent.modern(plan, null).routes.getValue("windowMetrics").selected)
    }

    @Test
    fun explicitCompatViewportDoesNotInstallDisplaySupplementHooks() {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false, systemHooksEnabled = true),
            packageName = null,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.COMPAT,
            fontScaleActive = false,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))

        assertTrue(plan.viewportEnabled)
        assertEquals(ViewportApplyMode.COMPAT, plan.resolvedViewportMode)
        val intent = ViewportInstallIntent.modern(plan, null)
        assertFalse(intent.routes.getValue("display").selected)
        assertFalse(intent.routes.getValue("windowMetrics").selected)
        assertTrue(intent.routes.getValue("compatDisplayDensity").selected)
    }

    @Test
    fun systemViewportDoesNotInstallCompatDisplayDensityOnlyHooks() {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false, systemHooksEnabled = true),
            packageName = null,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.SYSTEM,
            fontScaleActive = false,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))

        assertFalse(ViewportInstallIntent.modern(plan, null).routes.getValue("compatDisplayDensity").selected)
    }

    @Test
    fun compatViewportKeepsManagerIntegrationButDisablesItsViewportWriter() {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false, systemHooksEnabled = false),
            packageName = null,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.COMPAT,
            fontScaleActive = false,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))

        assertTrue(plan.viewportEnabled)
        assertTrue(plan.resourcesHooksEnabled)
        assertTrue(plan.resourcesWriteHooksEnabled)
        assertFalse(
            ResourcesManagerHooker.managerConfigProjectionAllowed(
                plan.viewportEnabled, RuntimeOwner.APP_PROCESS, plan.resolvedViewportMode,
            ),
        )
        assertTrue(plan.resourcesImplHookEnabled)
        assertTrue(plan.resourcesReadHooksEnabled)
        assertTrue(plan.resourcesReadPolicy.viewportHandlingEnabled)
        assertFalse(plan.resourcesReadPolicy.configurationFontOverrideEnabled)
        assertFalse(plan.resourcesReadPolicy.metricsTargetFontOverrideEnabled)
        assertFalse(plan.fontDomainPlan.resourcesFontEnabled)
        assertFalse(ViewportInstallIntent.modern(plan, null).routes.getValue("display").selected)
        assertFalse(ViewportInstallIntent.modern(plan, null).routes.getValue("windowMetrics").selected)
    }


    @Test
    fun customResourcesFontRouteUsesImplSeedAndReadSideResourcesHooks() {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false, systemHooksEnabled = true),
            packageName = "com.example.app",
            viewportConfigured = false,
            viewportMode = ViewportApplyMode.OFF,
            fontScaleActive = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = HookDomainOverride(
                true,
                setOf(Registry.ID_RESOURCES_FONT),
                emptySet(),
            ),
            debugOverride = DebugFontOverride.none(),
        ))

        assertTrue(plan.resourcesHooksEnabled)
        assertFalse(plan.resourcesWriteHooksEnabled)
        assertTrue(plan.resourcesImplHookEnabled)
        assertTrue(plan.resourcesReadHooksEnabled)
        assertFalse(plan.resourcesReadPolicy.viewportHandlingEnabled)
        assertTrue(plan.resourcesReadPolicy.configurationFontOverrideEnabled)
        assertFalse(plan.resourcesReadPolicy.metricsTargetFontOverrideEnabled)
        assertTrue(plan.fontDomainPlan.resourcesFontEnabled)
    }

    @Test
    fun fontEmulationDoesNotInstallViewportReadHandling() {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false, systemHooksEnabled = true),
            packageName = null,
            viewportConfigured = false,
            viewportMode = ViewportApplyMode.OFF,
            fontScaleActive = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))

        assertTrue(plan.resourcesWriteHooksEnabled)
        assertTrue(plan.resourcesReadHooksEnabled)
        assertFalse(plan.resourcesReadPolicy.viewportHandlingEnabled)
        assertFalse(plan.resourcesReadPolicy.configurationFontOverrideEnabled)
        // A font-only process still owns its scaledDensity. Viewport handling
        // stays off, so the read hook cannot re-enter the viewport resolver.
        assertTrue(plan.resourcesReadPolicy.metricsTargetFontOverrideEnabled)
    }

    @Test
    fun relativeSystemViewportRecordsWindowBounds() {
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false, systemHooksEnabled = true),
            packageName = null,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.AUTO,
            fontScaleActive = false,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))

        assertTrue(plan.viewportEnabled)
        val intent = ViewportInstallIntent.modern(plan, null)
        assertTrue(intent.routes.getValue("display").selected)
        assertTrue(intent.routes.getValue("windowMetrics").selected)
    }

    @Test
    fun confirmedSystemOwnershipKeepsResourceHooksForWindowScopedConfigurations() {
        val packageName = "com.example.confirmed-system"
        val target = ViewportTargetSpec.relativeScale(80000)
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs).also {
            it.setTargetViewportSpec(packageName, target)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
            it.setSystemServerHooksEnabled(true)
        }
        val policy = HookRuntimePolicy.fromStore(store)
        val viewportOnlyPlan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = policy,
            packageName = packageName,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.SYSTEM,
            fontScaleActive = false,
            fontMode = FontApplyMode.OFF,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))

        // Without the system_server marker the app process keeps its viewport hooks.
        assertFalse(
            AppProcessHookInstaller.shouldKeepConfirmedSystemViewportHooksForTest(
                packageName,
                store,
                policy,
                viewportOnlyPlan,
            ),
        )

        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                299,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(299, 658, 299, 578),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )

        // The display result is confirmed, but later flexible-window Resources
        // objects still need the app-process observation route.
        assertTrue(ViewportInstallIntent.modern(viewportOnlyPlan, packageName).routes.getValue("display").selected)

        // The same confirmed ownership also keeps the Resources font route.
        val resourcesFontPlan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = policy,
            packageName = packageName,
            viewportConfigured = true,
            viewportMode = ViewportApplyMode.SYSTEM,
            fontScaleActive = true,
            fontMode = FontApplyMode.SYSTEM_EMULATION,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = DebugFontOverride.none(),
        ))
        assertTrue(resourcesFontPlan.fontDomainPlan.resourcesFontEnabled)
        assertTrue(resourcesFontPlan.fontDomainPlan.resourcesFontEnabled)
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    @Test
    fun typefaceInstallerUsesBackendCapabilities() {
        val source =
            read("src/main/java/io/github/kwensiu/dpis/runtime/application/AppProcessHookInstaller.kt")

        assertTrue(source.contains("HookCapabilitiesResolver.fromBackend(xposed)"))
    }

    @Test
    fun skipsProbeHookPathWhenSafetyModeEnabled() {
        assertFalse(AppProcessHookInstaller.shouldInstallProbeHooks(createPolicy(safeMode = true)))
    }

    @Test
    fun nullPolicyDisablesProbeHookPath() {
        assertFalse(AppProcessHookInstaller.shouldInstallProbeHooks(null))
    }

    @Test
    fun nullPolicyFallsBackToProbeDisabledModeLabel() {
        assertTrue("probe disabled" == AppProcessHookInstaller.resolveProbeInstallMode(null))
    }

    @Test
    fun allowsProbeHookPathWhenSafetyModeDisabledAndGlobalLoggingEnabled() {
        assertTrue(
            AppProcessHookInstaller.shouldInstallProbeHooks(
                createPolicy(safeMode = false, systemHooksEnabled = true, globalLogEnabled = true),
            ),
        )
    }

    @Test
    fun debugFlutterSettingsPropertyMatchesExactPackageOrWildcardOnly() {
        assertTrue(
            AppProcessHookInstaller.isDebugPropertyPackageMatchForTest(
                "debug.dpis.font.flutter_settings_only_package",
                "com.example.app",
                "com.example.app",
            ),
        )
        assertTrue(
            AppProcessHookInstaller.isDebugPropertyPackageMatchForTest(
                "debug.dpis.font.flutter_settings_only_package",
                "com.example.app",
                "*",
            ),
        )
        assertFalse(
            AppProcessHookInstaller.isDebugPropertyPackageMatchForTest(
                "debug.dpis.font.flutter_settings_only_package",
                "com.example.app",
                "com.example.other",
            ),
        )
        assertFalse(
            AppProcessHookInstaller.isDebugPropertyPackageMatchForTest(
                "debug.dpis.font.flutter_settings_only_package",
                "com.example.app",
                "",
            ),
        )
    }

    @Test
    fun debugFlutterSettingsPropertiesAreDebugOnlyAndPackageScoped() {
        val debugOverride = DebugFontOverride.of(true, true)
        val plan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
            policy = createPolicy(safeMode = false),
            packageName = "com.example.app",
            viewportConfigured = false,
            viewportMode = ViewportApplyMode.OFF,
            fontScaleActive = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            flutterSettingsFontEnabled = true,
            hyperOsNativeFlutterEnabled = true,
            hookDomainOverride = io.github.kwensiu.dpis.hooks.HookDomainOverride.automatic(),
            debugOverride = debugOverride,
        ))

        assertTrue(
            AppProcessHookInstaller.isDebugPropertyPackageMatchForTest(
                "debug.dpis.font.flutter_settings_only_package",
                "com.example.app",
                "com.example.app",
            ),
        )
        assertFalse(
            AppProcessHookInstaller.isDebugPropertyPackageMatchForTest(
                "debug.dpis.font.flutter_settings_only_package",
                "com.example.other",
                "com.example.app",
            ),
        )
        assertTrue(plan.flutterSettingsEnabled)
        assertTrue(plan.debugForceFlutterSettings)
        assertTrue(plan.debugFlutterSettingsOnly)
        assertFalse(plan.resourcesHooksEnabled)
        assertTrue(plan.hookDomains.contains(Registry.ID_FLUTTER_SETTINGS))
    }

    @Test
    fun composeDiagnosticsAreWiredOnlyThroughResourcesFontDomain() {
        val runner = read(
            "src/main/java/io/github/kwensiu/dpis/runtime/installation/HookPlanRunner.kt",
        )
        val installer = read(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/ComposeFontRuntimeDiagnosticsInstaller.java",
        )

        assertTrue(runner.contains("ComposeFontRuntimeDiagnosticsInstaller.shouldInstall(plan)"))
        assertTrue(runner.contains("ComposeFontRuntimeDiagnosticsInstaller.install("))
        assertTrue(installer.contains("domainPlan.resourcesFontEnabled"))
        assertTrue(installer.contains("store.getTargetFontScalePercent(packageName)"))
        assertTrue(installer.contains("activity.getWindow()"))
        assertTrue(installer.contains("getDecorView()"))
        assertTrue(installer.contains("Activity.class.getDeclaredMethod(\"onResume\")"))
        assertTrue(installer.contains("Activity.class.getDeclaredMethod(\"onPause\")"))
        assertTrue(installer.contains("Activity.class.getDeclaredMethod(\"onStop\")"))
        assertTrue(installer.contains("Activity.class.getDeclaredMethod(\"onDestroy\")"))
        assertTrue(installer.contains("addOnGlobalLayoutListener"))
        assertTrue(installer.contains("removeOnGlobalLayoutListener"))
        assertTrue(installer.contains("ComposeResourcesFontEvidence.summarize("))
        assertTrue(installer.contains("DebugStatsReporter.record("))
        assertFalse(installer.contains("ForceTextSizeHookInstaller"))
    }

    @Test
    fun composeDiagnosticsDoNotSuppressGlobalTextViewOrResourceFontRoutes() {
        val installer = read(
            "src/main/java/io/github/kwensiu/dpis/runtime/font/ComposeFontRuntimeDiagnosticsInstaller.java",
        )

        assertFalse(installer.contains("textViewCurrentPxFallbackEnabled = false"))
        assertFalse(installer.contains("paintFallbackEnabled = false"))
        assertFalse(installer.contains("resourcesFontEnabled = false"))
        assertFalse(installer.contains("setTargetFontScalePercent"))
        assertFalse(installer.contains("clearTargetFontScalePercent"))
    }

    private fun createPolicy(
        safeMode: Boolean,
        systemHooksEnabled: Boolean = true,
        globalLogEnabled: Boolean = false,
    ): HookRuntimePolicy {
        val store = DpisConfigStore(FakePrefs())
        store.setSystemServerSafeModeEnabled(safeMode)
        store.setSystemServerHooksEnabled(systemHooksEnabled)
        store.setGlobalLogEnabled(globalLogEnabled)
        return HookRuntimePolicy.fromStore(store)
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
