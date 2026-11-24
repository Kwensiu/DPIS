package com.dpis.module.runtime.application

import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.ModulePackagePlan
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.fonts.hookdomain.FontHookArbitration
import com.dpis.module.hooks.FontMode
import com.dpis.module.hooks.HookExecutionPlan
import com.dpis.module.hooks.HookExecutionPlanner
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.ConfigStoreFactory
import com.dpis.module.runtime.display.DisplayHookInstaller
import com.dpis.module.runtime.font.ActivityThreadFontHookInstaller
import com.dpis.module.runtime.font.ComposeFontRuntimeDiagnosticsInstaller
import com.dpis.module.runtime.font.DebugFontOverride
import com.dpis.module.runtime.font.FlutterSettingsFontHookInstaller
import com.dpis.module.runtime.font.ForceTextSizeHookInstaller
import com.dpis.module.runtime.font.HyperOsFlutterFontHookInstaller
import com.dpis.module.runtime.font.TypefaceOverrideHookInstaller
import com.dpis.module.runtime.font.WebViewFontHookInstaller
import com.dpis.module.runtime.hookapi.ModernApiCapabilities
import com.dpis.module.runtime.hookapi.ModernApiCapabilitiesResolver
import com.dpis.module.runtime.probe.DebugPackageOverride
import com.dpis.module.runtime.probe.RuntimeDiagnosticLogFingerprint
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.resources.ResourcesImplHookInstaller
import com.dpis.module.runtime.resources.ResourcesManagerHookInstaller
import com.dpis.module.runtime.resources.ResourcesProbeHookInstaller
import com.dpis.module.runtime.resources.ResourcesReadHookInstaller
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.runtime.window.ViewRootProbeHookInstaller
import com.dpis.module.runtime.window.WindowManagerProbeHookInstaller
import com.dpis.module.runtime.window.WindowMetricsHookInstaller
import com.dpis.module.runtime.window.WindowSessionProbeHookInstaller
import com.dpis.module.viewport.AppProcessViewportStateSeeder
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import io.github.libxposed.api.XposedInterface

object AppProcessHookInstaller {
    private const val PROP_FORCE_FLUTTER_SETTINGS_PACKAGE =
        "debug.dpis.font.force_flutter_settings_package"
    private const val PROP_FLUTTER_SETTINGS_ONLY_PACKAGE =
        "debug.dpis.font.flutter_settings_only_package"
    private const val PROP_DISABLE_TEXTVIEW_ABSOLUTE_REWRITE_PACKAGE =
        "debug.dpis.font.disable_textview_absolute_rewrite_package"
    private const val PROP_DISABLE_ACTIVITY_THREAD_PACKAGE =
        "debug.dpis.font.disable_activity_thread_package"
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
    class FontHookPlan(
        @JvmField val emulationEnabled: Boolean,
        @JvmField val fieldRewriteEnabled: Boolean,
    )

    @JvmStatic
    @Throws(Throwable::class)
    fun install(
        xposed: XposedInterface,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        packagePlan: ModulePackagePlan,
        apiCapabilities: ModernApiCapabilities,
        classLoader: ClassLoader? = null,
    ) {
        val packageName = packagePlan.packageName
        val debugOverride = resolveDebugFontOverrideForPackage(packageName)
        val runtimePolicy = policy
        val plan = packagePlan.buildExecutionPlan(requireNotNull(runtimePolicy), debugOverride)
        val confirmedSystemViewportOwnership =
            hasConfirmedSystemViewportOwnership(packageName, store, policy, plan)
        val runtimeSnapshot = ProcessRuntimeSnapshotRegistry.install(
            packageName,
            packagePlan.targetViewportSpec,
            packagePlan.targetFontScalePercent,
            plan,
            confirmedSystemViewportOwnership,
        )
        DpisLog.i(
            "DPIS_FONT app hook plan: package=" + packageName +
                    ", " + RuntimeDiagnosticLogFingerprint.field() +
                    ", fontScaleActive=" + packagePlan.fontScaleActive +
                    ", fontMode=" + packagePlan.targetFontMode +
                    ", resolvedFontMode=" + plan.resolvedFontMode +
                    ", resolvedViewportMode=" + plan.resolvedViewportMode +
                    ", runtimeGeneration=" + runtimeSnapshot?.generation +
                    ", viewportOwner=" + runtimeSnapshot?.viewport?.owner +
                    ", fontConfigOwner=" + runtimeSnapshot?.font?.configurationOwner +
                    ", domain=" + plan.fontDomainPlan.reason +
                    ", flutterSettings=" + plan.flutterSettingsEnabled +
                    ", hyperOsNativeFlutter=" + plan.hyperOsNativeFlutterEnabled +
                    ", debugForceFlutterSettings=" + plan.debugForceFlutterSettings +
                    ", debugFlutterSettingsOnly=" + plan.debugFlutterSettingsOnly +
                    ", debugDisableTextViewAbsoluteRewrite=" + plan.debugDisableTextViewAbsoluteRewrite +
                    ", debugDisableActivityThreadFont=" + plan.debugDisableActivityThreadFont +
                    ", hookDomains=" + plan.hookDomains +
                    ", hookDomainSource=" + plan.hookDomainSource +
                    ", builtinDomains=" + plan.builtinDomains +
                    ", unknownCustomDomains=" + plan.unknownCustomDomains +
                    ", reason={" + plan.reason.formatForLog() + "}",
        )
        if (packagePlan.typefaceEnabled) {
            installTypefaceHooks(xposed, packageName, store, packagePlan.targetTypefaceId)
            HyperOsFlutterFontHookInstaller.installTypefaceProbe(xposed, packageName, store)
        }
        if (plan.viewportEnabled && !confirmedSystemViewportOwnership) {
            AppProcessViewportStateSeeder.seedDisplayBaseline(
                packageName,
                packagePlan.targetViewportSpec,
                packagePlan.targetViewportMode,
                runtimePolicy.systemServerHooksEnabled,
                runtimeSnapshot?.generation ?: 0L,
            )
        }
        // A system-owned route publishes no app-process record here. Its source
        // baseline is registered from the first usable resources callback instead,
        // because the process configuration does not exist yet at install time.
        WebApkRuntimeOwnerBridge.installLifecycleHooks(xposed, packageName, apiCapabilities)
        installFromPlan(
            xposed,
            packageName,
            store,
            policy,
            plan,
            apiCapabilities,
        )
        if (plan.probeHooksRequested) {
            DpisLog.i(
                "hooks installed (full): viewportEnabled=" + plan.viewportEnabled +
                        ", viewportMode=" + packagePlan.targetViewportMode +
                        ", fontMode=" + packagePlan.targetFontMode + " for " + packageName,
            )
            return
        }
        DpisLog.i(
            "hooks installed (" + plan.probeInstallMode + "): viewportEnabled=" + plan.viewportEnabled +
                    ", viewportMode=" + packagePlan.targetViewportMode +
                    ", fontMode=" + packagePlan.targetFontMode +
                    ", fontDomainPlan=" + plan.fontDomainPlan.reason +
                    ", resourcesFont=" + plan.fontDomainPlan.resourcesFontEnabled +
                    ", textViewSpRewrite=" + plan.fontDomainPlan.textViewSpRewriteEnabled +
                    ", textViewAbsoluteRewrite=" + plan.fontDomainPlan.textViewAbsoluteRewriteEnabled +
                    ", textViewCurrentPxFallback=" + plan.fontDomainPlan.textViewCurrentPxFallbackEnabled +
                    ", paintFallback=" + plan.fontDomainPlan.paintFallbackEnabled +
                    ", flutterSettings=" + plan.fontDomainPlan.flutterSettingsEnabled +
                    ", hyperOsNativeFlutter=" + plan.fontDomainPlan.hyperOsNativeFlutterEnabled +
                    ", genericNativeFlutter=" + plan.fontDomainPlan.genericNativeFlutterEnabled +
                    ", hookDomains=" + plan.hookDomains +
                    ", hookDomainSource=" + plan.hookDomainSource +
                    ", builtinDomains=" + plan.builtinDomains +
                    ", unknownCustomDomains=" + plan.unknownCustomDomains +
                    ", debugForceFlutterSettings=" + plan.debugForceFlutterSettings +
                    ", debugFlutterSettingsOnly=" + plan.debugFlutterSettingsOnly +
                    ", debugDisableTextViewAbsoluteRewrite=" + plan.debugDisableTextViewAbsoluteRewrite +
                    ", debugDisableActivityThreadFont=" + plan.debugDisableActivityThreadFont +
                    " for " + packageName,
        )
    }

    @JvmStatic
    fun shouldInstallProbeHooks(policy: HookRuntimePolicy?): Boolean {
        return policy != null && policy.probeHooksEnabled
    }

    @JvmStatic
    fun resolveProbeInstallMode(policy: HookRuntimePolicy?): String {
        return HookExecutionPlanner.resolveProbeInstallMode(policy)
    }

    @JvmStatic
    fun resolveViewportHookEnabled(
        policy: HookRuntimePolicy?,
        viewportConfigured: Boolean,
        viewportMode: String?,
    ): Boolean {
        return HookExecutionPlanner.resolveViewportHookEnabled(
            policy,
            viewportConfigured,
            viewportMode,
        )
    }

    @JvmStatic
    fun resolveFontDomainPlan(fontHookPlan: FontHookPlan?): FontHookArbitration.FontDomainPlan {
        return resolveFontDomainPlan(fontHookPlan, false)
    }

    @JvmStatic
    fun resolveFontDomainPlan(
        fontHookPlan: FontHookPlan?,
        hyperOsNativeFlutterEnabled: Boolean,
    ): FontHookArbitration.FontDomainPlan {
        return resolveFontDomainPlan(fontHookPlan, false, hyperOsNativeFlutterEnabled)
    }

    @JvmStatic
    fun resolveFontDomainPlan(
        fontHookPlan: FontHookPlan?,
        flutterSettingsEnabled: Boolean,
        hyperOsNativeFlutterEnabled: Boolean,
    ): FontHookArbitration.FontDomainPlan {
        return FontHookArbitration.resolveDomainPlan(
            fontHookPlan != null &&
                    (fontHookPlan.emulationEnabled || fontHookPlan.fieldRewriteEnabled),
            fontHookPlan != null && fontHookPlan.fieldRewriteEnabled,
            flutterSettingsEnabled,
            hyperOsNativeFlutterEnabled,
        )
    }

    @JvmStatic
    fun resolveResourcesHooksEnabled(
        viewportEnabled: Boolean,
        fontHookPlan: FontHookPlan?,
        domainPlan: FontHookArbitration.FontDomainPlan?,
    ): Boolean {
        return viewportEnabled ||
                (fontHookPlan != null && fontHookPlan.emulationEnabled) ||
                (domainPlan != null && domainPlan.resourcesFontEnabled)
    }

    @JvmStatic
    fun isDebugPropertyPackageMatchForTest(
        propertyName: String?,
        packageName: String?,
        propertyValue: String?,
    ): Boolean {
        return DebugPackageOverride.matchesForTest(propertyName, packageName, propertyValue)
    }

    @JvmStatic
    fun resolveFontHookPlan(
        policy: HookRuntimePolicy?,
        fontScaleActive: Boolean,
        fontMode: String?,
    ): FontHookPlan {
        val resolved = HookExecutionPlanner.resolveFontMode(policy, fontScaleActive, fontMode)
        return FontHookPlan(
            resolved == FontMode.EMULATION,
            resolved == FontMode.FIELD_REWRITE,
        )
    }

    @JvmStatic
    fun resolveDebugFontOverrideForPackage(packageName: String?): DebugFontOverride {
        val debugFlutterSettingsOnly = isDebugPropertyPackageMatch(
            PROP_FLUTTER_SETTINGS_ONLY_PACKAGE,
            packageName,
        )
        val debugForceFlutterSettings = debugFlutterSettingsOnly ||
                isDebugPropertyPackageMatch(PROP_FORCE_FLUTTER_SETTINGS_PACKAGE, packageName)
        val disableTextViewAbsoluteRewrite = isDebugPropertyPackageMatch(
            PROP_DISABLE_TEXTVIEW_ABSOLUTE_REWRITE_PACKAGE,
            packageName,
        )
        val disableActivityThreadFont = isDebugPropertyPackageMatch(
            PROP_DISABLE_ACTIVITY_THREAD_PACKAGE,
            packageName,
        )
        return DebugFontOverride.of(
            debugForceFlutterSettings,
            debugFlutterSettingsOnly,
            disableTextViewAbsoluteRewrite,
            disableActivityThreadFont,
        )
    }

    private fun installFromPlan(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        plan: HookExecutionPlan,
        apiCapabilities: ModernApiCapabilities,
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
                ResourcesManagerHookInstaller.install(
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
                ResourcesReadHookInstaller.install(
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
        if (plan.resourcesProbeEnabled) {
            ResourcesProbeHookInstaller.install(xposed, packageName, store, policy)
        }
        if (plan.viewportProbeEnabled) {
            WindowManagerProbeHookInstaller.install(xposed, packageName)
            WindowSessionProbeHookInstaller.install(xposed)
            ViewRootProbeHookInstaller.install(xposed, packageName)
        }
    }

    @JvmStatic
    fun shouldKeepConfirmedSystemViewportHooksForTest(
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        plan: HookExecutionPlan?,
    ): Boolean = hasConfirmedSystemViewportOwnership(packageName, store, policy, plan)

    private fun hasConfirmedSystemViewportOwnership(
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        plan: HookExecutionPlan?,
    ): Boolean {
        if (packageName.isNullOrBlank() || store == null || plan == null ||
            plan.resolvedViewportMode != ViewportApplyMode.SYSTEM ||
            !(policy?.systemServerHooksEnabled ?: true)
        ) {
            return false
        }
        val targetSpec = store.getTargetViewportSpec(packageName)
        if (!targetSpec.isEnabled()) return false
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            targetSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        val record = marker.record
        return marker.hit && record != null &&
            record.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
            record.resultWidthDp > 0 && record.resultHeightDp > 0 &&
            record.resultDensityDpi > 0
    }

    @JvmStatic
    fun shouldInstallAppProcessViewportSupplementHooksForTest(plan: HookExecutionPlan?): Boolean {
        return shouldInstallAppProcessViewportHooks(plan)
    }

    @JvmStatic
    fun shouldInstallAppProcessViewportObservationHooksForTest(
        plan: HookExecutionPlan?,
        packageName: String?,
    ): Boolean = shouldInstallAppProcessViewportObservationHooks(plan, packageName)

    @JvmStatic
    fun shouldInstallDisplayMetricsHooksForTest(plan: HookExecutionPlan?): Boolean {
        return shouldInstallAppProcessViewportHooks(plan)
    }

    @JvmStatic
    fun shouldInstallCompatDisplayDensityHooksForTest(plan: HookExecutionPlan?): Boolean =
        shouldInstallCompatDisplayDensityHooks(plan)

    @JvmStatic
    fun shouldInstallResourcesManagerHooksForTest(plan: HookExecutionPlan?): Boolean =
        plan?.resourcesHooksEnabled == true

    private fun shouldInstallCompatDisplayDensityHooks(plan: HookExecutionPlan?): Boolean =
        plan != null && plan.viewportEnabled && plan.resolvedViewportMode == ViewportApplyMode.COMPAT

    @JvmStatic
    fun shouldInstallResourcesImplHookForTest(plan: HookExecutionPlan?): Boolean {
        return shouldInstallResourcesImplHook(plan)
    }

    private fun shouldInstallAppProcessViewportHooks(plan: HookExecutionPlan?): Boolean {
        return plan != null &&
            plan.viewportEnabled &&
            plan.resolvedViewportMode == ViewportApplyMode.SYSTEM
    }

    private fun shouldInstallAppProcessViewportObservationHooks(
        plan: HookExecutionPlan?,
        packageName: String?,
    ): Boolean = !isViewportDisplaySupplementDisabled(packageName) &&
        shouldInstallAppProcessViewportHooks(plan)

    private fun shouldInstallResourcesImplHook(plan: HookExecutionPlan?): Boolean {
        return plan != null && (plan.resourcesWriteHooksEnabled || plan.resourcesImplHookEnabled)
    }

    private fun isViewportDisplaySupplementDisabled(packageName: String?): Boolean {
        return isDebugPropertyPackageMatch(
            PROP_DISABLE_VIEWPORT_DISPLAY_SUPPLEMENT_PACKAGE,
            packageName,
        )
    }

    @JvmStatic
    fun installTypefaceHooks(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore?,
        targetTypefaceId: String?,
    ) {
        try {
            DpisLog.i(
                "DPIS_FONT_STYLE install requested: package=$packageName, targetTypefaceId=$targetTypefaceId",
            )
            TypefaceOverrideHookInstaller.install(
                xposed,
                requireNotNull(packageName),
                targetTypefaceId,
                store,
                ConfigStoreFactory.createFontLibraryForXposedHost(xposed),
                ModernApiCapabilitiesResolver.fromXposed(xposed),
            )
        } catch (throwable: Throwable) {
            DpisLog.e("failed to install typeface hooks: package=$packageName", throwable)
        }
    }

    private fun isDebugPropertyPackageMatch(propertyName: String, packageName: String?): Boolean {
        return DebugPackageOverride.matches(propertyName, packageName)
    }
}
