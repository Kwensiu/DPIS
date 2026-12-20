package io.github.kwensiu.dpis.runtime.resources.manager

import android.content.res.Configuration
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.probe.DebugPackageOverride
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportLaneResolver
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.viewport.ViewportResolvedTarget
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState

internal object ResourcesKeyOverrides {
    private const val PROP_DISABLE_VIEWPORT_RESOURCES_MANAGER_KEY_PACKAGE =
        "debug.dpis.viewport.disable_resources_manager_key_package"

    fun maybeApplyKeyOverride(
        resourcesManager: Any?,
        key: Any?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        viewportHandlingEnabled: Boolean = true,
    ) {
        var store = store
        var packageName = packageName
        packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(store, packageName)
        store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(store, packageName)
        val route = ResourcesManagerConfiguration.managerViewportRoute(packageName, store, policy)
        if (!ResourcesManagerConfiguration.shouldApplyManagerConfigProjection(
                viewportHandlingEnabled,
                route,
            )
        ) return
        if (resourcesManager == null || key == null) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_key_override",
                "missing_resources_manager_or_key",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=missing_resources_manager_or_key"),
            )
            return
        }
        if (DebugPackageOverride.matches(
                PROP_DISABLE_VIEWPORT_RESOURCES_MANAGER_KEY_PACKAGE, packageName,
            )
        ) {
            ResourcesManagerDiagnostics.logIfChanged(
                packageName + ":ResourcesManagerKey(" + sourceTag + "):debug-skip",
                ("ResourcesManagerKey(" + sourceTag
                        + ") skipped by debug property for " + packageName),
            )
            return
        }
        val override = ResourceCreationInputs.readField(key, "mOverrideConfiguration")
        if (override !is Configuration) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_key_override",
                "missing_override_configuration",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=missing_override_configuration"),
            )
            return
        }
        val baseConfig = ResourceCreationInputs.readResourcesManagerConfiguration(resourcesManager)
        if (baseConfig == null) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_key_override",
                "missing_base_configuration",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=missing_base_configuration"),
            )
            return
        }
        if (!shouldReplaceResourcesKeyOverride(override, baseConfig)) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_key_override",
                "preserve_existing_override",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=preserve_existing_override")
            )
            return
        }
        val targetConfig = Configuration()
        val sourceConfig = if (isEffectivelyEmpty(override)) baseConfig else override
        val managerGeneration = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
        val sourceResolution = if (route.owner == RuntimeOwner.APP_PROCESS) {
            if (managerGeneration == null) {
                ResourcesManagerDiagnostics.recordViewportSkip(
                    packageName,
                    "resources_manager_key_override",
                    "missing_identity_generation",
                    "source=ResourcesManagerKey($sourceTag), reason=app_process_identity_not_bound",
                )
                return
            }
            val routePackage = packageName
            val targetSpec =
                ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport?.targetSpec
                    ?: store?.getTargetViewportSpec(packageName)
                    ?: run {
                        ResourcesManagerDiagnostics.recordViewportSkip(
                            packageName,
                            "resources_manager_key_override",
                            "missing_target_spec",
                            "source=ResourcesManagerKey($sourceTag), reason=missing_target_spec",
                        )
                        return
                    }
            val published = VirtualDisplayState.findDisplayRecordForTarget(
                routePackage,
                targetSpec,
                includeSystemServer = false,
                routeGeneration = managerGeneration,
            ) ?: run {
                ResourcesManagerDiagnostics.recordViewportSkip(
                    packageName,
                    "resources_manager_key_override",
                    "missing_published_display_result",
                    "source=ResourcesManagerKey($sourceTag), reason=app_process_display_miss",
                )
                return
            }
            ViewportTargetResolution.fromAppProcessBorrowRecord(published)

        } else {
            TargetViewportWidthResolver.resolve(
                store,
                packageName,
                ViewportSourceSnapshot.fromConfiguration(
                    ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER,
                    sourceConfig,
                    null,
                ),
            )
        }
        val lane = ResourcesManagerConfiguration.configurationLane(
            packageName,
            sourceConfig,
            store,
            policy
        )
        val windowScoped = lane == ViewportLaneResolver.Lane.WINDOW ||
                lane == ViewportLaneResolver.Lane.INSET_CONTENT ||
                ViewportConfigurationScope.isWindowScoped(sourceConfig) ||
                WindowBoundsState.matchesWindowConfiguration(packageName, sourceConfig) ||
                ResourcesManagerConfiguration.isLikelyWindowScopedRelativeConfiguration(
                    packageName,
                    sourceConfig,
                    sourceResolution
                )
        val configurationOverrideEnabled =
            ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
                packageName,
                ViewportModePolicy.shouldApplyConfigurationOverride(policy, store, packageName),
                windowScoped,
            )
        if (!configurationOverrideEnabled) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_key_override",
                "configuration_override_disabled",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=configuration_override_disabled")
            )
            return
        }
        if (!isEffectivelyEmpty(override)
            && shouldPreserveWindowLikeResourcesKeyOverride(
                sourceConfig, sourceResolution, packageName, sourceTag
            )
        ) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_key_override",
                "preserve_window_like_override",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=preserve_window_like_override")
            )
            return
        }
        copyViewportConfiguration(sourceConfig, targetConfig)
        targetConfig.fontScale = sourceConfig.fontScale
        ResourcesManagerConfiguration.applyResourceOverrides(
            targetConfig, store, packageName,
            "ResourcesManagerKey(" + sourceTag + ")", policy,
            viewportHandlingEnabled,
            key,
            managerGeneration,
        )
        if (!hasViewportOverride(targetConfig, sourceConfig)) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_key_override",
                "no_viewport_delta_after_resolution",
                ("source=ResourcesManagerKey(" + sourceTag
                        + "), reason=no_viewport_delta_after_resolution")
            )
            return
        }
        copyViewportConfiguration(targetConfig, override)
    }

    private fun isEffectivelyEmpty(config: Configuration?): Boolean {
        return config != null && config.screenWidthDp <= 0 && config.screenHeightDp <= 0 && config.smallestScreenWidthDp <= 0 && config.densityDpi <= 0
    }

    private fun shouldReplaceResourcesKeyOverride(
        overrideConfig: Configuration?,
        baseConfig: Configuration?
    ): Boolean {
        if (overrideConfig == null || baseConfig == null) {
            return false
        }
        if (isEffectivelyEmpty(overrideConfig)) {
            return true
        }
        val hasViewportFields =
            overrideConfig.screenWidthDp > 0 || overrideConfig.screenHeightDp > 0 || overrideConfig.smallestScreenWidthDp > 0 || overrideConfig.densityDpi > 0
        if (!hasViewportFields) {
            return true
        }
        val sameBounds = (overrideConfig.screenWidthDp <= 0
                || overrideConfig.screenWidthDp == baseConfig.screenWidthDp)
                && (overrideConfig.screenHeightDp <= 0
                || overrideConfig.screenHeightDp == baseConfig.screenHeightDp)
                && (overrideConfig.smallestScreenWidthDp <= 0
                || overrideConfig.smallestScreenWidthDp == baseConfig.smallestScreenWidthDp)
        val sameDensity = overrideConfig.densityDpi <= 0
                || overrideConfig.densityDpi == baseConfig.densityDpi
        return sameBounds && sameDensity
    }

    private fun shouldPreserveWindowLikeResourcesKeyOverride(
        sourceConfig: Configuration?,
        resolution: ViewportTargetResolution,
        packageName: String?,
        sourceTag: String,
    ): Boolean {
        if (sourceConfig == null || sourceConfig.screenWidthDp <= 0 || sourceConfig.screenHeightDp <= 0 || sourceConfig.smallestScreenWidthDp <= 0 || sourceConfig.densityDpi <= 0) {
            return false
        }
        if (resolution.record == null) {
            return false
        }
        val displayResult =
            ViewportResolvedTarget.viewportResult(resolution, false)
        if (displayResult == null || displayResult.widthDp <= 0 || displayResult.heightDp <= 0 || displayResult.smallestWidthDp <= 0 || displayResult.densityDpi <= 0) {
            return false
        }
        val targetWidthAndDensity =
            sourceConfig.screenWidthDp == displayResult.widthDp && sourceConfig.smallestScreenWidthDp == displayResult.smallestWidthDp && sourceConfig.densityDpi == displayResult.densityDpi
        val shorterThanDisplayTarget = sourceConfig.screenHeightDp < displayResult.heightDp
        if (!targetWidthAndDensity || !shorterThanDisplayTarget) {
            return false
        }
        val message = ("DPIS_VIEWPORT ResourcesManagerKey(" + sourceTag
                + ") preserve window-like key: package=" + packageName
                + ", source=" + ResourcesManagerDiagnostics.describeConfiguration(sourceConfig)
                + ", displayTarget=" + ResourcesManagerDiagnostics.describeViewportResult(
            displayResult
        ))
        ResourcesManagerDiagnostics.logIfChanged(
            packageName + ":" + sourceTag + ":preserve-window-like-key",
            message
        )
        return true
    }

    private fun hasViewportOverride(target: Configuration?, source: Configuration?): Boolean {
        return target != null && source != null && (target.screenWidthDp != source.screenWidthDp || target.screenHeightDp != source.screenHeightDp || target.smallestScreenWidthDp != source.smallestScreenWidthDp || target.densityDpi != source.densityDpi)
    }

    private fun copyViewportConfiguration(source: Configuration, target: Configuration) {
        target.screenWidthDp = source.screenWidthDp
        target.screenHeightDp = source.screenHeightDp
        target.smallestScreenWidthDp = source.smallestScreenWidthDp
        target.densityDpi = source.densityDpi
    }
}
