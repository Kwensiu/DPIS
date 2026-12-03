package com.dpis.module.runtime.application


import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.ModulePackagePlan
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.fonts.FontLibraryStore
import com.dpis.module.fonts.hookdomain.FontHookArbitration
import com.dpis.module.hooks.FontMode
import com.dpis.module.hooks.HookExecutionPlan
import com.dpis.module.hooks.HookExecutionPlanner
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.font.DebugFontOverride
import com.dpis.module.runtime.font.HyperOsFlutterFontHookInstaller
import com.dpis.module.runtime.font.TypefaceOverrideHookInstaller
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.HookCapabilities
import com.dpis.module.runtime.hooks.HookCapabilitiesResolver
import com.dpis.module.runtime.planning.HookPlanRunner
import com.dpis.module.runtime.probe.DebugPackageOverride
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.probe.RuntimeDiagnosticLogFingerprint
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.AppProcessViewportStateSeeder
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeRecord

object AppProcessHookInstaller {
    private const val PROP_FORCE_FLUTTER_SETTINGS_PACKAGE =
        "debug.dpis.font.force_flutter_settings_package"
    private const val PROP_FLUTTER_SETTINGS_ONLY_PACKAGE =
        "debug.dpis.font.flutter_settings_only_package"
    private const val PROP_DISABLE_TEXTVIEW_ABSOLUTE_REWRITE_PACKAGE =
        "debug.dpis.font.disable_textview_absolute_rewrite_package"
    private const val PROP_DISABLE_ACTIVITY_THREAD_PACKAGE =
        "debug.dpis.font.disable_activity_thread_package"
    class FontHookPlan(
        @JvmField val emulationEnabled: Boolean,
        @JvmField val fieldRewriteEnabled: Boolean,
    )

    @JvmStatic
    @Throws(Throwable::class)
    fun install(
        xposed: HookBackend,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        packagePlan: ModulePackagePlan,
        apiCapabilities: HookCapabilities,
        classLoader: ClassLoader?,
        openFontLibrary: () -> FontLibraryStore,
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
            installTypefaceHooks(xposed, packageName, store, packagePlan.targetTypefaceId, openFontLibrary)
            HyperOsFlutterFontHookInstaller.installTypefaceProbe(xposed, packageName, store)
        }
        if (plan.viewportEnabled) {
            val runtimeViewport = runtimeSnapshot?.viewport
            if (runtimeSnapshot == null || runtimeViewport == null) {
                DpisLog.w(
                    "DPIS_VIEWPORT app baseline seed skipped: missing runtime route snapshot, package=$packageName",
                )
            } else if (runtimeViewport.appProcessProjectionCandidate) {
                // Only a frozen route that still owns the app-process projection may
                // publish a baseline. An unresolved AUTO route keeps its fallback open;
                // an explicit SYSTEM route waits for proven system ownership.
                AppProcessViewportStateSeeder.seedDisplayBaseline(
                    packageName,
                    packagePlan.targetViewportSpec,
                    packagePlan.targetViewportMode,
                    runtimePolicy.systemServerHooksEnabled,
                    runtimeSnapshot.generation,
                )
            }
        }
        // A system-owned route publishes no app-process record here. Its source
        // baseline is registered from the first usable resources callback instead,
        // because the process configuration does not exist yet at install time.
        WebApkRuntimeOwnerBridge.installLifecycleHooks(xposed, packageName, apiCapabilities)
        HookPlanRunner.run(
            xposed,
            packageName,
            store,
            policy,
            plan,
            apiCapabilities,
            classLoader,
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
    fun installTypefaceHooks(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        targetTypefaceId: String?,
        openFontLibrary: () -> FontLibraryStore,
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
                openFontLibrary(),
                HookCapabilitiesResolver.fromBackend(xposed),
            )
        } catch (throwable: Throwable) {
            DpisLog.e("failed to install typeface hooks: package=$packageName", throwable)
        }
    }

    private fun isDebugPropertyPackageMatch(propertyName: String, packageName: String?): Boolean {
        return DebugPackageOverride.matches(propertyName, packageName)
    }
}
