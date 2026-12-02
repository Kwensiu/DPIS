package com.dpis.module.entry

import com.dpis.module.config.ConfigSnapshot
import com.dpis.module.config.ConfigSnapshotLoader
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.ModulePackagePlan
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeBridgeEvents
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.font.FieldRewriteHooks
import com.dpis.module.runtime.font.TypefaceHooks
import com.dpis.module.runtime.legacy.WechatDpiRoute
import com.dpis.module.runtime.legacy.XSharedPreferencesConfigStoreFactory
import com.dpis.module.runtime.legacy.Xposed82HookRegistration
import com.dpis.module.runtime.legacy.XposedHookLog.debug
import com.dpis.module.runtime.legacy.XposedHookLog.error
import com.dpis.module.runtime.lifecycle.XposedSelfActivationInstaller
import com.dpis.module.runtime.resources.ResourceReadHooks
import com.dpis.module.runtime.resources.ResourceWriteHooks
import com.dpis.module.runtime.systemserver.HostProcess
import com.dpis.module.runtime.systemserver.SystemServerHooks
import com.dpis.module.viewport.platform.display.DisplayHooks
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
        var plan: ModulePackagePlan = ModulePackagePlan.resolve(snapshot, packageName)
        if (!plan.shouldInstallLegacyHooks()) {
            debug(
                ("legacy package skipped: package=" + packageName
                        + ", configuredPackages=" + snapshot.getConfiguredPackages())
            )
            return
        }
        if (shouldSuppressSecondaryProcessViewport(
                param.processName,
                plan
            )
        ) {
            debug(
                ("legacy secondary process viewport route suppressed: process="
                        + param.processName + ", package=" + packageName
                        + ", viewportMode=" + plan.targetViewportMode)
            )
            plan = plan.withoutViewportRoute()
            if (!plan.shouldInstallLegacyHooks()) {
                debug(
                    ("legacy package skipped after secondary process"
                            + " viewport suppression: package=" + packageName
                            + ", process=" + param.processName)
                )
                return
            }
        }
        debug(
            ("legacy package matched: package=" + packageName
                    + ", targetViewportSpec=" + plan.targetViewportSpec
                    + ", targetFontScalePercent=" + plan.targetFontScalePercent
                    + ", targetTypefaceId=" + plan.targetTypefaceId)
        )
        val executionPlan = plan.buildExecutionPlan(
            HookRuntimePolicy.fromStore(store),
            null,
        )
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            plan.targetViewportSpec,
            plan.targetViewportMode,
            plan.targetFontScalePercent,
            plan.targetFontMode,
            plan.viewportEnabled,
            store.isSystemServerHooksEnabled(),
        )
        val resourceHooksNeeded = plan.viewportEnabled
                || (plan.fontScaleActive && FontApplyMode.isEnabled(plan.targetFontMode))
        if (resourceHooksNeeded) {
            ResourceWriteHooks(registration).installResourcesImplHook(
                packageName,
                store,
                executionPlan.viewportEnabled,
            )
            ResourceWriteHooks(registration).installResourcesManagerHook(
                packageName,
                store,
                executionPlan.viewportEnabled,
            )
            if (executionPlan.resourcesReadHooksEnabled) {
                ResourceReadHooks(registration).installResourcesReadHooks(
                    packageName,
                    store,
                    executionPlan.resourcesReadPolicy,
                )
            }
        }
        if (plan.typefaceEnabled) {
            installTypefaceHooks(
                registration,
                packageName,
                plan.targetTypefaceId,
                store
            )
        }
        if (plan.viewportEnabled) {
            DisplayHooks(registration).installDisplayHooks(packageName, store)
            DisplayHooks(registration).installWindowMetricsHook()
        }
        if (FontApplyMode.FIELD_REWRITE.equals(FontApplyMode.normalize(plan.targetFontMode))) {
            FieldRewriteHooks(registration).installFontFieldRewriteHooks(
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

    private fun shouldSuppressSecondaryProcessViewport(
        processName: String?,
        plan: ModulePackagePlan?
    ): Boolean {
        return !(processName == null || processName.isBlank() || plan == null || plan.packageName == null || plan.packageName.isBlank()) && !processName.equals(plan.packageName) && !processName.startsWith(plan.packageName + ":") && plan.viewportEnabled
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
