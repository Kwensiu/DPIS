package io.github.kwensiu.dpis.runtime.legacy

import io.github.kwensiu.dpis.hooks.RuntimeInstallPlanner
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.config.ConfigSnapshot
import io.github.kwensiu.dpis.config.ConfigSnapshotLoader
import io.github.kwensiu.dpis.config.ModulePackagePlan
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.FieldRewriteHooks
import io.github.kwensiu.dpis.runtime.font.TypefaceHooks
import io.github.kwensiu.dpis.runtime.legacy.WechatDpiRoute
import io.github.kwensiu.dpis.runtime.legacy.XSharedPreferencesConfigStoreFactory
import io.github.kwensiu.dpis.runtime.legacy.Xposed82HookRegistration
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.debug
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog.error
import io.github.kwensiu.dpis.runtime.lifecycle.XposedSelfActivationInstaller
import io.github.kwensiu.dpis.runtime.resources.ResourceReadHooks
import io.github.kwensiu.dpis.runtime.resources.ResourceWriteHooks
import io.github.kwensiu.dpis.runtime.systemserver.HostProcess
import io.github.kwensiu.dpis.runtime.systemserver.SystemServerHooks
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHooks
import io.github.kwensiu.dpis.runtime.installation.ViewportInstallIntent
import com.highcapable.yukihookapi.hook.param.PackageParam
import de.robv.android.xposed.XposedBridge

internal class Xposed82Runtime {
    fun onZygote() {
        DpisLog.setLoggingEnabled(
            XSharedPreferencesConfigStoreFactory.create().isGlobalLogEnabled()
        )
        debug("legacy initZygote")
        installSystemHooks(Xposed82HookRegistration())
    }

    fun onPackageLoaded(param: PackageParam) {
        val registration = Xposed82HookRegistration()
        val packageName: String = param.packageName
        XposedSelfActivationInstaller.markIfSelfPackage(
            packageName,
            param.hostClassLoader,
            "legacy-handle-load-package",
        ) { registration }
        if (HostProcess.isSystemServer(param.processName, packageName)) {
            DpisLog.setLoggingEnabled(
                XSharedPreferencesConfigStoreFactory.create().isGlobalLogEnabled()
            )
            debug(
                ("legacy handleLoadPackage: package=" + packageName
                        + ", process=" + param.processName)
            )
            installSystemHooks(registration)
            return
        }
        val store: DpisConfigStore = createLegacyStore(
            packageName,
            param.processName
        )
        DpisLog.setLoggingEnabled(store.isGlobalLogEnabled())
        debug(
            ("legacy handleLoadPackage: package=" + packageName
                    + ", process=" + param.processName)
        )
        emitDiagnosticSessionDiscovery(
            packageName,
            param.processName
        )
        if (WechatDpiRoute.handleLoadPackage(registration, param)) {
            return
        }
        val snapshot: ConfigSnapshot = ConfigSnapshotLoader.fromStore(store)
        val packagePlan = ModulePackagePlan.resolve(snapshot, packageName)
        val policy = HookRuntimePolicy.fromStore(store)
        val initialExecutionPlan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
                policy = policy,
                packageName = packageName,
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
        val installPlan = RuntimeInstallPlanner.appProcessPlan(
            snapshot = snapshot,
            packagePlan = packagePlan,
            processName = param.processName,
            ownerUserId = store.packageConfigOwnerUserId(),
            effectiveViewportEnabled = initialExecutionPlan.viewportEnabled,
        )
        if (installPlan.skipReason == RuntimeInstallPlanner.SkipReason.UNCONFIGURED) {
            debug(
                ("legacy package skipped: package=" + packageName
                        + ", configuredPackages=" + snapshot.getConfiguredPackages())
            )
            return
        }
        if (installPlan.skipReason != null) return
        val plan = installPlan.packagePlan
        val executionPlan = if (installPlan.secondaryViewportSuppressed) {
            HookExecutionPlanner.buildPlan(
                HookExecutionPlanner.BuildRequest(
                    policy = policy,
                    packageName = plan.packageName,
                    viewportConfigured = plan.viewportConfigured,
                    viewportMode = plan.targetViewportMode,
                    fontScaleActive = plan.fontScaleActive,
                    fontMode = plan.targetFontMode,
                    flutterSettingsFontEnabled = plan.flutterSettingsFontEnabled,
                    hyperOsNativeFlutterEnabled = plan.hyperOsNativeFlutterFontEnabled,
                    hookDomainOverride = plan.hookDomainOverride,
                    debugOverride = null,
                ),
            )
        } else {
            initialExecutionPlan
        }
        if (installPlan.secondaryViewportSuppressed) {
            debug(
                ("legacy secondary process viewport route suppressed: process="
                        + param.processName + ", package=" + packageName
                        + ", viewportMode=" + installPlan.suppressedViewportMode)
            )
        }
        if (!plan.shouldInstallLegacyHooks(executionPlan)) {
            if (installPlan.secondaryViewportSuppressed) {
                debug(
                    ("legacy package skipped after secondary process"
                            + " viewport suppression: package=" + packageName
                            + ", process=" + param.processName)
                )
            }
            return
        }
        debug(
            ("legacy package matched: package=" + packageName
                    + ", targetViewportSpec=" + plan.targetViewportSpec
                    + ", targetFontScalePercent=" + plan.targetFontScalePercent
                    + ", targetTypefaceId=" + plan.targetTypefaceId)
        )
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            plan.targetViewportSpec,
            plan.targetViewportMode,
            plan.targetFontScalePercent,
            plan.targetFontMode,
            executionPlan.viewportEnabled,
            store.isSystemServerHooksEnabled(),
        )
        val viewportInstallIntent = LegacyViewportInstallIntentResolver.resolve(executionPlan, packageName)
        val registrationAttempt = RuntimeBridgeEvents.emitViewportInstallIntent(
            packageName = packageName,
            ownerUserId = store.packageConfigOwnerUserId(),
            processName = param.processName,
            source = "legacy-handle-load-package",
            packagePlan = plan,
            executionPlan = executionPlan,
            viewportInstallIntent = viewportInstallIntent,
        )
        val routeRegistration = registration.withRegistrationAttempt(registrationAttempt)
        val resourcesImplRoute = viewportInstallIntent.routes.getValue("resourcesImpl")
        val resourcesImplFontOnlyRoute = viewportInstallIntent.routes.getValue("resourcesImplFontOnly")
        if (resourcesImplRoute.selected || resourcesImplFontOnlyRoute.selected) {
            ResourceWriteHooks(routeRegistration).installResourcesImplHook(
                packageName,
                store,
                resourcesImplRoute.selected,
            )
        }
        val resourcesManagerRoute = viewportInstallIntent.routes.getValue("resourcesManager")
        val resourcesManagerFontOnlyRoute = viewportInstallIntent.routes.getValue("resourcesManagerFontOnly")
        if (resourcesManagerRoute.selected || resourcesManagerFontOnlyRoute.selected) {
            ResourceWriteHooks(routeRegistration).installResourcesManagerHook(
                packageName,
                store,
                resourcesManagerRoute.selected,
            )
        }
        val readViewportRoute = viewportInstallIntent.routes.getValue("resourcesRead")
        val readFontRoute = viewportInstallIntent.routes.getValue("resourcesReadFont")
        if (readViewportRoute.selected || readFontRoute.selected) {
            ResourceReadHooks(routeRegistration).installResourcesReadHooks(
                packageName,
                store,
                executionPlan.resourcesReadPolicy.copy(
                    viewportHandlingEnabled = viewportInstallIntent.routes.getValue("resourcesReadViewport").selected,
                    displayViewportHandlingEnabled = if (readViewportRoute.selected) {
                        viewportInstallIntent.routes.getValue("resourcesReadDisplayViewport").selected
                    } else {
                        executionPlan.resourcesReadPolicy.displayViewportHandlingEnabled
                    },
                ),
            )
        } else if (readViewportRoute.reason == "debug-disabled" || readFontRoute.reason == "debug-disabled") {
            debug("legacy Resources read hook skipped by debug property for $packageName")
        }
        if (plan.typefaceActive) {
            installTypefaceHooks(
                routeRegistration,
                packageName,
                plan.targetTypefaceId,
                store
            )
        }
        if (viewportInstallIntent.routes.getValue("display").selected) {
            DisplayHooks(routeRegistration).installDisplayHooks(packageName, store)
        }
        if (viewportInstallIntent.routes.getValue("windowMetrics").selected) {
            DisplayHooks(routeRegistration).installWindowMetricsHook()
        }
        if (FontApplyMode.FIELD_REWRITE.equals(FontApplyMode.normalize(plan.targetFontMode))) {
            FieldRewriteHooks(routeRegistration).installFontFieldRewriteHooks(
                packageName,
                store
            )
        }
    }

    private fun createLegacyStore(packageName: String?, processName: String?): DpisConfigStore {
        if (packageName != null && packageName.equals(processName)) {
            return XSharedPreferencesConfigStoreFactory.createMainProcess(packageName)
        }
        return XSharedPreferencesConfigStoreFactory.create(packageName)
    }

    private fun installSystemHooks(registration: Xposed82HookRegistration) {
        try {
            SystemServerHooks.install(registration)
            debug("legacy system_server hooks installed")
        } catch (throwable: Throwable) {
            error(
                ("legacy system_server hooks failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    private fun installTypefaceHooks(
        registration: Xposed82HookRegistration,
        packageName: String?,
        targetTypefaceId: String?,
        store: DpisConfigStore?
    ) {
        try {
            TypefaceHooks.install(
                registration,
                packageName,
                targetTypefaceId,
                store,
                XSharedPreferencesConfigStoreFactory.createFontLibrary()
            )
        } catch (throwable: Throwable) {
            error(
                ("legacy typeface override hook failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    private fun emitDiagnosticSessionDiscovery(packageName: String?, processName: String?) {
        RuntimeBridgeEvents.setBridgeSink(XposedBridge::log)
        RuntimeBridgeEvents.emitSessionDiscovery(packageName, processName)
    }
}
