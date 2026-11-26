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
import com.dpis.module.runtime.display.LegacyDisplayHooks
import com.dpis.module.runtime.font.LegacyFieldRewriteHooks
import com.dpis.module.runtime.font.LegacyTypefaceHooks
import com.dpis.module.runtime.legacy.LegacyAppRoutes
import com.dpis.module.runtime.legacy.LegacyConfigStoreFactory
import com.dpis.module.runtime.legacy.LegacyHookLog.debug
import com.dpis.module.runtime.legacy.LegacyHookLog.error
import com.dpis.module.runtime.legacy.LegacyHookRegistration
import com.dpis.module.runtime.lifecycle.LegacySelfActivation
import com.dpis.module.runtime.resources.LegacyResourceReadHooks
import com.dpis.module.runtime.resources.LegacyResourceWriteHooks
import com.dpis.module.runtime.systemserver.HostProcess
import com.dpis.module.runtime.systemserver.LegacySystemHooks
import com.highcapable.yukihookapi.hook.param.PackageParam
import de.robv.android.xposed.XposedBridge

internal class LegacyRuntime {
    fun onZygote() {
        DpisLog.setLoggingEnabled(LegacyConfigStoreFactory.create().isGlobalLogEnabled())
        debug("legacy initZygote")
        installSystemHooks(LegacyHookRegistration())
    }

    fun onPackageLoaded(param: PackageParam) {
        val registration = LegacyHookRegistration()
        val packageName: String = param.packageName
        LegacySelfActivation.markIfSelfPackage(
            packageName,
            param.hostClassLoader,
            "legacy-handle-load-package",
        ) { registration }
        if (HostProcess.isSystemServer(param.processName, packageName)) {
            DpisLog.setLoggingEnabled(LegacyConfigStoreFactory.create().isGlobalLogEnabled())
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
        if (LegacyAppRoutes.handleLoadPackage(registration, param)) {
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
            LegacyResourceWriteHooks(registration).installResourcesImplHook(packageName, store)
            LegacyResourceWriteHooks(registration).installResourcesManagerHook(
                packageName,
                store
            )
            if (executionPlan.resourcesReadHooksEnabled) {
                LegacyResourceReadHooks(registration).installResourcesReadHooks(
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
            LegacyDisplayHooks(registration).installDisplayHooks(packageName, store)
            LegacyDisplayHooks(registration).installWindowMetricsHook()
        }
        if (FontApplyMode.FIELD_REWRITE.equals(FontApplyMode.normalize(plan.targetFontMode))) {
            LegacyFieldRewriteHooks(registration).installFontFieldRewriteHooks(
                packageName,
                store
            )
        }
    }

    private fun createLegacyStore(packageName: String?, processName: String?): DpisConfigStore {
        if (packageName != null && packageName.equals(processName)) {
            return LegacyConfigStoreFactory.createMainProcess(packageName)
        }
        return LegacyConfigStoreFactory.create(packageName)
    }

    private fun shouldSuppressSecondaryProcessViewport(
        processName: String?,
        plan: ModulePackagePlan?
    ): Boolean {
        return !(processName == null || processName.isBlank() || plan == null || plan.packageName == null || plan.packageName.isBlank()) && !processName.equals(plan.packageName) && !processName.startsWith(plan.packageName + ":") && plan.viewportEnabled
    }

    private fun installSystemHooks(registration: LegacyHookRegistration) {
        try {
            LegacySystemHooks.install(registration)
            debug("legacy system_server hooks installed")
        } catch (throwable: Throwable) {
            error(
                ("legacy system_server hooks failed: "
                        + throwable.javaClass.name + ": " + throwable.message)
            )
        }
    }

    private fun installTypefaceHooks(
        registration: LegacyHookRegistration,
        packageName: String?,
        targetTypefaceId: String?,
        store: DpisConfigStore?
    ) {
        try {
            LegacyTypefaceHooks.install(
                registration,
                packageName,
                targetTypefaceId,
                store,
                LegacyConfigStoreFactory.createFontLibrary()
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
