package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.diagnostics.viewport.ViewportAuditObservation
import io.github.kwensiu.dpis.diagnostics.viewport.ViewportRuntimeAudit
import io.github.kwensiu.dpis.viewport.RelativeViewportOwnership
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.policy.ViewportProjectionDecision
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.BaselineKey
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.ConfigurationSource
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.ProjectionKey
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.RejectedConfigurationInput
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.RouteSnapshot
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState

internal object ConfigurationProjection {
    fun apply(
        config: Configuration,
        packageName: String,
        store: DpisConfigStore,
        policy: HookRuntimePolicy?,
        scope: String,
        scopeIdentity: Any?,
        frozenRoute: AppProcessDensityProjection.ViewportRouteContext?,
        route: RouteSnapshot,
    ): Boolean {
        val writeConfigurationDensity =
            ViewportModePolicy.shouldWriteTargetConfigurationDensity(route.mode)
        val decision = ViewportProjectionDecision.resolve(
            route.owner,
            scope,
            route.autoFallbackAllowed,
        )
        if (!decision.allowsAppProcessResourceProjection) {
            ProjectionSources.recordProjectionInvariant(packageName, route, scope, decision.reason)
            return false
        }
        if (frozenRoute != null) {
            if (frozenRoute.packageName != packageName) return false
        } else if (!shouldApplyConfiguration(store, packageName, policy, config, route)) {
            return false
        }
        val key = ProjectionKey(packageName, scope, scopeIdentity)
        val baseline = ResourceProjectionState.configurationBaselineByScope[BaselineKey(
            packageName,
            scope,
            scopeIdentity
        )]
            ?.takeIf { it.generation == route.generation && it.targetSpec == route.targetSpec }
        val previous = ResourceProjectionState.configurationProjectionByScope[key]
            ?.takeIf { it.matchesRoute(route, scope) }
        val settledTarget = SettledResourceState.settledTargetFor(packageName, route.generation)
        if (previous == null && settledTargetMatchesConfiguration(settledTarget, config)) {
            // A re-entrant ResourcesImpl callback can observe the result just written by
            // this route before the projection state is recorded. Treat that result as
            // settled input so COMPAT does not multiply the relative scale again.
            return true
        }
        if (baseline == null && previous?.lastRejectedSourceInput?.matches(config, scope) == true) {
            return false
        }
        val inputSignature = ViewportRuntimeAudit.signature(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            config.densityDpi,
            scope,
        )
        if (previous == null && baseline != null) {
            val baselineTarget = ProjectionSources.targetDensityDpi(
                route.targetSpec, baseline.source.densityDpi, baseline.source.smallestWidthDp,
            )?.let { baseline.source.project(it, writeConfigurationDensity) }
            if (baselineTarget?.matches(config) == true) return true
        }
        if (previous?.matchesOutput(config) == true) {
            if (previous.lastRejectedSourceInput != null) {
                ResourceProjectionState.configurationProjectionByScope[key] =
                    previous.copy(lastRejectedSourceInput = null)
            }
            observeStableConfiguration(packageName, route, scope, previous, config)
            return true
        }
        val source = when {
            previous == null && baseline != null -> {
                if (!baseline.matchesSource(config)) {
                    ProjectionSources.recordProjectionInvariant(
                        packageName,
                        route,
                        scope,
                        "configuration_baseline_mismatch"
                    )
                    return false
                }
                baseline.source
            }

            previous == null -> {
                /**
                 * A configuration already at the published target is a result, not a source.
                 *
                 * WHAT IT IS FOR. This branch normally records the untouched configuration as
                 * the source to derive from. When `ResourcesManager` or an earlier
                 * `ResourcesImpl` callback has already projected the same instance, the
                 * configuration carries the target density instead.
                 *
                 * WHY IT MATTERS. Deriving from a projected configuration applies the scale
                 * again: 480 -> 404 -> 340 for a 119% target, which reads as ~140%. The
                 * metrics branch below carries the same guard for the same reason.
                 *
                 * WHEN TO OVERTURN. When a baseline is guaranteed to exist before any route can
                 * project an instance, this check and the branch it guards become unreachable.
                 */
                val published = VirtualDisplayState.findDisplayRecordForTarget(
                    packageName,
                    route.targetSpec,
                    true,
                    route.generation,
                )?.virtualDisplayResult
                if (published != null && published.densityDpi > 0 &&
                    config.densityDpi == published.densityDpi
                ) {
                    return true
                }
                ConfigurationSource.from(config)
            }

            previous.matchesSource(config) -> previous.source
            // A raw configuration at the frozen source density can represent a
            // legitimate geometry transition; only projected-density input is
            // forbidden from becoming a new source.
            config.densityDpi == previous.source.densityDpi -> ConfigurationSource.from(config)
            else -> {
                /**
                 * An unrecognised configuration is not a reason to decline; derive from the baseline.
                 *
                 * WHAT IT IS FOR. Reaching this branch means the incoming dp values are neither
                 * the recorded output nor the recorded source, so another writer replaced them.
                 * The invariant is that a target always comes from an immutable source baseline,
                 * which makes the recorded baseline the correct input here.
                 *
                 * WHY DECLINING WAS WRONG. Declining left the caller's configuration untouched,
                 * so a foreign density survived and was reported later as the projection's own
                 * result. The metrics branch carries the same correction for the same reason.
                 *
                 * WHEN TO OVERTURN. When no writer other than DPIS can change an instance's
                 * configuration, this branch becomes unreachable.
                 */
                val recorded = ResourceProjectionState.configurationBaselineByScope[BaselineKey(
                    packageName,
                    scope,
                    scopeIdentity
                )]
                    ?.takeIf { it.generation == route.generation && it.targetSpec == route.targetSpec }
                if (recorded == null) {
                    ResourceProjectionState.configurationProjectionByScope[key] = previous.copy(
                        lastRejectedSourceInput = RejectedConfigurationInput(
                            config.screenWidthDp,
                            config.screenHeightDp,
                            config.smallestScreenWidthDp,
                            config.densityDpi,
                            scope,
                        ),
                    )
                    ProjectionSources.recordProjectionInvariant(
                        packageName,
                        route,
                        scope,
                        "configuration_source_changed"
                    )
                    return false
                }
                ProjectionSources.recordProjectionInvariant(
                    packageName,
                    route,
                    scope,
                    "configuration_source_replaced"
                )
                recorded.source
            }
        }
        val targetDensityDpi = ProjectionSources.targetDensityDpi(
            route.targetSpec,
            source.densityDpi,
            source.smallestWidthDp,
        ) ?: return false
        val target = source.project(targetDensityDpi, writeConfigurationDensity)
        val sourceSignature = ViewportRuntimeAudit.signature(
            source.widthDp,
            source.heightDp,
            source.smallestWidthDp,
            source.densityDpi,
            scope,
        )
        val targetSignature = ViewportRuntimeAudit.signature(
            target.widthDp,
            target.heightDp,
            target.smallestWidthDp,
            target.densityDpi,
            scope,
        )
        if (previous?.let { it.targetSpec == route.targetSpec && it.output == target } == true) {
            ViewportRuntimeAudit.observeIfActive {
                ViewportAuditObservation(
                    packageName = packageName,
                    generation = route.generation,
                    owner = route.owner,
                    actor = RuntimeOwner.APP_PROCESS,
                    scope = scope,
                    sourceSignature = sourceSignature,
                    inputSignature = inputSignature,
                    expectedSignature = targetSignature,
                    actualSignature = targetSignature,
                    writes = false,
                )
            }
            return true
        }
        DensityWriteTrace.instant(
            "config_projection",
            targetDensityDpi,
            "from=${source.densityDpi}",
        )
        val effectStart = ViewportRuntimeAudit.startTiming()
        target.applyTo(config)
        val effectTiming = ViewportRuntimeAudit.finishTiming(effectStart)
        ViewportRuntimeAudit.observeIfActive {
            ViewportAuditObservation(
                packageName = packageName,
                generation = route.generation,
                owner = route.owner,
                actor = RuntimeOwner.APP_PROCESS,
                scope = scope,
                sourceSignature = sourceSignature,
                inputSignature = inputSignature,
                expectedSignature = targetSignature,
                actualSignature = ViewportRuntimeAudit.signature(
                    config.screenWidthDp,
                    config.screenHeightDp,
                    config.smallestScreenWidthDp,
                    config.densityDpi,
                    scope,
                ),
                writes = true,
                timing = effectTiming,
                /**
                 * This write applies a target the system route resolved.
                 *
                 * The system route owns the value and the app process is the layer that
                 * reaches the reader, which is the working path rather than an owner
                 * conflict. Without the flag the audit counts every such write as a
                 * conflict: 292 of them accumulated in one QQ capture before this was set.
                 */
                consumesSystemResult = route.owner == RuntimeOwner.SYSTEM_SERVER,
            )
        }
        ResourceProjectionState.configurationProjectionByScope[key] =
            ResourceProjectionState.ConfigurationProjection(
                route.targetSpec,
                route.generation,
                scope,
                source,
                target,
                pixelDensityDpi = targetDensityDpi.takeIf { it > 0 },
            )
        return true
    }

    private fun settledTargetMatchesConfiguration(
        target: ViewportOverride.Result?,
        config: Configuration,
    ): Boolean = target != null &&
            target.widthDp == config.screenWidthDp &&
            target.heightDp == config.screenHeightDp &&
            target.smallestWidthDp == config.smallestScreenWidthDp

    private fun observeStableConfiguration(
        packageName: String,
        route: RouteSnapshot,
        scope: String,
        projection: ResourceProjectionState.ConfigurationProjection,
        config: Configuration,
    ) {
        ViewportRuntimeAudit.observeIfActive {
            ViewportAuditObservation(
                packageName = packageName,
                generation = route.generation,
                owner = route.owner,
                actor = RuntimeOwner.APP_PROCESS,
                scope = scope,
                sourceSignature = ViewportRuntimeAudit.signature(
                    projection.source.widthDp,
                    projection.source.heightDp,
                    projection.source.smallestWidthDp,
                    projection.source.densityDpi,
                    scope,
                ),
                inputSignature = ViewportRuntimeAudit.signature(
                    config.screenWidthDp,
                    config.screenHeightDp,
                    config.smallestScreenWidthDp,
                    config.densityDpi,
                    scope,
                ),
                expectedSignature = ViewportRuntimeAudit.signature(
                    projection.output.widthDp,
                    projection.output.heightDp,
                    projection.output.smallestWidthDp,
                    projection.output.densityDpi,
                    scope,
                ),
                actualSignature = ViewportRuntimeAudit.signature(
                    config.screenWidthDp,
                    config.screenHeightDp,
                    config.smallestScreenWidthDp,
                    config.densityDpi,
                    scope,
                ),
                writes = false,
            )
        }
    }

    private fun shouldApplyConfiguration(
        store: DpisConfigStore,
        packageName: String,
        policy: HookRuntimePolicy?,
        config: Configuration,
        route: RouteSnapshot,
    ): Boolean {
        return !(route.mode == ViewportApplyMode.SYSTEM &&
                route.targetSpec.isRelativeScale() &&
                RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                    store,
                    packageName,
                    policy,
                    config
                )) && route.mode != ViewportApplyMode.OFF
    }
}
