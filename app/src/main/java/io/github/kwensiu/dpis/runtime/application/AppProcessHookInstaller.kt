package io.github.kwensiu.dpis.runtime.application

import io.github.kwensiu.dpis.runtime.installation.ViewportInstallIntent

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.ModulePackagePlan
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.DebugFontOverride
import io.github.kwensiu.dpis.runtime.font.HyperOsFlutterFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.TypefaceOverrideHookInstaller
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilitiesResolver
import io.github.kwensiu.dpis.runtime.installation.HookPlanRunner
import io.github.kwensiu.dpis.runtime.probe.DebugPackageOverride
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.probe.RuntimeDiagnosticLogFingerprint
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.viewport.AppProcessViewportStateSeeder
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord

object AppProcessHookInstaller {
    private const val PROP_FORCE_FLUTTER_SETTINGS_PACKAGE =
        "debug.dpis.font.force_flutter_settings_package"
    private const val PROP_FLUTTER_SETTINGS_ONLY_PACKAGE =
        "debug.dpis.font.flutter_settings_only_package"
    private const val PROP_DISABLE_TEXTVIEW_ABSOLUTE_REWRITE_PACKAGE =
        "debug.dpis.font.disable_textview_absolute_rewrite_package"
    private const val PROP_DISABLE_ACTIVITY_THREAD_PACKAGE =
        "debug.dpis.font.disable_activity_thread_package"

    @JvmStatic
    @Throws(Throwable::class)
    fun install(
        xposed: HookBackend,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        packagePlan: ModulePackagePlan,
        executionPlan: HookExecutionPlan,
        viewportInstallIntent: ViewportInstallIntent,
        apiCapabilities: HookCapabilities,
        classLoader: ClassLoader?,
        openFontLibrary: () -> LibraryStore,
    ) {
        val packageName = packagePlan.packageName
        val plan = executionPlan
        val runtimePolicy = requireNotNull(policy)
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
        if (packagePlan.typefaceActive) {
            val fontLibrary = openFontLibraryForPackage(packageName, openFontLibrary)
            if (fontLibrary != null) {
                installTypefaceHooks(
                    xposed,
                    packageName,
                    store,
                    packagePlan.targetTypefaceId,
                ) { fontLibrary }
            }
            HyperOsFlutterFontHookInstaller.installTypefaceProbe(
                xposed,
                packageName,
                packagePlan.targetTypefaceId,
                fontLibrary,
            )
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
            viewportInstallIntent,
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
    fun isDebugPropertyPackageMatchForTest(
        propertyName: String?,
        packageName: String?,
        propertyValue: String?,
    ): Boolean {
        return DebugPackageOverride.matchesForTest(propertyName, packageName, propertyValue)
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
        openFontLibrary: () -> LibraryStore,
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

    // Opening remote font storage must not prevent unrelated hooks from installing.
    @Suppress("TooGenericExceptionCaught")
    private fun openFontLibraryForPackage(
        packageName: String?,
        openFontLibrary: () -> LibraryStore,
    ): LibraryStore? =
        try {
            openFontLibrary()
        } catch (exception: Exception) {
            DpisLog.e("failed to open font library: package=$packageName", exception)
            null
        }

    private fun isDebugPropertyPackageMatch(propertyName: String, packageName: String?): Boolean {
        return DebugPackageOverride.matches(propertyName, packageName)
    }
}
