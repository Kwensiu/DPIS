package com.dpis.module.resources.hooks

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DensityWriteTrace
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.hooks.ViewportRouteDecision
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.resources.ResourcesLifecycleEvidence
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.EffectiveModeResolver
import com.dpis.module.viewport.RelativeViewportOwnership
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportConfigurationScope.isWindowScoped
import com.dpis.module.viewport.ViewportLaneResolver
import com.dpis.module.viewport.ViewportModePolicy
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportResolvedTarget
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeMarkerProbe
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.VirtualDisplayPlan
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.policy.ConfigurationTransientPolicy
import com.dpis.module.viewport.window.WindowBoundsState

internal object ResourcesManagerConfiguration {
    /**
     * Resolves the frozen owner used by ResourcesManager configuration callbacks.
     *
     * WHAT IT IS FOR. Both the global Configuration hook and ResourcesKey hook use this route
     * before mutating viewport fields. Compat resolves to APP_PROCESS, so this manager cannot
     * become a second configuration writer in that mode.
     *
     * WHY SNAPSHOT FIRST. The process generation owns the route after installation; consulting
     * mutable prefs in each callback could switch owner in the middle of resource creation.
     * Before the snapshot exists, the configured mode is resolved from the store and policy;
     * compat still maps to the app-process owner.
     *
     * WHEN TO OVERTURN. When every Manager callback is passed an explicit immutable route, this
     * fallback resolution can move to the caller and this helper can be deleted.
     */
    fun managerViewportRoute(
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
    ): ManagerViewportRoute {
        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport?.let {
            return ManagerViewportRoute(it.owner, it.mode)
        }
        val requestedMode = packageName?.takeIf { it.isNotBlank() }
            ?.let { store?.getTargetViewportApplyMode(it) }
        val mode = EffectiveModeResolver.resolveViewportMode(
            requestedMode,
            policy?.systemServerHooksEnabled ?: store?.isSystemServerHooksEnabled() == true,
        )
        val owner = if (mode == ViewportApplyMode.COMPAT) {
            RuntimeOwner.APP_PROCESS
        } else {
            RuntimeOwner.UNRESOLVED
        }
        return ManagerViewportRoute(owner, mode)
    }

    /**
     * Whether this Manager callback may project viewport Configuration fields.
     *
     * Compat assigns that mutation to the app-process ResourcesImpl route; the Manager hook
     * remains installed for font and creation integration. A system-owned result keeps the
     * existing Manager fallback when the caller enables it.
     *
     * If compat later moves its Configuration writer back to ResourcesManager as the sole
     * owner, this exclusion must be removed together with the ResourcesImpl compat writer.
     */
    internal fun managerConfigProjectionAllowed(
        viewportEnabled: Boolean,
        owner: RuntimeOwner,
        mode: String,
    ): Boolean = viewportEnabled &&
            !(owner == RuntimeOwner.APP_PROCESS && mode == ViewportApplyMode.COMPAT)

    fun shouldApplyManagerConfigProjection(
        viewportEnabled: Boolean,
        route: ManagerViewportRoute,
    ): Boolean {
        val allowed = managerConfigProjectionAllowed(
            viewportEnabled,
            route.owner,
            route.mode,
        )
        if (viewportEnabled && !allowed) {
            RuntimeHotPathEvents.countRouteOnce(
                "viewport.owner_policy",
                "compat_manager_viewport_writer_disabled",
                "compat_manager_viewport_writer_disabled",
                "owner=" + route.owner + ", mode=" + route.mode,
            )
        }
        return allowed
    }

    data class ManagerViewportRoute(
        val owner: RuntimeOwner,
        val mode: String,
    )

    fun applyResourceOverrides(
        config: Configuration?,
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
        if (config == null) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_config_override",
                "null_configuration",
                "source=" + sourceTag + ", reason=null_configuration"
            )
            return
        }
        ResourcesLifecycleEvidence.record(
            packageName,
            "ResourcesManager:$sourceTag",
            null,
            config,
            null,
        )
        if (ConfigurationTransientPolicy.isTransient(config)) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "transient_configuration",
                "source=" + sourceTag + ", reason=transient_configuration",
            )
            return
        }
        val fontScale = FontScaleOverride.resolveForResources(
            store, packageName, config.fontScale,
        )
        FontScaleOverride.applyToConfiguration(config, fontScale)
        val runtimeViewport = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.viewport
        val managerRoute = managerViewportRoute(packageName, store, policy)
        val runtimeOwnsViewport = managerRoute.owner == RuntimeOwner.SYSTEM_SERVER
        val systemServerOwnsThisConfiguration = runtimeOwnsViewport &&
                RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                    store,
                    packageName,
                    policy,
                    config
                )
        if (!shouldApplyManagerConfigProjection(viewportHandlingEnabled, managerRoute)) return
        val targetSpec = runtimeViewport?.targetSpec ?: store?.getTargetViewportSpec(packageName)
        val effectiveViewportMode = managerRoute.mode
        if (runtimeViewport == null && effectiveViewportMode == ViewportApplyMode.SYSTEM &&
            targetSpec?.isEnabled == true &&
            !ViewportRuntimeMarkerBridge.read(
                packageName, targetSpec.fingerprint(), RuntimeClock.crossProcessMarkerMillis(),
            ).hit
        ) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName, "resources_manager_config_override",
                "system_route_not_frozen", "source=$sourceTag, reason=system_route_not_frozen",
            )
            return
        }
        if (systemServerOwnsThisConfiguration) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "system_server_owns_configuration",
                "source=" + sourceTag + ", reason=system_server_owns_configuration" +
                        ", configMatchesWindow=" +
                        WindowBoundsState.matchesWindowConfiguration(packageName, config) +
                        ", windowScoped=" + isWindowScoped(config),
            )
            return
        }
        if (managerRoute.owner != RuntimeOwner.APP_PROCESS &&
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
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
                "resources_manager_config_override",
                sourceTag,
                "config",
            )
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "system_server_owns_relative_viewport",
                "source=" + sourceTag + ", reason=system_server_owns_relative_viewport",
            )
            return
        }
        val originalWidthDp = config.screenWidthDp
        val originalHeightDp = config.screenHeightDp
        val originalSmallestWidthDp = config.smallestScreenWidthDp
        val originalDensityDpi = config.densityDpi
        if (originalWidthDp <= 0 && originalHeightDp <= 0 && originalDensityDpi <= 0) {
            val seeded = publishedActivityViewport(store, packageName, runtimeViewport)
            if (seeded != null && sourceTag.contains("createResourcesForActivity")) {
                val seededResult = seeded
                ViewportOverride.apply(config, seededResult)
                val seededDetail = ("source=" + sourceTag
                        + ", mode=config, scope=display"
                        + ", widthDp=0->" + seededResult.widthDp
                        + ", heightDp=0->" + seededResult.heightDp
                        + ", smallestWidthDp=0->" + seededResult.smallestWidthDp
                        + ", densityDpi=0->" + seededResult.densityDpi
                        + ", fontScale=" + fontScale.original + "->" + config.fontScale)
                if (ResourcesManagerDiagnostics.logIfChanged(
                        packageName + ":" + sourceTag + ":activity-seed",
                        "DPIS_VIEWPORT " + sourceTag + " activity seed: package=" + packageName
                                + ", " + seededDetail,
                    )
                ) {
                    RuntimeHotPathEvents.applied(
                        packageName,
                        "viewport",
                        "resources_manager_config_override",
                        seededDetail,
                    )
                }
                return
            }
            if (fontScale.changed) {
                val fontMessage = ("DPIS_FONT " + sourceTag + " override: package="
                        + packageName + ", fontScale "
                        + fontScale.original + " -> " + config.fontScale)
                ResourcesManagerDiagnostics.logIfChanged(
                    packageName + ":" + sourceTag + ":font-only",
                    fontMessage
                )
            } else {
                ResourcesManagerDiagnostics.recordViewportSkip(
                    packageName, "resources_manager_config_override",
                    "empty_viewport_configuration",
                    "source=" + sourceTag + ", reason=empty_viewport_configuration"
                )
            }
            return
        }
        val source = ViewportSourceSnapshot.fromConfiguration(
            ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER, config, null
        )
        val resolution =
            TargetViewportWidthResolver.resolve(store, packageName, source)
        val targetViewportWidth = if (resolution.hasTarget())
            resolution.effectiveSmallestWidthDp
        else
            null
        if (targetViewportWidth != null && resolution.spec.isEnabled) {
            ViewportRuntimeMarkerProbe.observeAppProcessProbe(
                packageName, resolution.spec, sourceTag
            )
        }
        val lane = configurationLane(packageName, config, store, policy)
        val windowScoped = lane == ViewportLaneResolver.Lane.WINDOW ||
                lane == ViewportLaneResolver.Lane.INSET_CONTENT ||
                isWindowScoped(config) ||
                WindowBoundsState.isWindowScopedForConfiguration(packageName, config) ||
                isLikelyWindowScopedRelativeConfiguration(packageName, config, resolution)
        val writeConfigurationDensity =
            ViewportModePolicy.shouldWriteTargetConfigurationDensity(effectiveViewportMode)
        val stableTarget =
            ViewportResolvedTarget.virtualDisplayResult(resolution, targetViewportWidth)
        val physicalWindowBounds = if (windowScoped)
            WindowBoundsState.pixelsForConfiguration(packageName, config)
        else
            null
        val resolvedRecordResult =
            ViewportResolvedTarget.viewportResult(resolution, windowScoped, config)
        val result = if (resolvedRecordResult != null)
            resolvedRecordResult
        else
            if (physicalWindowBounds != null) {
                ViewportOverride.deriveWindowScoped(
                    config,
                    if (targetViewportWidth != null) targetViewportWidth else 0,
                    stableTarget,
                    physicalWindowBounds.width,
                    physicalWindowBounds.height,
                )
            } else {
                ViewportOverride.derive(
                    config,
                    if (targetViewportWidth != null) targetViewportWidth else 0,
                    windowScoped,
                    stableTarget
                )
            }
        if (result == null) {
            if (fontScale.changed) {
                val fontMessage = ("DPIS_FONT " + sourceTag + " override: package="
                        + packageName + ", fontScale "
                        + fontScale.original + " -> " + config.fontScale)
                ResourcesManagerDiagnostics.logIfChanged(
                    packageName + ":" + sourceTag + ":font-only",
                    fontMessage
                )
            } else {
                ResourcesManagerDiagnostics.recordViewportSkip(
                    packageName, "resources_manager_config_override",
                    "no_viewport_result",
                    ("source=" + sourceTag
                            + ", reason=no_viewport_result"
                            + ", targetViewportWidthDp="
                            + ResourcesManagerDiagnostics.describeNullable(targetViewportWidth))
                )
            }
            return
        }
        val sharedResult = VirtualDisplayPlan.derivePublishableResult(
            originalWidthDp,
            originalHeightDp,
            originalSmallestWidthDp,
            originalDensityDpi,
            0,
            0,
            result.smallestWidthDp
        )
        if (!windowScoped && resolution.spec.isEnabled && source != null && source.displayScoped()) {
            var canPublishRecord = true
            if (sharedResult != null) {
                canPublishRecord = VirtualDisplayState.setUnlessDerivedFromTargetConfig(
                    sharedResult, originalSmallestWidthDp, targetViewportWidth
                )
            }
            if (canPublishRecord) {
                VirtualDisplayState.publish(
                    packageName,
                    resolution.spec,
                    source,
                    result,
                    sharedResult,
                    ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                    ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
                        ?: 0L,
                )
            }
        }
        val needsViewportUpdate =
            result.widthDp != originalWidthDp || result.heightDp != originalHeightDp || result.smallestWidthDp != originalSmallestWidthDp || (result.densityDpi > 0 && result.densityDpi != originalDensityDpi)
        if (needsViewportUpdate && source != null && source.displayScoped()) {
            ViewportRuntimeMarkerBridge.publishRelativeResultIfChanged(
                packageName, resolution, source, result, windowScoped
            )
        }
        val applyToConfiguration = ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
            packageName,
            ViewportModePolicy.shouldApplyConfigurationOverride(
                policy, store, packageName, resolution, needsViewportUpdate,
            ),
            windowScoped,
        )
        if (!needsViewportUpdate
            && !fontScale.changed
        ) {
            val stableResult =
                VirtualDisplayState.getStableTargetResult(
                    packageName, originalSmallestWidthDp, targetViewportWidth
                )
            var stableTargetApplied = false
            if (writeConfigurationDensity && result.densityDpi <= 0 && stableResult != null &&
                stableResult.densityDpi > 0 && config.densityDpi != stableResult.densityDpi
            ) {
                DensityWriteTrace.instant(
                    "resources_manager_stable_config",
                    stableResult.densityDpi,
                    "from=${config.densityDpi}",
                )
                config.densityDpi = stableResult.densityDpi
                stableTargetApplied = true
                val message = ("DPIS_VIEWPORT " + sourceTag
                        + " stable target: package=" + packageName
                        + ", targetViewportWidthDp=" + ResourcesManagerDiagnostics.describeNullable(
                    targetViewportWidth
                )
                        + ", actual=" + ResourcesManagerDiagnostics.describeConfiguration(config)
                        + ", widthDp " + originalWidthDp
                        + " -> " + config.screenWidthDp
                        + ", heightDp " + originalHeightDp
                        + " -> " + config.screenHeightDp
                        + ", smallestWidthDp " + originalSmallestWidthDp
                        + " -> " + config.smallestScreenWidthDp
                        + ", densityDpi " + originalDensityDpi
                        + " -> " + config.densityDpi
                        + ", fontScale " + fontScale.original
                        + " -> " + config.fontScale)
                ResourcesManagerDiagnostics.logIfChanged(
                    packageName + ":" + sourceTag + ":stable-target",
                    message
                )
            }
            if (!stableTargetApplied) {
                ResourcesManagerDiagnostics.recordViewportSkip(
                    packageName, "resources_manager_config_override",
                    "stable_configuration",
                    ("source=" + sourceTag
                            + ", reason=stable_configuration"
                            + ", targetViewportWidthDp="
                            + ResourcesManagerDiagnostics.describeNullable(targetViewportWidth))
                )
            }
            return
        }
        if (applyToConfiguration && needsViewportUpdate) {
            ViewportOverride.apply(config, result, writeConfigurationDensity)
        }
        val modeLabel = if (applyToConfiguration) "config" else "metrics"
        val detail = ("source=" + sourceTag
                + ", mode=" + modeLabel
                + ", scope=" + (if (windowScoped) "window" else "display")
                + ", targetViewportWidthDp=" + ResourcesManagerDiagnostics.describeNullable(
            targetViewportWidth
        )
                + ", widthDp=" + originalWidthDp + "->" + result.widthDp
                + ", heightDp=" + originalHeightDp + "->" + result.heightDp
                + ", smallestWidthDp=" + originalSmallestWidthDp + "->"
                + result.smallestWidthDp
                + ", densityDpi=" + originalDensityDpi + "->" + config.densityDpi
                + ", targetMetricsDensityDpi=" + result.densityDpi
                + ", fontScale=" + fontScale.original + "->" + config.fontScale)
        val message = ("DPIS_VIEWPORT " + sourceTag + " (" + modeLabel
                + ") override: package=" + packageName
                + ", targetViewportWidthDp=" + ResourcesManagerDiagnostics.describeNullable(
            targetViewportWidth
        )
                + ", scope=" + (if (windowScoped) "window" else "display")
                + ", target=" + ResourcesManagerDiagnostics.describeViewportResult(result)
                + ", actual=" + ResourcesManagerDiagnostics.describeConfiguration(config)
                + ", widthDp "
                + originalWidthDp + " -> " + result.widthDp
                + ", heightDp " + originalHeightDp + " -> " + result.heightDp
                + ", smallestWidthDp " + originalSmallestWidthDp + " -> "
                + result.smallestWidthDp
                + ", densityDpi " + originalDensityDpi + " -> " + config.densityDpi
                + ", targetMetricsDensityDpi " + result.densityDpi
                + ", fontScale " + fontScale.original + " -> " + config.fontScale)
        if (ResourcesManagerDiagnostics.logIfChanged(packageName + ":" + sourceTag, message)) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_manager_config_override",
                detail
            )
        }
    }

    fun publishedActivityViewport(
        store: DpisConfigStore?,
        packageName: String?,
        runtimeViewport: ViewportRouteDecision? = null,
    ): ViewportOverride.Result? {
        if (runtimeViewport?.owner == RuntimeOwner.APP_PROCESS &&
            runtimeViewport.mode == ViewportApplyMode.COMPAT
        ) return null
        val current = VirtualDisplayState.getForPackage(packageName)
        if (current != null && current.widthDp > 0 && current.densityDpi > 0) {
            return ViewportOverride.Result(
                current.widthDp,
                current.heightDp,
                current.smallestWidthDp,
                current.densityDpi,
            )
        }
        if (packageName.isNullOrBlank()) return null
        val spec = (runtimeViewport?.targetSpec
            ?: store?.getTargetViewportSpec(packageName))?.takeIf { it.isEnabled }
            ?: return null
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            spec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        val record = marker.record
        if (!marker.hit || record == null || record.resultWidthDp <= 0 || record.resultDensityDpi <= 0) {
            return null
        }
        return ViewportOverride.Result(
            record.resultWidthDp,
            record.resultHeightDp,
            record.resultSmallestWidthDp,
            record.resultDensityDpi,
        )
    }

    /** Configuration-only adapter for the shared lane resolver. */
    fun configurationLane(
        packageName: String?,
        config: Configuration,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
    ): ViewportLaneResolver.Lane {
        val densityDpi = config.densityDpi
        val metrics = DisplayMetrics().apply {
            if (densityDpi > 0) {
                widthPixels = (config.screenWidthDp * (densityDpi / 160f)).toInt()
                heightPixels = (config.screenHeightDp * (densityDpi / 160f)).toInt()
            }
        }
        val context = RelativeViewportOwnership.resolveContext(store, packageName, policy)
        return ViewportLaneResolver.resolve(packageName, config, metrics, context.record).lane
    }

    fun isLikelyWindowScopedRelativeConfiguration(
        packageName: String?,
        config: Configuration,
        resolution: ViewportTargetResolution,
    ): Boolean {
        if (config.screenWidthDp <= 0 || config.screenHeightDp <= 0) {
            return false
        }
        val reference = ViewportConfigurationScope.publishedRelativeResult(packageName, resolution)
            ?: return false
        return WindowBoundsState.isRecentWindow(packageName, reference) || ViewportConfigurationScope.isDifferentDisplayAspect(
            config.screenWidthDp,
            config.screenHeightDp,
            reference.widthDp,
            reference.heightDp,
        )
    }
}
