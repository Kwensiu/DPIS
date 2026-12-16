package io.github.kwensiu.dpis.runtime.resources.read


import android.content.res.Configuration
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.RelativeViewportOwnership
import io.github.kwensiu.dpis.runtime.resources.ResourcesConfigurationReadReuse
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportResolvedTarget
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerProbe
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.VirtualDisplayPlan
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState

internal object ResourcesConfigurationRead {
    fun apply(
        resourceScope: Any?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        sourceTag: String,
        windowScopedOverride: Boolean?,
        viewportHandlingEnabled: Boolean = true,
        fontConfigurationOverrideEnabled: Boolean = true,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        allowDisplayDerivationForTest: Boolean = false,
    ) {
        var packageName = packageName
        var store = store
        packageName = WebApkRuntimeOwnerBridge.resolveEffectivePackage(store, packageName)
        store = WebApkRuntimeOwnerBridge.resolveEffectiveStore(store, packageName)
        if (config == null) {
            return
        }
        // System-emulation owns Configuration.fontScale through the launch and
        // Resources write routes. A read with both routes disabled is a pure
        // observation and must not enter the resources-font scheduler.
        if (!viewportHandlingEnabled && !fontConfigurationOverrideEnabled) {
            return
        }
        val fontScale = if (resourceScope is android.content.res.Resources) {
            FontScaleOverride.resolveForResourcesWithOwnerReuse(
                resourceScope, store, packageName, config.fontScale,
            )
        } else {
            FontScaleOverride.resolveForResources(
                resourceScope, store, packageName, config.fontScale,
            )
        }
        val fontScaleApplied = fontConfigurationOverrideEnabled
                && FontScaleOverride.applyToConfiguration(config, fontScale)
        if (!viewportHandlingEnabled) {
            if (fontScaleApplied) {
                ResourcesReadHooker.logIfChanged(
                    packageName + ":" + sourceTag + ":font-only",
                    ("DPIS_FONT " + sourceTag + " override: package=" + packageName
                            + ", fontScale "
                            + fontScale.original + " -> " + config.fontScale),
                )
            }
            return
        }
        val runtimeViewport = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport
        val systemServerOwnsThisConfiguration =
            runtimeViewport?.owner == RuntimeOwner.SYSTEM_SERVER &&
                    RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                        store,
                        packageName,
                        policy,
                        config
                    )
        val configurationOverrideEnabled =
            ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
                packageName,
                ViewportModePolicy.shouldApplyConfigurationOverride(
                    policy, store, packageName,
                ),
            ) || (runtimeViewport?.owner == RuntimeOwner.SYSTEM_SERVER && !systemServerOwnsThisConfiguration)
        if (configurationOverrideEnabled &&
            ResourcesConfigurationReadReuse.matches(
                resourceScope,
                packageName,
                config,
                fontScale.effective,
                viewportHandlingEnabled,
                fontConfigurationOverrideEnabled,
                policy,
            )
        ) {
            ResourcesReadHooker.recordConfigurationSkip(
                packageName,
                "stable_configuration_reused",
                "source=" + sourceTag + ", reason=stable_configuration_reused",
            )
            return
        }
        if (sourceTag.startsWith("ResourcesRead(getConfiguration)")
            && runtimeViewport?.owner != RuntimeOwner.SYSTEM_SERVER
            && AppProcessDensityProjection.shouldProbeSystemServerOwnership(
                store,
                packageName,
                policy,
            )
            && RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                policy,
                config
            )
        ) {
            ResourcesReadHooker.retainPublishedDisplay(
                store,
                packageName,
                config,
                "resources_read_configuration_override",
                sourceTag,
                "config",
            )
            ResourcesReadHooker.recordConfigurationSkip(
                packageName,
                "system_server_owns_relative_viewport",
                "source=" + sourceTag + ", reason=system_server_owns_relative_viewport",
            )
            if (fontScaleApplied) {
                ResourcesReadHooker.logIfChanged(
                    packageName + ":" + sourceTag + ":font-only",
                    ("DPIS_FONT " + sourceTag + " override: package=" + packageName
                            + ", fontScale " + fontScale.original + " -> " + config.fontScale),
                )
            }
            return
        }
        if (!ViewportConfigurationScope.isValidDisplayConfiguration(config)) {
            ResourcesReadHooker.logIfChanged(
                packageName + ":" + sourceTag + ":invalid-config",
                ("DPIS_VIEWPORT " + sourceTag + " skip: invalid display configuration"
                        + ", widthDp=" + config.screenWidthDp
                        + ", heightDp=" + config.screenHeightDp
                        + ", smallestWidthDp=" + config.smallestScreenWidthDp
                        + ", densityDpi=" + config.densityDpi
                        + ", fontScale=" + config.fontScale),
            )
            return
        }

        val originalWidthDp = config.screenWidthDp
        val originalHeightDp = config.screenHeightDp
        val originalSmallestWidthDp = config.smallestScreenWidthDp
        val originalDensityDpi = config.densityDpi

        val source = ViewportSourceSnapshot.fromConfiguration(
            ViewportSourceSnapshot.ORIGIN_RESOURCES_READ, config, null,
        ) ?: return
        val resolution =
            TargetViewportWidthResolver.resolve(store, packageName, source)
        val resolvedTargetViewportWidth = if (resolution.hasTarget()) {
            resolution.effectiveSmallestWidthDp
        } else {
            null
        }
        val windowScoped = if (windowScopedOverride != null) {
            windowScopedOverride
        } else {
            ViewportConfigurationScope.isWindowScoped(config)
                    || WindowBoundsState.matchesWindowConfiguration(packageName, config)
        }
        val identityDecision = (resourceScope as? android.content.res.Resources)?.let { resources ->
            ResourcesReadHooker.projectionDecisionFor(resources, packageName)
        }
        if (viewportHandlingEnabled && !windowScoped && identityDecision == null &&
            !allowDisplayDerivationForTest
        ) {
            ResourcesReadHooker.recordConfigurationSkip(
                packageName,
                "display_decision_miss_passthrough",
                "source=ResourcesRead(configuration), reason=display_decision_miss_passthrough",
            )
            return
        }
        val configurationMode = runtimeViewport?.mode
            ?: ViewportModePolicy.resolve(policy, store, packageName)
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation

        /**
         * WHY. An extent-only window output retains the source Configuration density, so
         * resolving its relative target again from that output multiplies the dp width twice.
         * WHAT. Compat WINDOW reads reuse this generation's settled target width while still
         * deriving height from the current physical window bounds.
         * WHEN TO OVERTURN. Remove this override when target resolution is proven to use the
         * immutable process-start baseline for an already-projected window Configuration.
         */
        val targetViewportWidth = if (
            windowScoped && ViewportApplyMode.COMPAT == ViewportApplyMode.normalize(
                configurationMode
            )
        ) {
            generation?.let { currentGeneration ->
                io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                    packageName,
                    currentGeneration,
                )?.smallestWidthDp
            } ?: resolvedTargetViewportWidth
        } else {
            resolvedTargetViewportWidth
        }
        if (targetViewportWidth != null && resolution.spec.isEnabled) {
            ViewportRuntimeMarkerProbe.observeAppProcessProbe(
                packageName, resolution.spec, sourceTag,
            )
        }
        val writeConfigurationDensity =
            ViewportModePolicy.shouldWriteTargetConfigurationDensity(configurationMode)
        val stableTarget =
            ViewportResolvedTarget.virtualDisplayResult(resolution, targetViewportWidth)
        val physicalWindowBounds = if (windowScoped) {
            physicalWindowBoundsForConfigurationRead(
                packageName,
                config,
                targetViewportWidth ?: 0,
                stableTarget,
                preserveConfigurationDensity = !writeConfigurationDensity,
            )
        } else {
            null
        }
        if (windowScoped && resolution.isAppProcessBorrowTarget) {
            if (physicalWindowBounds == null) {
                // Without physical bounds the existing configuration is the
                // only trustworthy window geometry; do not derive from a
                // display target that may belong to another resource scope.
                if (fontScaleApplied) {
                    ResourcesReadHooker.logIfChanged(
                        packageName + ":" + sourceTag + ":window-borrow-font-only",
                        ("DPIS_FONT " + sourceTag + " window borrow: package=" + packageName
                                + ", fontScale "
                                + fontScale.original + " -> " + config.fontScale),
                    )
                }
                return
            }
        }
        val resolvedRecordResult =
            ViewportResolvedTarget.viewportResult(resolution, windowScoped, config)
        val result = if (physicalWindowBounds != null) {
            ViewportOverride.deriveWindowScoped(
                config,
                if (targetViewportWidth != null) targetViewportWidth else 0,
                stableTarget,
                physicalWindowBounds.width,
                physicalWindowBounds.height,
            )
        } else if (resolvedRecordResult != null) {
            resolvedRecordResult
        } else {
            ViewportOverride.derive(
                config,
                if (targetViewportWidth != null) targetViewportWidth else 0,
                windowScoped,
                stableTarget,
            )
        }
        if (result == null) {
            if (fontScaleApplied) {
                ResourcesReadHooker.logIfChanged(
                    packageName + ":" + sourceTag + ":font-only",
                    ("DPIS_FONT " + sourceTag + " override: package=" + packageName
                            + ", fontScale "
                            + fontScale.original + " -> " + config.fontScale),
                )
            }
            return
        }

        val needsViewportUpdate =
            result.widthDp != originalWidthDp || result.heightDp != originalHeightDp ||
                    result.smallestWidthDp != originalSmallestWidthDp ||
                    (result.densityDpi > 0 && result.densityDpi != originalDensityDpi)
        val applyToConfiguration = ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
            packageName,
            ViewportModePolicy.shouldApplyConfigurationOverride(
                policy, store, packageName, resolution, needsViewportUpdate,
            ),
            windowScoped,
        )
        if (needsViewportUpdate) {
            if (applyToConfiguration) {
                ViewportOverride.apply(config, result, writeConfigurationDensity)
            }
        }

        val sharedResult = VirtualDisplayPlan.derivePublishableResult(
            originalWidthDp,
            originalHeightDp,
            originalSmallestWidthDp,
            originalDensityDpi,
            0,
            0,
            result.smallestWidthDp,
        )
        if (!windowScoped && !resolution.isAppProcessBorrowTarget && packageName != null && generation != null) {
            if (resolution.spec.isEnabled) {
                val existingSystemRecord = VirtualDisplayState.findBySignature(
                    packageName,
                    resolution.spec,
                    ViewportRuntimeMarkerBridge.configurationSignature(
                        result.widthDp,
                        result.heightDp,
                        result.smallestWidthDp,
                        result.densityDpi,
                        ViewportSourceSnapshot.SCOPE_DISPLAY,
                    ),
                    generation,
                )
                if (existingSystemRecord?.provenance !=
                    ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER
                ) {
                    VirtualDisplayState.publish(
                        packageName,
                        resolution.spec,
                        source,
                        result,
                        sharedResult,
                        ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                        generation,
                    )
                }
            } else if (sharedResult != null) {
                VirtualDisplayState.setUnlessDerivedFromTargetConfig(
                    packageName,
                    resolution.spec,
                    sharedResult,
                    originalSmallestWidthDp,
                    targetViewportWidth,
                    generation,
                )
            }
        }

        if (result.widthDp == originalWidthDp && result.heightDp == originalHeightDp &&
            result.smallestWidthDp == originalSmallestWidthDp &&
            (result.densityDpi <= 0 || result.densityDpi == originalDensityDpi) &&
            !fontScaleApplied
        ) {
            val stableResult = if (packageName != null && generation != null) {
                VirtualDisplayState.getStableTargetResult(
                    packageName,
                    resolution.spec,
                    originalSmallestWidthDp,
                    targetViewportWidth,
                    generation,
                )
            } else {
                null
            }
            if (writeConfigurationDensity && result.densityDpi <= 0 && stableResult != null &&
                stableResult.densityDpi > 0 && config.densityDpi != stableResult.densityDpi
            ) {
                DensityWriteTrace.instant(
                    "resources_configuration_stable_config",
                    stableResult.densityDpi,
                    "from=${config.densityDpi}",
                )
                config.densityDpi = stableResult.densityDpi
                val detail = ("source=" + sourceTag
                        + ", widthDp=" + config.screenWidthDp
                        + ", heightDp=" + config.screenHeightDp
                        + ", smallestWidthDp=" + config.smallestScreenWidthDp
                        + ", densityDpi=" + originalDensityDpi + "->" + config.densityDpi
                        + ", fontScale=" + fontScale.original + "->" + config.fontScale)
                if (ResourcesReadHooker.logIfChanged(
                        packageName + ":" + sourceTag + ":stable-target",
                        ("DPIS_VIEWPORT " + sourceTag + " stable target: package=" + packageName
                                + ", targetViewportWidthDp="
                                + ResourcesReadHooker.describeNullable(targetViewportWidth)
                                + ", widthDp="
                                + config.screenWidthDp
                                + ", heightDp=" + config.screenHeightDp
                                + ", smallestWidthDp=" + config.smallestScreenWidthDp
                                + ", densityDpi " + originalDensityDpi
                                + " -> " + config.densityDpi
                                + ", fontScale " + fontScale.original
                                + " -> " + config.fontScale),
                    )
                ) {
                    RuntimeHotPathEvents.applied(
                        packageName,
                        "viewport",
                        "resources_read_configuration_stable_target",
                        detail,
                    )
                }
            }
            if (applyToConfiguration) {
                ResourcesConfigurationReadReuse.remember(
                    resourceScope,
                    packageName,
                    config,
                    fontScale.effective,
                    viewportHandlingEnabled,
                    fontConfigurationOverrideEnabled,
                    policy,
                )
            }
            return
        }
        if (applyToConfiguration) {
            ResourcesConfigurationReadReuse.remember(
                resourceScope,
                packageName,
                config,
                fontScale.effective,
                viewportHandlingEnabled,
                fontConfigurationOverrideEnabled,
                policy,
            )
        }
        val detail = ("source=" + sourceTag
                + ", mode=" + (if (applyToConfiguration) "config" else "metrics")
                + ", scope=" + (if (windowScoped) "window" else "display")
                + ", targetViewportWidthDp="
                + ResourcesReadHooker.describeNullable(targetViewportWidth)
                + ", widthDp=" + originalWidthDp + "->" + config.screenWidthDp
                + ", heightDp=" + originalHeightDp + "->" + config.screenHeightDp
                + ", smallestWidthDp=" + originalSmallestWidthDp + "->"
                + config.smallestScreenWidthDp
                + ", densityDpi=" + originalDensityDpi + "->" + config.densityDpi
                + ", fontScale=" + fontScale.original + "->" + config.fontScale)
        if (ResourcesReadHooker.logIfChanged(
                packageName + ":" + sourceTag,
                ("DPIS_VIEWPORT " + sourceTag + " override: package=" + packageName
                        + ", targetViewportWidthDp="
                        + ResourcesReadHooker.describeNullable(targetViewportWidth)
                        + ", scope=" + (if (windowScoped) "window" else "display")
                        + ", mode="
                        + (if (applyToConfiguration) "config" else "metrics")
                        + ", target=" + ResourcesReadHooker.describeViewportResult(result)
                        + ", actual=" + ResourcesReadHooker.describeConfiguration(config)
                        + ", widthDp " + originalWidthDp
                        + " -> " + config.screenWidthDp
                        + ", heightDp " + originalHeightDp + " -> " + config.screenHeightDp
                        + ", smallestWidthDp " + originalSmallestWidthDp + " -> "
                        + config.smallestScreenWidthDp
                        + ", densityDpi " + originalDensityDpi + " -> " + config.densityDpi
                        + ", fontScale " + fontScale.original + " -> " + config.fontScale),
            )
        ) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_read_configuration_override",
                detail,
            )
            maybeLogLegacyAutoFallbackSuccess(
                store,
                packageName,
                sourceTag,
                originalWidthDp,
                originalHeightDp,
                originalSmallestWidthDp,
                originalDensityDpi,
                config,
            )
        }
    }

    private fun physicalWindowBoundsForConfigurationRead(
        packageName: String?,
        config: Configuration,
        targetWidthDp: Int,
        stableTarget: io.github.kwensiu.dpis.viewport.VirtualDisplayOverride.Result?,
        preserveConfigurationDensity: Boolean,
    ): WindowBoundsState.PhysicalBounds? {
        if (!preserveConfigurationDensity || targetWidthDp <= 0 || stableTarget == null) {
            return WindowBoundsState.pixelsForConfiguration(packageName, config)
        }
        val observed = WindowBoundsState.currentWindowBounds(packageName)
            ?: return WindowBoundsState.pixelsForConfiguration(packageName, config)
        val projected = ViewportOverride.deriveWindowScoped(
            config,
            targetWidthDp,
            stableTarget,
            observed.width,
            observed.height,
        ) ?: return WindowBoundsState.pixelsForConfiguration(packageName, config)
        val configAlreadyCarriesExtents =
            config.screenWidthDp == projected.widthDp &&
                    config.screenHeightDp == projected.heightDp &&
                    config.smallestScreenWidthDp == projected.smallestWidthDp &&
                    config.densityDpi != projected.densityDpi
        return if (configAlreadyCarriesExtents) {
            observed
        } else {
            WindowBoundsState.pixelsForConfiguration(packageName, config)
        }
    }

    private fun maybeLogLegacyAutoFallbackSuccess(
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String?,
        originalWidthDp: Int,
        originalHeightDp: Int,
        originalSmallestWidthDp: Int,
        originalDensityDpi: Int,
        config: Configuration,
    ) {
        if (store == null || packageName == null || packageName.isBlank()
            || sourceTag == null || !sourceTag.startsWith("LegacyResourcesRead(") ||
            (ViewportApplyMode.AUTO != ViewportApplyMode.normalize(
                store.getTargetViewportApplyMode(packageName),
            ))
        ) {
            return
        }
        ResourcesReadHooker.logIfChanged(
            packageName + ":" + sourceTag + ":legacy-auto-fallback",
            ("DPIS_VIEWPORT legacy auto fallback success: package=" + packageName
                    + ", source=" + sourceTag
                    + ", widthDp " + originalWidthDp + " -> " + config.screenWidthDp
                    + ", heightDp " + originalHeightDp + " -> " + config.screenHeightDp
                    + ", smallestWidthDp " + originalSmallestWidthDp + " -> "
                    + config.smallestScreenWidthDp
                    + ", densityDpi " + originalDensityDpi + " -> " + config.densityDpi),
        )
    }
}
