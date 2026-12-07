package com.dpis.module.runtime.planning

import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.hooks.HookExecutionPlan
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.runtime.font.ActivityThreadFontHookInstaller
import com.dpis.module.runtime.font.ComposeFontRuntimeDiagnosticsInstaller
import com.dpis.module.runtime.font.FlutterSettingsFontHookInstaller
import com.dpis.module.runtime.font.ForceTextSizeHookInstaller
import com.dpis.module.runtime.font.HyperOsFlutterFontHookInstaller
import com.dpis.module.runtime.font.WebViewFontHookInstaller
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.InstallAttemptAwareHookBackend
import com.dpis.module.runtime.hooks.HookCapabilities
import com.dpis.module.runtime.ProcessScopedInstallGate
import com.dpis.module.runtime.probe.DebugPackageOverride
import com.dpis.module.runtime.window.ViewRootProbeHookInstaller
import com.dpis.module.runtime.window.WindowManagerProbeHookInstaller
import com.dpis.module.runtime.window.WindowMetricsHookInstaller
import com.dpis.module.runtime.window.WindowSessionProbeHookInstaller
import com.dpis.module.viewport.platform.display.DisplayHookInstaller
import com.dpis.module.viewport.platform.resources.QqMetricsOwner
import com.dpis.module.viewport.platform.resources.ResourcesProbeHookInstaller
import com.dpis.module.viewport.platform.resources.impl.ResourcesImplHookInstaller
import com.dpis.module.viewport.platform.resources.manager.ResourcesManagerHooker
import com.dpis.module.viewport.platform.resources.read.ResourcesReadHooker
import com.dpis.module.viewport.policy.QqCompatReadRoutePolicy

object HookPlanRunner {
    private const val PROP_DISABLE_VIEWPORT_DISPLAY_SUPPLEMENT_PACKAGE =
        "debug.dpis.viewport.disable_display_supplement_package"
    private const val PROP_DISABLE_VIEWPORT_RESOURCES_MANAGER_PACKAGE =
        "debug.dpis.viewport.disable_resources_manager_package"
    private const val PROP_DISABLE_VIEWPORT_RESOURCES_IMPL_PACKAGE =
        "debug.dpis.viewport.disable_resources_impl_package"
    private const val PROP_DISABLE_VIEWPORT_RESOURCES_READ_PACKAGE =
        "debug.dpis.viewport.disable_resources_read_package"
    private const val PROP_DISABLE_VIEWPORT_DISPLAY_READ_PACKAGE =
        "debug.dpis.viewport.disable_display_read_package"

    fun run(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        plan: HookExecutionPlan,
        apiCapabilities: HookCapabilities,
        classLoader: ClassLoader? = null,
    ) {
        val installPlan = {
            runPlan(xposed, packageName, store, policy, plan, apiCapabilities, classLoader)
        }
        val attemptAwareBackend = xposed as? InstallAttemptAwareHookBackend
        if (attemptAwareBackend == null) {
            installPlan()
        } else {
            attemptAwareBackend.withInstallAttemptScope(installPlan)
        }
    }

    private fun runPlan(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        plan: HookExecutionPlan,
        apiCapabilities: HookCapabilities,
        classLoader: ClassLoader?,
    ) {
        if (ComposeFontRuntimeDiagnosticsInstaller.shouldInstall(plan)) {
            ComposeFontRuntimeDiagnosticsInstaller.install(
                xposed,
                packageName,
                store,
                plan.fontDomainPlan,
                plan.hookDomains,
                plan.hookDomainSource,
            )
        }
        // A confirmed system-server result owns the display, not every later
        // Activity Resources object. Keep the app-process resource hooks alive
        // so a smaller flexible-window configuration can still be projected
        // locally without publishing another display marker.
        // Font-only Resources hooks must not enter the viewport resolver. The
        // font configuration/metrics paths remain installed independently.
        val viewportHandlingEnabled = plan.viewportEnabled
        val resourcesReadViewportEnabled = plan.resourcesReadPolicy.viewportHandlingEnabled
        if (plan.resourcesHooksEnabled) {
            if (!plan.resourcesWriteHooksEnabled) {
                DpisLog.i("Resources write hooks skipped: package=$packageName")
            } else if (isDebugPropertyPackageMatch(
                    PROP_DISABLE_VIEWPORT_RESOURCES_MANAGER_PACKAGE,
                    packageName,
                )
            ) {
                DpisLog.i("ResourcesManager hook skipped by debug property for $packageName")
            } else {
                ResourcesManagerHooker.install(
                    xposed,
                    packageName,
                    store,
                    policy,
                    apiCapabilities,
                    viewportHandlingEnabled,
                )
            }
            if (!shouldInstallResourcesImplHook(plan)) {
                DpisLog.i("ResourcesImpl hook skipped: package=$packageName")
            } else if (isDebugPropertyPackageMatch(
                    PROP_DISABLE_VIEWPORT_RESOURCES_IMPL_PACKAGE,
                    packageName,
                )
            ) {
                DpisLog.i("ResourcesImpl hook skipped by debug property for $packageName")
            } else {
                ResourcesImplHookInstaller.install(
                    xposed,
                    packageName,
                    store,
                    policy,
                    apiCapabilities,
                    viewportHandlingEnabled,
                )
            }
            if (!plan.resourcesReadHooksEnabled) {
                DpisLog.i("ResourcesRead hook skipped: package=$packageName")
            } else if (isDebugPropertyPackageMatch(
                    PROP_DISABLE_VIEWPORT_RESOURCES_READ_PACKAGE,
                    packageName,
                )
            ) {
                DpisLog.i("ResourcesRead hook skipped by debug property for $packageName")
            } else {
                ResourcesReadHooker.install(
                    xposed,
                    packageName,
                    store,
                    policy,
                    plan.resourcesReadPolicy.copy(
                        viewportHandlingEnabled =
                            resourcesReadViewportEnabled && viewportHandlingEnabled,
                        displayViewportHandlingEnabled =
                            !isDebugPropertyPackageMatch(
                                PROP_DISABLE_VIEWPORT_DISPLAY_READ_PACKAGE,
                                packageName,
                            ),
                    ),
                    apiCapabilities,
                )
            }
        }
        if (plan.activityThreadFontEnabled) {
            ActivityThreadFontHookInstaller.install(xposed, packageName, store, apiCapabilities)
        }
        if (plan.textViewHooksEnabled) {
            ForceTextSizeHookInstaller.install(
                xposed,
                requireNotNull(packageName),
                store,
                plan.fontDomainPlan,
                apiCapabilities,
            )
        }
        if (plan.flutterSettingsEnabled) {
            DpisLog.i("DPIS_FONT installing Flutter settings font hooks for $packageName")
            FlutterSettingsFontHookInstaller.install(
                xposed,
                packageName,
                store,
                plan.fontDomainPlan,
            )
        }
        if (plan.hyperOsNativeFlutterEnabled) {
            DpisLog.i("DPIS_FONT installing HyperOS native Flutter font hooks for $packageName")
            HyperOsFlutterFontHookInstaller.install(xposed, packageName, store)
        }
        if (plan.webViewTextZoomEnabled) {
            WebViewFontHookInstaller.install(xposed, packageName, store, apiCapabilities)
        }
        if (shouldInstallAppProcessViewportObservationHooks(plan, packageName)) {
            // System owns the display rectangle; these observations let the app restore
            // smaller window-local geometry without writing display bounds back.
            WindowMetricsHookInstaller.install(xposed, packageName)
            DisplayHookInstaller.install(xposed, packageName, store)
        } else if (shouldInstallCompatDisplayDensityHooks(plan)) {
            /**
             * Keep compat Resources and default Display density on one settled result.
             *
             * WHAT IT IS FOR. COMPAT's Resources route owns the app density, while leaving
             * Display APIs physical made callers of the two API families observe different
             * density for the same process. The density-only installer consumes the same
             * generation's DISPLAY record and leaves pixel geometry and window bounds alone.
             *
             * WHY THIS IS A SEPARATE ROUTE. UNKNOWN DisplayMetrics cannot be used as a source
             * and the system supplement also installs geometry hooks. The compat owner may
             * copy only its already-settled density; it cannot resolve, derive, or write a
             * Display/DisplayInfo size.
             *
             * WHEN TO OVERTURN. When compat no longer owns Resources density in the app
             * process, or Display APIs are proven to share the projected Resources object.
             */
            DisplayHookInstaller.installCompatDensityHooks(xposed, packageName, store, policy)
        }
        val qqMetricsOwnerIsolationEnabled =
            shouldInstallQqManagerMetricsIsolation(packageName, plan)
        if (plan.resourcesProbeEnabled || qqMetricsOwnerIsolationEnabled) {
            ResourcesProbeHookInstaller.installForProcess(
                xposed = xposed,
                packageName = packageName,
                store = store,
                policy = policy,
                currentProcessId = ProcessScopedInstallGate.currentPid(),
                probeHooksEnabled = plan.resourcesProbeEnabled,
            )
            QqMetricsOwner.installForProcess(
                xposed,
                packageName,
                classLoader,
                ProcessScopedInstallGate.currentPid(),
                plan.resourcesProbeEnabled,
                isolationEnabled = qqMetricsOwnerIsolationEnabled,
            )
        }
        if (plan.viewportProbeEnabled) {
            WindowManagerProbeHookInstaller.install(xposed, packageName)
            WindowSessionProbeHookInstaller.install(xposed)
            ViewRootProbeHookInstaller.install(xposed, packageName)
        }
    }

    private fun shouldInstallResourcesImplHook(plan: HookExecutionPlan?): Boolean =
        plan != null && (plan.resourcesWriteHooksEnabled || plan.resourcesImplHookEnabled)

    private fun shouldInstallAppProcessViewportHooks(plan: HookExecutionPlan?): Boolean =
        plan != null && plan.viewportEnabled && plan.resolvedViewportMode == "system"

    private fun shouldInstallAppProcessViewportObservationHooks(
        plan: HookExecutionPlan?,
        packageName: String?,
    ): Boolean = !isViewportDisplaySupplementDisabled(packageName) &&
            shouldInstallAppProcessViewportHooks(plan)

    @JvmStatic
    fun shouldInstallAppProcessViewportSupplementHooksForTest(plan: HookExecutionPlan?): Boolean =
        shouldInstallAppProcessViewportHooks(plan)

    @JvmStatic
    fun shouldInstallAppProcessViewportObservationHooksForTest(
        plan: HookExecutionPlan?,
        packageName: String?,
    ): Boolean = shouldInstallAppProcessViewportObservationHooks(plan, packageName)

    @JvmStatic
    fun shouldInstallDisplayMetricsHooksForTest(plan: HookExecutionPlan?): Boolean =
        shouldInstallAppProcessViewportHooks(plan)

    @JvmStatic
    fun shouldInstallCompatDisplayDensityHooksForTest(plan: HookExecutionPlan?): Boolean =
        shouldInstallCompatDisplayDensityHooks(plan)

    @JvmStatic
    fun shouldInstallResourcesManagerHooksForTest(plan: HookExecutionPlan?): Boolean =
        plan?.resourcesHooksEnabled == true

    @JvmStatic
    fun shouldInstallResourcesImplHookForTest(plan: HookExecutionPlan?): Boolean =
        shouldInstallResourcesImplHook(plan)

    @JvmStatic
    fun shouldInstallQqManagerMetricsIsolationForTest(
        plan: HookExecutionPlan?,
        packageName: String?,
    ): Boolean = shouldInstallQqManagerMetricsIsolation(packageName, plan)

    private fun shouldInstallQqManagerMetricsIsolation(
        packageName: String?,
        plan: HookExecutionPlan?,
    ): Boolean = QqCompatReadRoutePolicy.shouldIsolateManagerMetrics(
        packageName,
        viewportEnabled = plan?.viewportEnabled == true,
        resourcesHooksEnabled = plan?.resourcesHooksEnabled == true,
    )

    private fun shouldInstallCompatDisplayDensityHooks(plan: HookExecutionPlan?): Boolean =
        plan != null && plan.viewportEnabled &&
                (plan.resolvedViewportMode == "compat" || plan.viewportCompatFallbackEnabled)

    private fun isViewportDisplaySupplementDisabled(packageName: String?): Boolean =
        isDebugPropertyPackageMatch(PROP_DISABLE_VIEWPORT_DISPLAY_SUPPLEMENT_PACKAGE, packageName)

    private fun isDebugPropertyPackageMatch(propertyName: String, packageName: String?): Boolean =
        DebugPackageOverride.matches(propertyName, packageName)
}
