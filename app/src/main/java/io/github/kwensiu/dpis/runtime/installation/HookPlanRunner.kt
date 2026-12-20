package io.github.kwensiu.dpis.runtime.installation

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.runtime.font.ActivityThreadFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.ComposeFontRuntimeDiagnosticsInstaller
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.ForceTextSizeHookInstaller
import io.github.kwensiu.dpis.runtime.font.HyperOsFlutterFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.WebViewFontHookInstaller
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.InstallAttemptAwareHookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.runtime.ProcessScopedInstallGate
import io.github.kwensiu.dpis.runtime.window.ViewRootProbeHookInstaller
import io.github.kwensiu.dpis.runtime.window.WindowManagerProbeHookInstaller
import io.github.kwensiu.dpis.runtime.window.WindowMetricsHookInstaller
import io.github.kwensiu.dpis.runtime.window.WindowSessionProbeHookInstaller
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHookInstaller
import io.github.kwensiu.dpis.runtime.resources.QqMetricsOwner
import io.github.kwensiu.dpis.runtime.resources.ResourcesHookPlanInstaller
import io.github.kwensiu.dpis.runtime.resources.ResourcesProbeHookInstaller

object HookPlanRunner {

    fun run(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        plan: HookExecutionPlan,
        apiCapabilities: HookCapabilities,
        viewportInstallIntent: ViewportInstallIntent,
        classLoader: ClassLoader? = null,
    ) {
        val installPlan = {
            runPlan(xposed, packageName, store, policy, plan, apiCapabilities, viewportInstallIntent, classLoader)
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
        viewportInstallIntent: ViewportInstallIntent,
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
        // so a smaller flexible-window configuration can still be projected locally
        // without publishing another display marker.
        // Font-only Resources hooks must not enter the viewport resolver. The
        // font configuration/metrics paths remain installed independently.
        val viewportHandlingEnabled = plan.viewportEnabled
        ResourcesHookPlanInstaller.install(
            plan = plan,
            xposed = xposed,
            packageName = packageName,
            store = store,
            policy = policy,
            apiCapabilities = apiCapabilities,
            viewportHandlingEnabled = viewportHandlingEnabled,
            intent = viewportInstallIntent,
        )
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
        if (viewportInstallIntent.routes.getValue("display").selected) {
            WindowMetricsHookInstaller.install(xposed, packageName)
            DisplayHookInstaller.install(xposed, packageName, store)
        } else if (viewportInstallIntent.routes.getValue("compatDisplayDensity").selected) {
            DisplayHookInstaller.installCompatDensityHooks(xposed, packageName, store, policy)
        }
        val qqMetricsOwnerIsolationEnabled =
            viewportInstallIntent.routes.getValue("qqManagerMetricsSupplement").selected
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


}
