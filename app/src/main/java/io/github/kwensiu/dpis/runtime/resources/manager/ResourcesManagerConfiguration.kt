package io.github.kwensiu.dpis.runtime.resources.manager


import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.hooks.ViewportRouteDecision
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.viewport.EffectiveModeResolver
import io.github.kwensiu.dpis.viewport.RelativeViewportOwnership
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope.isWindowScoped
import io.github.kwensiu.dpis.viewport.ViewportLaneResolver
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportResolvedTarget
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerProbe
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayPlan
import io.github.kwensiu.dpis.diagnostics.resources.ResourcesLifecycleEvidence
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker
import io.github.kwensiu.dpis.viewport.policy.ConfigurationTransientPolicy
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState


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
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName)
        snapshot?.viewport?.let {
            if (it.owner != RuntimeOwner.UNRESOLVED || it.mode != ViewportApplyMode.SYSTEM) {
                return ManagerViewportRoute(
                    it.owner,
                    it.mode,
                    it.appProcessProjectionCandidate,
                    it.owner == RuntimeOwner.UNRESOLVED && it.autoFallbackAllowed,
                )
            }
            // Explicit SYSTEM stays unresolved until a system-owned marker is observed below.
        }
        val requestedMode =
            snapshot?.viewport?.requestedMode ?: packageName?.takeIf { it.isNotBlank() }
                ?.let { store?.getTargetViewportApplyMode(it) }
        val mode = EffectiveModeResolver.resolveViewportMode(
            requestedMode,
            policy?.systemServerHooksEnabled ?: store?.isSystemServerHooksEnabled() == true,
        )
        val normalizedRequestedMode = ViewportApplyMode.normalize(requestedMode)
        if (mode == ViewportApplyMode.SYSTEM && !packageName.isNullOrBlank()) {
            val targetSpec =
                snapshot?.viewport?.targetSpec ?: store?.getTargetViewportSpec(packageName)
            if (targetSpec?.isEnabled == true) {
                val marker = ViewportRuntimeMarkerBridge.read(
                    packageName,
                    targetSpec.fingerprint(),
                    RuntimeClock.crossProcessMarkerMillis(),
                )
                if (marker.record?.provenance == ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER &&
                    marker.record.scope == ViewportSourceSnapshot.SCOPE_DISPLAY
                ) {
                    return ManagerViewportRoute(RuntimeOwner.SYSTEM_SERVER, mode, false, false)
                }
                val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
                val appRecord = if (generation != null) {
                    VirtualDisplayState.getForTarget(packageName, targetSpec, null, generation)
                } else {
                    null
                }
                if (normalizedRequestedMode == ViewportApplyMode.AUTO && appRecord != null) {
                    return ManagerViewportRoute(RuntimeOwner.APP_PROCESS, mode, false, false)
                }
            }
        }
        val owner = if (mode == ViewportApplyMode.COMPAT) {
            RuntimeOwner.APP_PROCESS
        } else {
            RuntimeOwner.UNRESOLVED
        }
        val appProcessProjectionCandidate = mode == ViewportApplyMode.COMPAT
        return ManagerViewportRoute(
            owner,
            mode,
            appProcessProjectionCandidate,
            normalizedRequestedMode == ViewportApplyMode.AUTO && mode == ViewportApplyMode.SYSTEM,
        )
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
        appProcessProjectionCandidate: Boolean =
            owner == RuntimeOwner.APP_PROCESS && mode == ViewportApplyMode.COMPAT,
        windowFallbackAllowed: Boolean = false,
        windowScoped: Boolean = false,
    ): Boolean = viewportEnabled &&
            (!appProcessProjectionCandidate || (windowFallbackAllowed && windowScoped))

    fun shouldApplyManagerConfigProjection(
        viewportEnabled: Boolean,
        route: ManagerViewportRoute,
        windowScoped: Boolean = false,
    ): Boolean {
        val allowed = managerConfigProjectionAllowed(
            viewportEnabled,
            route.owner,
            route.mode,
            route.appProcessProjectionCandidate,
            route.windowFallbackAllowed,
            windowScoped,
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
        val appProcessProjectionCandidate: Boolean,
        val windowFallbackAllowed: Boolean,
    )

    /**
     * Evidence produced by the Manager writer for one Configuration object.
     *
     * The callback is intentionally supplied by the creation hook rather than stored globally:
     * the Manager can mutate a Configuration before a ResourcesImpl exists, so a global
     * projection record cannot identify which newly-created implementation consumed the result.
     */
    data class ConfigurationProjectionProvenance(
        val packageName: String?,
        val generation: Long?,
        val targetSpec: ViewportTargetSpec,
        val scope: String,
        val sourceDensityDpi: Int,
        val conversionDensityDpi: Int?,
        val outputWidthDp: Int,
        val outputHeightDp: Int,
        val outputSmallestWidthDp: Int,
        val outputConfigurationDensityDpi: Int,
    ) {
        fun matches(
            packageName: String?,
            generation: Long?,
            targetSpec: ViewportTargetSpec?,
            scope: String,
            config: Configuration,
        ): Boolean = this.packageName == packageName && this.generation == generation &&
                this.targetSpec == targetSpec && this.scope == scope &&
                outputWidthDp == config.screenWidthDp &&
                outputHeightDp == config.screenHeightDp &&
                outputSmallestWidthDp == config.smallestScreenWidthDp &&
                outputConfigurationDensityDpi == config.densityDpi
    }

    private fun notifyProjection(
        observer: ((ConfigurationProjectionProvenance) -> Unit)?,
        packageName: String?,
        generation: Long?,
        targetSpec: ViewportTargetSpec?,
        scope: String,
        sourceDensityDpi: Int,
        conversionDensityDpi: Int?,
        config: Configuration,
    ) {
        if (observer == null || targetSpec == null) return
        observer(
            ConfigurationProjectionProvenance(
                packageName,
                generation,
                targetSpec,
                scope,
                sourceDensityDpi,
                conversionDensityDpi?.takeIf { it > 0 },
                config.screenWidthDp,
                config.screenHeightDp,
                config.smallestScreenWidthDp,
                config.densityDpi,
            )
        )
    }

    fun applyResourceOverrides(
        config: Configuration?,
        store: DpisConfigStore?,
        packageName: String?,
        sourceTag: String,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        viewportHandlingEnabled: Boolean = true,
        managerResourceIdentity: Any? = null,
        managerGeneration: Long? = null,
        projectionObserver: ((ConfigurationProjectionProvenance) -> Unit)? = null,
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
        val systemMarker = if (runtimeOwnsViewport && packageName.isNotBlank()) {
            val markerTarget =
                runtimeViewport?.targetSpec ?: store?.getTargetViewportSpec(packageName)
            markerTarget?.takeIf { it.isEnabled }?.let { target ->
                ViewportRuntimeMarkerBridge.read(
                    packageName, target.fingerprint(), RuntimeClock.crossProcessMarkerMillis(),
                )
            }
        } else {
            null
        }
        val markerDensityMismatch = systemMarker?.record?.resultDensityDpi
            ?.takeIf { it > 0 }
            ?.let { it != config.densityDpi } == true
        val systemServerOwnsThisConfiguration = runtimeOwnsViewport &&
                !markerDensityMismatch &&
                RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                    store,
                    packageName,
                    policy,
                    config
                )
        val targetSpec = runtimeViewport?.targetSpec ?: store?.getTargetViewportSpec(packageName)
        val effectiveViewportMode = managerRoute.mode
        if (managerRoute.owner == RuntimeOwner.APP_PROCESS &&
            managerResourceIdentity != null &&
            managerGeneration != null
        ) {
            val alreadyAppliedResult = targetSpec?.takeIf { it.isRelativeScale() }?.let { spec ->
                if (isWindowScoped(config)) null else
                    publishedDisplayResult(config, packageName, spec, managerGeneration)
            }
            if (alreadyAppliedResult != null) {
                // The Manager has already applied the dp result, but this route intentionally
                // keeps the source Configuration density in COMPAT. Tell creation seed which
                // density converted that result instead of asking a later identity record to
                // reconstruct it.
                notifyProjection(
                    projectionObserver,
                    packageName,
                    managerGeneration,
                    targetSpec,
                    ViewportSourceSnapshot.SCOPE_DISPLAY,
                    config.densityDpi,
                    alreadyAppliedResult.densityDpi,
                    config,
                )
                ResourcesManagerDiagnostics.recordViewportSkip(
                    packageName,
                    "resources_manager_config_override",
                    "already_applied_display_result",
                    "source=$sourceTag, reason=identity_bound_result",
                )
                return
            }
        }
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
                ViewportOverride.apply(config, seeded)
                notifyProjection(
                    projectionObserver,
                    packageName,
                    managerGeneration,
                    targetSpec,
                    ViewportSourceSnapshot.SCOPE_DISPLAY,
                    originalDensityDpi,
                    seeded.densityDpi,
                    config,
                )
                val seededDetail = ("source=" + sourceTag
                        + ", mode=config, scope=display"
                        + ", widthDp=0->" + seeded.widthDp
                        + ", heightDp=0->" + seeded.heightDp
                        + ", smallestWidthDp=0->" + seeded.smallestWidthDp
                        + ", densityDpi=0->" + seeded.densityDpi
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
            ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER, config, null,
        ) ?: run {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "missing_source_snapshot",
                "source=$sourceTag, reason=missing_source_snapshot",
            )
            return
        }
        val identityBoundAppProcessRoute = managerRoute.owner == RuntimeOwner.APP_PROCESS &&
                managerResourceIdentity != null && managerGeneration != null
        val settledCompatTargetAvailable = managerRoute.owner == RuntimeOwner.APP_PROCESS &&
                managerRoute.mode == ViewportApplyMode.COMPAT &&
                managerGeneration != null &&
                SettledResourceState.settledTargetFor(packageName, managerGeneration) != null
        if (managerRoute.owner == RuntimeOwner.APP_PROCESS &&
            !identityBoundAppProcessRoute &&
            !settledCompatTargetAvailable &&
            !isWindowScoped(config) &&
            !WindowBoundsState.isWindowScopedForConfiguration(packageName, config)
        ) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "missing_identity_generation",
                "source=$sourceTag, reason=app_process_identity_not_bound",
            )
            return
        }
        val appProcessRoute = identityBoundAppProcessRoute
        val resolution = if (appProcessRoute) {
            val generation = managerGeneration
            val resolvedPackageName = packageName
            val target = targetSpec ?: run {
                ResourcesManagerDiagnostics.recordViewportSkip(
                    resolvedPackageName,
                    "resources_manager_config_override",
                    "missing_target_spec",
                    "source=$sourceTag, reason=missing_target_spec",
                )
                return
            }
            val published = VirtualDisplayState.findDisplayRecordForTarget(
                resolvedPackageName,
                target,
                includeSystemServer = false,
                routeGeneration = generation,
            )
            if (published == null) {
                ResourcesManagerDiagnostics.recordViewportSkip(
                    packageName,
                    "resources_manager_config_override",
                    "missing_published_display_result",
                    "source=$sourceTag, reason=app_process_display_miss",
                )
                return
            }
            ViewportTargetResolution.fromAppProcessBorrowRecord(published)
        } else {
            TargetViewportWidthResolver.resolve(store, packageName, source)
        }
        val targetViewportWidth = if (resolution.hasTarget())
            resolution.effectiveSmallestWidthDp
        else
            null
        if (!appProcessRoute && targetViewportWidth != null && resolution.spec.isEnabled) {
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
        val settledCompatManagerFallback = settledCompatTargetAvailable && !windowScoped
        if (!shouldApplyManagerConfigProjection(
                viewportHandlingEnabled,
                managerRoute,
                windowScoped
            ) &&
            !settledCompatManagerFallback
        ) return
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
        val result = if (resolvedRecordResult != null) {
            resolvedRecordResult
        } else if (appProcessRoute && !windowScoped) {
            ResourcesManagerDiagnostics.recordViewportSkip(
                packageName,
                "resources_manager_config_override",
                "missing_published_display_result",
                "source=$sourceTag, reason=app_process_display_result_not_published",
            )
            return
        } else if (physicalWindowBounds != null) {
            ViewportOverride.deriveWindowScoped(
                config,
                targetViewportWidth ?: 0,
                stableTarget,
                physicalWindowBounds.width,
                physicalWindowBounds.height,
            )
        } else {
            ViewportOverride.derive(
                config,
                targetViewportWidth ?: 0,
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
        val sharedResult = if (appProcessRoute) {
            null
        } else {
            VirtualDisplayPlan.derivePublishableResult(
                originalWidthDp,
                originalHeightDp,
                originalSmallestWidthDp,
                originalDensityDpi,
                0,
                0,
                result.smallestWidthDp,
            )
        }
        val routeGeneration = managerGeneration
            ?: ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
        if (!appProcessRoute && !runtimeOwnsViewport && !windowScoped && resolution.spec.isEnabled && source.displayScoped() && routeGeneration != null) {
            var canPublishRecord = true
            if (sharedResult != null) {
                canPublishRecord = VirtualDisplayState.setUnlessDerivedFromTargetConfig(
                    packageName,
                    resolution.spec,
                    sharedResult,
                    originalSmallestWidthDp,
                    targetViewportWidth,
                    routeGeneration,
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
                    routeGeneration,
                )
            }
        }
        val needsViewportUpdate =
            result.widthDp != originalWidthDp || result.heightDp != originalHeightDp || result.smallestWidthDp != originalSmallestWidthDp || (result.densityDpi > 0 && result.densityDpi != originalDensityDpi)
        if (!appProcessRoute && !runtimeOwnsViewport && needsViewportUpdate && source.displayScoped()) {
            ViewportRuntimeMarkerBridge.publishRelativeResultIfChanged(
                packageName, resolution, source, result, windowScoped
            )
        }
        val applyToConfiguration =
            ProcessRuntimeSnapshotRegistry.appProcessMayApplyConfiguration(
                packageName,
                ViewportModePolicy.shouldApplyConfigurationOverride(
                    policy, store, packageName, resolution, needsViewportUpdate,
                ),
                windowScoped,
            ) || (managerRoute.owner == RuntimeOwner.SYSTEM_SERVER &&
                    !systemServerOwnsThisConfiguration)
        if (!needsViewportUpdate
            && !fontScale.changed
        ) {
            val stableResult = if (routeGeneration != null) {
                VirtualDisplayState.getStableTargetResult(
                    packageName,
                    resolution.spec,
                    originalSmallestWidthDp,
                    targetViewportWidth,
                    routeGeneration,
                )
            } else {
                null
            }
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
                notifyProjection(
                    projectionObserver,
                    packageName,
                    routeGeneration,
                    resolution.spec,
                    if (windowScoped) ViewportSourceSnapshot.SCOPE_WINDOW
                    else ViewportSourceSnapshot.SCOPE_DISPLAY,
                    originalDensityDpi,
                    stableResult.densityDpi,
                    config,
                )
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
            notifyProjection(
                projectionObserver,
                packageName,
                routeGeneration,
                resolution.spec,
                if (windowScoped) ViewportSourceSnapshot.SCOPE_WINDOW
                else ViewportSourceSnapshot.SCOPE_DISPLAY,
                originalDensityDpi,
                result.densityDpi,
                config,
            )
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

    private fun publishedDisplayResult(
        config: Configuration,
        packageName: String?,
        targetSpec: ViewportTargetSpec,
        generation: Long,
    ): ViewportOverride.Result? {
        if (packageName == null) return null
        val result = VirtualDisplayState.findDisplayRecordForTarget(
            packageName,
            targetSpec,
            includeSystemServer = false,
            routeGeneration = generation,
        )?.viewportResult ?: return null
        return result.takeIf {
            config.screenWidthDp == it.widthDp &&
                    config.screenHeightDp == it.heightDp &&
                    config.smallestScreenWidthDp == it.smallestWidthDp
        }
    }

    fun publishedActivityViewport(
        store: DpisConfigStore?,
        packageName: String?,
        runtimeViewport: ViewportRouteDecision? = null,
    ): ViewportOverride.Result? {
        if (runtimeViewport?.appProcessProjectionCandidate == true) return null
        val resolvedPackageName = packageName ?: return null
        val spec = (runtimeViewport?.targetSpec
            ?: store?.getTargetViewportSpec(resolvedPackageName))?.takeIf { it.isEnabled }
            ?: return null
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(resolvedPackageName)?.generation
            ?: return null
        val current = VirtualDisplayState.getForTarget(resolvedPackageName, spec, null, generation)
        if (current != null && current.widthDp > 0 && current.densityDpi > 0) {
            return ViewportOverride.Result(
                current.widthDp,
                current.heightDp,
                current.smallestWidthDp,
                current.densityDpi,
            )
        }
        if (resolvedPackageName.isBlank()) return null
        val marker = ViewportRuntimeMarkerBridge.read(
            resolvedPackageName,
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
        return WindowBoundsState.isRecentWindow(
            packageName,
            reference
        ) || ViewportConfigurationScope.isDifferentDisplayAspect(
            config.screenWidthDp,
            config.screenHeightDp,
            reference.widthDp,
            reference.heightDp,
        )
    }
}
