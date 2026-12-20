package io.github.kwensiu.dpis.runtime.resources

import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.diagnostics.viewport.ViewportAuditObservation
import io.github.kwensiu.dpis.diagnostics.viewport.ViewportRuntimeAudit
import io.github.kwensiu.dpis.viewport.RelativeViewportOwnership
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.BaselineKey
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.ProjectionKey
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.RejectedMetricsRouteInput
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.RejectedMetricsSourceInput
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState.RouteSnapshot
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState

internal object MetricsProjection {
    // Keep scaledDensity reads and writes aligned with framework resource emulation.
    @Suppress("DEPRECATION")
    fun apply(
        metrics: DisplayMetrics,
        packageName: String,
        store: DpisConfigStore,
        fontScale: Float?,
        policy: HookRuntimePolicy?,
        scope: String,
        scopeIdentity: Any?,
        frozenRoute: AppProcessDensityProjection.ViewportRouteContext?,
        route: RouteSnapshot,
    ): Boolean {
        /**
         * The system route is applied inside the app process.
         *
         * This used to decline every write on the theory that system_server owns the
         * display projection and the app process must not rewrite the same
         * `DisplayMetrics`. On device system_server never wrote it, and the app process
         * did not either, so the projection reached the `Configuration` and never the
         * density. The decline removed the only writer instead of protecting one.
         *
         * The metrics instance this projection receives is a scratch object anyway; the
         * value reaches readers through `ResourcesImpl.mMetrics` (see
         * `ResourcesImplStoredMetrics`). The owner field still records which layer produced
         * the target, it no longer decides whether the value may be applied.
         */
        if (route.mode == ViewportApplyMode.SYSTEM) {
            ProjectionSources.recordProjectionInvariant(
                packageName,
                route,
                scope,
                "system_owner_app_process_applies"
            )
        }
        if (frozenRoute != null) {
            if (frozenRoute.packageName != packageName) return false
        } else if (!shouldApplyMetrics(store, packageName, metrics, route, policy)) {
            return false
        }
        val key = ProjectionKey(packageName, scope, scopeIdentity)
        val baseline = ResourceProjectionState.metricsBaselineByScope[BaselineKey(
            packageName,
            scope,
            scopeIdentity
        )]
            ?.takeIf { it.generation == route.generation && it.targetSpec == route.targetSpec }
        val previous = ResourceProjectionState.metricsProjectionByScope[key]
            ?.takeIf { it.matchesRoute(route, scope) }
        val rejectedInput = RejectedMetricsSourceInput(
            metrics.widthPixels,
            metrics.heightPixels,
            ProjectionSources.sourceSmallestWidthDp(metrics) ?: 0,
            metrics.densityDpi,
            scope,
        )
        val outputGeometryMatches = previous != null &&
                metrics.densityDpi == previous.outputDensityDpi &&
                metrics.widthPixels == previous.widthPixels &&
                metrics.heightPixels == previous.heightPixels
        val hasUnknownSourceDensity = previous != null && !outputGeometryMatches &&
                metrics.densityDpi != previous.sourceDensityDpi
        /**
         * Many resource identities can receive the same foreign Metrics input. This one-slot
         * package memo shares that refusal only while route, scope and input still match.
         * Remove it only if an equivalent baseline is guaranteed for every identity.
         */
        if (baseline == null && hasUnknownSourceDensity &&
            ResourceProjectionState.lastRejectedMetricsSourceByPackage[packageName]?.matches(
                route,
                scope,
                metrics.widthPixels,
                metrics.heightPixels,
                ProjectionSources.sourceSmallestWidthDp(metrics) ?: 0,
                metrics.densityDpi,
            ) == true
        ) {
            return false
        }
        if (previous?.lastRejectedSourceInput?.matches(
                metrics,
                scope
            ) == true && baseline == null
        ) {
            return false
        }
        if (previous?.lastRejectedSourceInput != null) {
            ResourceProjectionState.metricsProjectionByScope[key] =
                previous.copy(lastRejectedSourceInput = null)
        }
        if (previous == null && baseline != null) {
            val baselineTarget = ProjectionSources.targetDensityDpi(
                route.targetSpec, baseline.sourceDensityDpi, baseline.sourceSmallestWidthDp,
            )
            if (baselineTarget != null && metrics.densityDpi == baselineTarget &&
                metrics.widthPixels == baseline.sourceWidthPixels &&
                metrics.heightPixels == baseline.sourceHeightPixels
            ) return true
        }
        val sourceDensityDpi: Int
        val sourceSmallestWidthDp: Int
        when {
            previous == null && baseline != null -> {
                if (!baseline.matchesSource(metrics)) {
                    ProjectionSources.recordProjectionInvariant(
                        packageName,
                        route,
                        scope,
                        "metrics_baseline_mismatch"
                    )
                    return false
                }
                sourceDensityDpi = baseline.sourceDensityDpi
                sourceSmallestWidthDp = baseline.sourceSmallestWidthDp
            }

            previous == null -> {
                if (scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
                    scopeIdentity == null
                ) {
                    ProjectionSources.recordProjectionInvariant(
                        packageName,
                        route,
                        scope,
                        "metrics_display_baseline_missing",
                    )
                    return false
                }
                /**
                 * A metrics object already at the published target is a result, not a source.
                 *
                 * WHAT IT IS FOR. This branch runs when the instance has no recorded
                 * baseline and no recorded projection, so the current density is normally the
                 * untouched physical value and becomes the source. That assumption breaks when
                 * another route projected this instance first: `ResourcesImpl` and
                 * `ResourcesManager` both write before the read callback arrives.
                 *
                 * WHY IT MATTERS. Taking a projected density as the source applies the scale a
                 * second time. On 2026-11-18 a compat capture showed the chain
                 * 480 -> 404 -> 340 -> 285 in one process, and 1.19 squared is the ~140% the
                 * user reported instead of the configured 119%.
                 *
                 * WHEN TO OVERTURN. When a baseline is guaranteed to exist before any route
                 * can project an instance, this check becomes unreachable and should be
                 * removed with the baseline-absence branch it guards.
                 */
                val published = VirtualDisplayState.findDisplayRecordForTarget(
                    packageName,
                    route.targetSpec,
                    true,
                    route.generation,
                )?.virtualDisplayResult
                if (published != null && published.densityDpi > 0 &&
                    metrics.densityDpi == published.densityDpi
                ) {
                    if (ViewportRuntimeAudit.isCaptureActive()) {
                        val inputSignature = ViewportRuntimeAudit.signature(
                            metrics.widthPixels,
                            metrics.heightPixels,
                            ProjectionSources.sourceSmallestWidthDp(metrics) ?: 0,
                            metrics.densityDpi,
                            scope,
                        )
                        ViewportRuntimeAudit.observeIfActive {
                            ViewportAuditObservation(
                                packageName = packageName,
                                generation = route.generation,
                                owner = route.owner,
                                actor = RuntimeOwner.APP_PROCESS,
                                scope = scope,
                                sourceSignature = inputSignature,
                                inputSignature = inputSignature,
                                expectedSignature = inputSignature,
                                actualSignature = inputSignature,
                                writes = false,
                            )
                        }
                    }
                    return true
                }
                sourceDensityDpi = metrics.densityDpi
                sourceSmallestWidthDp =
                    ProjectionSources.sourceSmallestWidthDp(metrics) ?: return false
            }

            outputGeometryMatches -> {
                sourceDensityDpi = previous.sourceDensityDpi
                sourceSmallestWidthDp = previous.sourceSmallestWidthDp
            }
            // A raw metrics callback at the frozen source density may begin a
            // legitimate geometry transition; projected-density input cannot.
            metrics.densityDpi == previous.sourceDensityDpi -> {
                sourceDensityDpi = previous.sourceDensityDpi
                sourceSmallestWidthDp =
                    ProjectionSources.sourceSmallestWidthDp(metrics) ?: return false
            }

            else -> {
                /**
                 * An unrecognised density is not a reason to decline; derive from the baseline.
                 *
                 * WHAT IT IS FOR. Reaching this branch means the incoming density is neither
                 * the recorded output nor the recorded source: some other writer replaced it.
                 * The project invariant is that a target is always derived from an immutable
                 * source baseline, never from whatever a previous callback left behind, so the
                 * recorded baseline is exactly the right input here.
                 *
                 * WHY DECLINING WAS WRONG. Declining left the caller's value in place. On
                 * 2026-11-18 a compat capture showed QQ's own design-width density (436)
                 * arriving through `updateConfiguration`, being rejected as
                 * `metrics_source_changed`, and then propagated unchanged to the stored
                 * metrics, so the application rendered at a density DPIS never chose.
                 *
                 * WHEN TO OVERTURN. When no writer other than DPIS can change the density of an
                 * instance, this branch becomes unreachable and the invariant record alone is
                 * enough.
                 */
                val recorded = ResourceProjectionState.metricsBaselineByScope[BaselineKey(
                    packageName,
                    scope,
                    scopeIdentity
                )]
                    ?.takeIf { it.generation == route.generation && it.targetSpec == route.targetSpec }
                if (recorded == null) {
                    ResourceProjectionState.metricsProjectionByScope[key] = previous.copy(
                        lastRejectedSourceInput = rejectedInput,
                    )
                    ResourceProjectionState.lastRejectedMetricsSourceByPackage[packageName] =
                        RejectedMetricsRouteInput(
                            route.targetSpec,
                            route.generation,
                            scope,
                            metrics.widthPixels,
                            metrics.heightPixels,
                            ProjectionSources.sourceSmallestWidthDp(metrics) ?: 0,
                            metrics.densityDpi,
                        )
                    ProjectionSources.recordProjectionInvariant(
                        packageName,
                        route,
                        scope,
                        "metrics_source_changed"
                    )
                    return false
                }
                ProjectionSources.recordProjectionInvariant(
                    packageName,
                    route,
                    scope,
                    "metrics_source_replaced"
                )
                sourceDensityDpi = recorded.sourceDensityDpi
                sourceSmallestWidthDp = recorded.sourceSmallestWidthDp
            }
        }
        val targetDensityDpi = ProjectionSources.targetDensityDpi(
            route.targetSpec,
            sourceDensityDpi,
            sourceSmallestWidthDp,
        ) ?: return false
        val resolvedFontScale = fontScale?.takeIf { it > 0f } ?: if (metrics.density > 0f) {
            metrics.scaledDensity / metrics.density
        } else {
            1f
        }
        if (previous?.let {
                outputGeometryMatches && it.targetSpec == route.targetSpec &&
                        targetDensityDpi == it.outputDensityDpi
            } == true
        ) {
            metrics.scaledDensity = metrics.density * resolvedFontScale
            if (ViewportRuntimeAudit.isCaptureActive()) {
                val inputSignature = ViewportRuntimeAudit.signature(
                    metrics.widthPixels,
                    metrics.heightPixels,
                    ProjectionSources.sourceSmallestWidthDp(metrics) ?: 0,
                    metrics.densityDpi,
                    scope,
                )
                val sourceSignature = ViewportRuntimeAudit.signature(
                    metrics.widthPixels,
                    metrics.heightPixels,
                    sourceSmallestWidthDp,
                    sourceDensityDpi,
                    scope,
                )
                val targetSignature = ViewportRuntimeAudit.signature(
                    metrics.widthPixels,
                    metrics.heightPixels,
                    0,
                    targetDensityDpi,
                    scope,
                )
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
            }
            return true
        }
        val auditInputSignature = if (ViewportRuntimeAudit.isCaptureActive()) {
            ViewportRuntimeAudit.signature(
                rejectedInput.widthPixels,
                rejectedInput.heightPixels,
                rejectedInput.smallestWidthDp,
                rejectedInput.densityDpi,
                rejectedInput.scope,
            )
        } else {
            null
        }
        DensityWriteTrace.instant(
            "app_process_metrics",
            targetDensityDpi,
            "from=${sourceDensityDpi}",
        )
        val effectStart = ViewportRuntimeAudit.startTiming()
        metrics.densityDpi = targetDensityDpi
        metrics.density = targetDensityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        metrics.scaledDensity = metrics.density * resolvedFontScale
        val effectTiming = ViewportRuntimeAudit.finishTiming(effectStart)
        if (auditInputSignature != null && ViewportRuntimeAudit.isCaptureActive()) {
            val sourceSignature = ViewportRuntimeAudit.signature(
                metrics.widthPixels,
                metrics.heightPixels,
                sourceSmallestWidthDp,
                sourceDensityDpi,
                scope,
            )
            val targetSignature = ViewportRuntimeAudit.signature(
                metrics.widthPixels,
                metrics.heightPixels,
                0,
                targetDensityDpi,
                scope,
            )
            ViewportRuntimeAudit.observeIfActive {
                ViewportAuditObservation(
                    packageName = packageName,
                    generation = route.generation,
                    owner = route.owner,
                    actor = RuntimeOwner.APP_PROCESS,
                    scope = scope,
                    sourceSignature = sourceSignature,
                    inputSignature = auditInputSignature,
                    expectedSignature = targetSignature,
                    actualSignature = ViewportRuntimeAudit.signature(
                        metrics.widthPixels,
                        metrics.heightPixels,
                        0,
                        metrics.densityDpi,
                        scope,
                    ),
                    writes = true,
                    timing = effectTiming,
                    /**
                     * This write applies a target the system route resolved.
                     *
                     * The system route owns the value; the app process is the layer that
                     * reaches the reader, because system_server never applied it (every
                     * relayout and config mutation reported `status=unchanged`). Without this
                     * flag the audit reports the normal path as an owner conflict, which is
                     * how 292 conflicts accumulated in one QQ capture.
                     */
                    consumesSystemResult = route.owner == RuntimeOwner.SYSTEM_SERVER,
                )
            }
        }
        ResourceProjectionState.metricsProjectionByScope[key] =
            ResourceProjectionState.MetricsProjection(
                targetSpec = route.targetSpec,
                generation = route.generation,
                scope = scope,
                sourceDensityDpi = sourceDensityDpi,
                sourceSmallestWidthDp = sourceSmallestWidthDp,
                sourceWidthPixels = metrics.widthPixels,
                sourceHeightPixels = metrics.heightPixels,
                widthPixels = metrics.widthPixels,
                heightPixels = metrics.heightPixels,
                outputDensityDpi = targetDensityDpi,
            )
        return true
    }

    private fun shouldApplyMetrics(
        store: DpisConfigStore,
        packageName: String,
        metrics: DisplayMetrics,
        route: RouteSnapshot,
        policy: HookRuntimePolicy?,
    ): Boolean {
        return !(route.mode == ViewportApplyMode.SYSTEM &&
                RelativeViewportOwnership.metricsCarryRelativeResult(
                    store,
                    packageName,
                    metrics.densityDpi,
                    metrics.widthPixels,
                    metrics.heightPixels,
                    policy,
                )) && route.mode != ViewportApplyMode.OFF
    }
}
