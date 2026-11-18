package com.dpis.module.viewport

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DensityWriteTrace
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.viewport.diagnostics.ViewportAuditObservation
import com.dpis.module.viewport.diagnostics.ViewportRuntimeAudit
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.policy.ViewportProjectionDecision
import com.dpis.module.viewport.ResourcesMetricsReadReuse
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** App-process DPI projection shared by compat and system fallback paths. */
object AppProcessDensityProjection {
    data class ViewportRouteContext(
        val packageName: String,
        val generation: Long,
        val owner: RuntimeOwner,
        val mode: String,
        val targetSpec: ViewportTargetSpec,
    )

    /**
     * The projection this process generation settled on, keyed by package and
     * generation.
     *
     * `ResourcesImpl` resolves it from the marker and applies it to the
     * `Configuration`. `Resources.getDisplayMetrics()` runs 40+ times per session and
     * reads the same process, so it must be able to obtain the settled value without
     * repeating ownership, marker and lane resolution on every read: that repetition is
     * the cost the 2026-11-13 jank capture measured.
     *
     * The key deliberately excludes the scope. On device one generation settles on one
     * target even though four `ResourcesImpl` identities project it
     * (`viewport.target/gen1_win_428x760_dpi404 = 1` on 2026-11-17).
     */
    private val settledTargetByGeneration = ConcurrentHashMap<String, ViewportOverride.Result>()
    private val settledDisplayDensityByGeneration = ConcurrentHashMap<String, Int>()

    /** Records the projection this generation settled on. */
    @JvmStatic
    fun recordSettledTarget(
        packageName: String?,
        generation: Long,
        result: ViewportOverride.Result?,
    ) {
        if (packageName.isNullOrBlank() || result == null) return
        if (result.widthDp <= 0 || result.heightDp <= 0 || result.densityDpi <= 0) return
        settledTargetByGeneration[packageName + "|" + generation] = result
    }

    /**
     * The settled projection for this generation, or null when nothing was recorded.
     *
     * A null result means "no projection was settled", not "the projection is the
     * identity": the caller must leave the metrics untouched rather than substitute a
     * value of its own.
     */
    @JvmStatic
    fun settledTargetFor(packageName: String?, generation: Long): ViewportOverride.Result? {
        if (packageName.isNullOrBlank()) return null
        return settledTargetByGeneration[packageName + "|" + generation]
    }

    /**
     * Records the settled density for the default Display APIs in this generation.
     *
     * WHAT IT IS FOR. Compat routes keep one DISPLAY-owned density so DisplayMetrics and
     * Resources can agree without resolving a second target from UNKNOWN input.
     *
     * WHY THE SCOPE IS REQUIRED. ResourcesImpl may also settle a WINDOW density. Publishing
     * that value as the process Display density would leak a window projection to callers of
     * Display.getMetrics, so only an explicitly DISPLAY-scoped result is admitted.
     *
     * WHEN TO OVERTURN. When Display APIs read the same ResourcesImpl.mMetrics object, this
     * cross-surface slot is redundant and can be removed with its consumer.
     */
    @JvmStatic
    fun recordSettledDisplayDensity(
        packageName: String?,
        generation: Long,
        densityDpi: Int,
        scope: String?,
    ) {
        if (packageName.isNullOrBlank() || densityDpi <= 0 ||
            scope != ViewportSourceSnapshot.SCOPE_DISPLAY
        ) return
        settledDisplayDensityByGeneration[packageName + "|" + generation] = densityDpi
    }

    @JvmStatic
    fun settledDisplayDensityFor(packageName: String?, generation: Long): Int? {
        if (packageName.isNullOrBlank()) return null
        return settledDisplayDensityByGeneration[packageName + "|" + generation]
    }

    private val configurationProjectionByScope = ConcurrentHashMap<ProjectionKey, ConfigurationProjection>()
    private val metricsProjectionByScope = ConcurrentHashMap<ProjectionKey, MetricsProjection>()
    private val configurationBaselineByScope = ConcurrentHashMap<BaselineKey, ConfigurationBaseline>()
    private val metricsBaselineByScope = ConcurrentHashMap<BaselineKey, MetricsBaseline>()

    @JvmStatic
    fun registerDisplayBaseline(
        packageName: String,
        generation: Long,
        targetSpec: ViewportTargetSpec,
        config: Configuration,
        metrics: DisplayMetrics,
        scopeIdentity: Any? = null,
    ) {
        if (!isValidConfigurationSource(config) ||
            !ResourcesMetricsReadReuse.isValidViewportSource(metrics)
        ) return
        val key = BaselineKey(packageName, ViewportSourceSnapshot.SCOPE_DISPLAY, scopeIdentity)
        configurationBaselineByScope[key] = ConfigurationBaseline(
            generation, targetSpec, ConfigurationSource.from(config),
        )
        sourceSmallestWidthDp(metrics)?.let { smallestWidthDp ->
            metricsBaselineByScope[key] = MetricsBaseline(
                generation, targetSpec, metrics.densityDpi, smallestWidthDp,
                metrics.widthPixels, metrics.heightPixels,
            )
        }
    }
    /**
     * The immutable source density recorded for this process generation.
     *
     * Callers that project a metrics object must derive from this value rather than
     * from whatever the current configuration already carries: a configuration that
     * has been projected once holds a derived density, and deriving again from it
     * applies the scale twice.
     */
    /**
     * The recorded source density for one resource instance, or null when none exists.
     *
     * WHAT IT IS FOR. Callers derive a target from this value instead of from whatever
     * the configuration currently carries. A configuration that has been projected once
     * holds a derived density, so deriving again from it applies the scale twice: QQ's
     * 480 base became 432, a second pass turned 432 into 486, and
     * `GlobalDisplayMetricsManager.checkDensity` saw two different densities and killed
     * the process.
     *
     * WHY IT TAKES AN INSTANCE. The baseline is recorded per resource instance because a
     * process holds several `Resources` objects with different configurations. A caller
     * that omits the instance reads the null-keyed entry, finds nothing, records a new
     * baseline and overwrites the entry the projection consults, which turns a projected
     * density into a recorded source. That is the path that produced 95043
     * `metrics_source_changed` records in a 31 s compat capture on 2026-11-18.
     *
     * WHEN TO OVERTURN. When a projection is proven derivable from one source per process
     * generation regardless of instance, the instance argument becomes redundant and the
     * key collapses back to package and scope.
     */
    @JvmStatic
    fun sourceDensityDpiFor(
        packageName: String?,
        scope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ): Int? {
        if (packageName.isNullOrBlank()) return null
        val baseline = metricsBaselineByScope[BaselineKey(packageName, scope)] ?: return null
        return baseline.sourceDensityDpi.takeIf { it > 0 }
    }

    private val fallbackRoutesByPackage = ConcurrentHashMap<String, RouteSnapshot>()

    @JvmStatic
    fun applyConfiguration(
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        scope: String = ViewportSourceSnapshot.SCOPE_UNKNOWN,
        scopeIdentity: Any? = null,
        frozenRoute: ViewportRouteContext? = null,
    ): Boolean {
        if (config == null || packageName.isNullOrBlank() || store == null) return false
        if (!isValidConfigurationSource(config)) {
            recordInvalidSource(packageName, scope, "configuration")
            return false
        }
        val route = frozenRoute?.toSnapshot() ?: routeSnapshot(store, packageName, policy)
        val decision = ViewportProjectionDecision.resolve(route.owner, scope)
        if (!decision.allowsAppProcessResourceProjection) {
            recordProjectionInvariant(packageName, route, scope, decision.reason)
            return false
        }
        if (frozenRoute != null) {
            if (frozenRoute.packageName != packageName) return false
        } else if (!shouldApplyConfiguration(store, packageName, policy, config, route)) {
            return false
        }
        val inputSignature = ViewportRuntimeAudit.signature(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            config.densityDpi,
            scope,
        )
        val key = ProjectionKey(packageName, scope, scopeIdentity)
        val baseline = configurationBaselineByScope[BaselineKey(packageName, scope, scopeIdentity)]
            ?.takeIf { it.generation == route.generation && it.targetSpec == route.targetSpec }
        val previous = configurationProjectionByScope[key]
            ?.takeIf { it.matchesRoute(route, scope) }
        if (previous == null && baseline != null) {
            val baselineTarget = targetDensityDpi(
                route.targetSpec, baseline.source.densityDpi, baseline.source.smallestWidthDp,
            )?.let { baseline.source.project(it) }
            if (baselineTarget?.matches(config) == true) return true
        }
        if (previous?.matchesOutput(config) == true) {
            observeStableConfiguration(packageName, route, scope, previous, config)
            return true
        }
        val source = when {
            previous == null && baseline != null -> {
                if (!baseline.matchesSource(config)) {
                    recordProjectionInvariant(packageName, route, scope, "configuration_baseline_mismatch")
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
                val published = VirtualDisplayState.getForPackage(packageName)
                    ?: VirtualDisplayState.get()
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
                val recorded = configurationBaselineByScope[BaselineKey(packageName, scope, scopeIdentity)]
                    ?.takeIf { it.generation == route.generation && it.targetSpec == route.targetSpec }
                if (recorded == null) {
                    recordProjectionInvariant(packageName, route, scope, "configuration_source_changed")
                    return false
                }
                recordProjectionInvariant(packageName, route, scope, "configuration_source_replaced")
                recorded.source
            }
        }
        val targetDensityDpi = targetDensityDpi(
            route.targetSpec,
            source.densityDpi,
            source.smallestWidthDp,
        ) ?: return false
        val target = source.project(targetDensityDpi)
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
        configurationProjectionByScope[key] = ConfigurationProjection(
            route.targetSpec,
            route.generation,
            scope,
            source,
            target,
        )
        return true
    }

    @JvmStatic
    fun applyMetrics(
        metrics: DisplayMetrics?,
        packageName: String?,
        store: DpisConfigStore?,
        fontScale: Float? = null,
        policy: HookRuntimePolicy? = null,
        scope: String = ViewportSourceSnapshot.SCOPE_UNKNOWN,
        scopeIdentity: Any? = null,
        frozenRoute: ViewportRouteContext? = null,
    ): Boolean {
        if (metrics == null || packageName.isNullOrBlank() || store == null) return false
        if (!ResourcesMetricsReadReuse.isValidViewportSource(metrics)) {
            recordInvalidSource(packageName, scope, "metrics")
            return false
        }
        val route = frozenRoute?.toSnapshot() ?: routeSnapshot(store, packageName, policy)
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
            recordProjectionInvariant(packageName, route, scope, "system_owner_app_process_applies")
        }
        if (frozenRoute != null) {
            if (frozenRoute.packageName != packageName) return false
        } else if (!shouldApplyMetrics(store, packageName, metrics, route, policy)) {
            return false
        }
        val inputSignature = ViewportRuntimeAudit.signature(
            metrics.widthPixels,
            metrics.heightPixels,
            sourceSmallestWidthDp(metrics) ?: 0,
            metrics.densityDpi,
            scope,
        )
        val key = ProjectionKey(packageName, scope, scopeIdentity)
        val baseline = metricsBaselineByScope[BaselineKey(packageName, scope, scopeIdentity)]
            ?.takeIf { it.generation == route.generation && it.targetSpec == route.targetSpec }
        val previous = metricsProjectionByScope[key]
            ?.takeIf { it.matchesRoute(route, scope) }
        if (previous == null && baseline != null) {
            val baselineTarget = targetDensityDpi(
                route.targetSpec, baseline.sourceDensityDpi, baseline.sourceSmallestWidthDp,
            )
            if (baselineTarget != null && metrics.densityDpi == baselineTarget &&
                metrics.widthPixels == baseline.sourceWidthPixels &&
                metrics.heightPixels == baseline.sourceHeightPixels
            ) return true
        }
        val outputGeometryMatches = previous != null &&
            metrics.densityDpi == previous.outputDensityDpi &&
            metrics.widthPixels == previous.widthPixels &&
            metrics.heightPixels == previous.heightPixels
        val sourceDensityDpi: Int
        val sourceSmallestWidthDp: Int
        when {
            previous == null && baseline != null -> {
                if (!baseline.matchesSource(metrics)) {
                    recordProjectionInvariant(packageName, route, scope, "metrics_baseline_mismatch")
                    return false
                }
                sourceDensityDpi = baseline.sourceDensityDpi
                sourceSmallestWidthDp = baseline.sourceSmallestWidthDp
            }
            previous == null -> {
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
                val published = VirtualDisplayState.getForPackage(packageName)
                    ?: VirtualDisplayState.get()
                if (published != null && published.densityDpi > 0 &&
                    metrics.densityDpi == published.densityDpi
                ) {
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
                    return true
                }
                sourceDensityDpi = metrics.densityDpi
                sourceSmallestWidthDp = sourceSmallestWidthDp(metrics) ?: return false
            }
            outputGeometryMatches -> {
                sourceDensityDpi = previous.sourceDensityDpi
                sourceSmallestWidthDp = previous.sourceSmallestWidthDp
            }
            // A raw metrics callback at the frozen source density may begin a
            // legitimate geometry transition; projected-density input cannot.
            metrics.densityDpi == previous.sourceDensityDpi -> {
                sourceDensityDpi = previous.sourceDensityDpi
                sourceSmallestWidthDp = sourceSmallestWidthDp(metrics) ?: return false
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
                val recorded = metricsBaselineByScope[BaselineKey(packageName, scope, scopeIdentity)]
                    ?.takeIf { it.generation == route.generation && it.targetSpec == route.targetSpec }
                if (recorded == null) {
                    recordProjectionInvariant(packageName, route, scope, "metrics_source_changed")
                    return false
                }
                recordProjectionInvariant(packageName, route, scope, "metrics_source_replaced")
                sourceDensityDpi = recorded.sourceDensityDpi
                sourceSmallestWidthDp = recorded.sourceSmallestWidthDp
            }
        }
        val targetDensityDpi = targetDensityDpi(
            route.targetSpec,
            sourceDensityDpi,
            sourceSmallestWidthDp,
        ) ?: return false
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
            "app_process_metrics",
            targetDensityDpi,
            "from=${sourceDensityDpi}",
        )
        val effectStart = ViewportRuntimeAudit.startTiming()
        metrics.densityDpi = targetDensityDpi
        metrics.density = targetDensityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        metrics.scaledDensity = metrics.density * resolvedFontScale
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
        metricsProjectionByScope[key] = MetricsProjection(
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

    private fun observeStableConfiguration(
        packageName: String,
        route: RouteSnapshot,
        scope: String,
        projection: ConfigurationProjection,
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

    private fun recordProjectionInvariant(
        packageName: String,
        route: RouteSnapshot,
        scope: String,
        reason: String,
    ) {
        RuntimeHotPathEvents.countRoute(
            "viewport_audit",
            "SOURCE_INVARIANT_FAILURE/$reason",
        )
        RuntimeHotPathEvents.countRouteOnce(
            "viewport_audit",
            "SOURCE_INVARIANT_FAILURE",
            "$packageName|${route.generation}|$scope|$reason",
            "package=$packageName, generation=${route.generation}, owner=${route.owner}, scope=$scope, reason=$reason",
        )
    }

    private fun recordInvalidSource(packageName: String, scope: String, kind: String) {
        RuntimeHotPathEvents.countRouteOnce(
            "viewport_audit",
            "INVALID_SOURCE",
            "$packageName|$scope|$kind",
            "package=$packageName, scope=$scope, source=$kind",
        )
    }

    private fun isValidConfigurationSource(config: Configuration): Boolean =
        config.screenWidthDp > 0 &&
            config.screenHeightDp > 0 &&
            config.smallestScreenWidthDp > 0 &&
            config.densityDpi > 0

    private fun targetDensityDpi(
        targetSpec: ViewportTargetSpec,
        sourceDensityDpi: Int,
        sourceSmallestWidthDp: Int,
    ): Int? {
        if (sourceDensityDpi <= 0 || sourceSmallestWidthDp <= 0) return null
        if (!targetSpec.isEnabled) return null
        val targetSmallestWidthDp = if (targetSpec.isRelativeScale) {
            (sourceSmallestWidthDp * targetSpec.scaleMilliPercent() / 100000f).roundToInt()
        } else {
            targetSpec.absoluteWidthDp()
        }
        if (targetSmallestWidthDp <= 0) return sourceDensityDpi
        return (sourceDensityDpi.toFloat() * sourceSmallestWidthDp / targetSmallestWidthDp)
            .roundToInt()
            .coerceAtLeast(1)
    }

    private fun shouldApplyConfiguration(
        store: DpisConfigStore,
        packageName: String,
        policy: HookRuntimePolicy?,
        config: Configuration,
        route: RouteSnapshot,
    ): Boolean {
        if (route.mode == ViewportApplyMode.SYSTEM &&
            route.targetSpec.isRelativeScale &&
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(store, packageName, policy, config)
        ) {
            return false
        }
        return route.mode != ViewportApplyMode.OFF
    }

    private fun shouldApplyMetrics(
        store: DpisConfigStore,
        packageName: String,
        metrics: DisplayMetrics,
        route: RouteSnapshot,
        policy: HookRuntimePolicy?,
    ): Boolean {
        if (route.mode == ViewportApplyMode.SYSTEM &&
            RelativeViewportOwnership.metricsCarryRelativeResult(
                store,
                packageName,
                metrics.densityDpi,
                metrics.widthPixels,
                metrics.heightPixels,
                policy,
            )
        ) {
            return false
        }
        return route.mode != ViewportApplyMode.OFF
    }

    @JvmStatic
    fun freezeRoute(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): ViewportRouteContext? {
        if (store == null || packageName.isNullOrBlank()) return null
        return routeSnapshot(store, packageName, policy).let {
            ViewportRouteContext(packageName, it.generation, it.owner, it.mode, it.targetSpec)
        }
    }

    private fun routeSnapshot(
        store: DpisConfigStore,
        packageName: String,
        policy: HookRuntimePolicy?,
    ): RouteSnapshot {
        ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.let { snapshot ->
            return RouteSnapshot(
                targetSpec = snapshot.viewport.targetSpec,
                mode = snapshot.viewport.mode,
                generation = snapshot.generation,
                owner = snapshot.viewport.owner,
            )
        }
        fallbackRoutesByPackage[packageName]?.let { return it }
        val systemHooksEnabled = policy?.systemServerHooksEnabled ?: store.isSystemServerHooksEnabled()
        val requestedMode = store.getTargetViewportApplyMode(packageName)
        val mode = EffectiveModeResolver.resolveViewportMode(
            requestedMode,
            systemHooksEnabled,
        )
        val resolved = RouteSnapshot(
            targetSpec = store.getTargetViewportSpec(packageName),
            mode = mode,
            generation = 0L,
            owner = if (mode == ViewportApplyMode.SYSTEM) {
                RuntimeOwner.UNRESOLVED
            } else {
                RuntimeOwner.APP_PROCESS
            },
        )
        return fallbackRoutesByPackage.putIfAbsent(packageName, resolved) ?: resolved
    }

    @JvmStatic
    fun isCompatRoute(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): Boolean {
        if (store == null || packageName.isNullOrBlank()) return false
        return routeSnapshot(store, packageName, policy).mode == ViewportApplyMode.COMPAT
    }

    @JvmStatic
    fun shouldProbeSystemServerOwnership(
        store: DpisConfigStore?,
        packageName: String?,
        policy: HookRuntimePolicy? = null,
    ): Boolean {
        if (store == null || packageName.isNullOrBlank()) return false
        val route = routeSnapshot(store, packageName, policy)
        return route.mode == ViewportApplyMode.SYSTEM && route.targetSpec.isRelativeScale
    }

    @JvmStatic
    fun resetForHotReload() {
        configurationProjectionByScope.clear()
        metricsProjectionByScope.clear()
        configurationBaselineByScope.clear()
        metricsBaselineByScope.clear()
        fallbackRoutesByPackage.clear()
        settledTargetByGeneration.clear()
        settledDisplayDensityByGeneration.clear()
        ViewportRuntimeAudit.resetForHotReload()
    }

    @JvmStatic
    fun resetForTest() {
        configurationProjectionByScope.clear()
        metricsProjectionByScope.clear()
        configurationBaselineByScope.clear()
        metricsBaselineByScope.clear()
        fallbackRoutesByPackage.clear()
        settledTargetByGeneration.clear()
        settledDisplayDensityByGeneration.clear()
        ViewportRuntimeAudit.resetForTest()
    }

    /**
     * Identity of one recorded source baseline.
     *
     * WHAT IT IS FOR. A baseline records the untouched source a projection is derived
     * from. It is keyed by the resource instance as well as the package and scope,
     * because one process holds several `Resources` objects whose configurations differ:
     * a compat capture on 2026-11-18 showed 428x874@404, 509x1119@340 and 360x736@480 in
     * the same process at the same time.
     *
     * WHY THE INSTANCE IS PART OF THE KEY. Without it the first registration wins and
     * every callback from another instance fails the exact comparison against it. That
     * showed up as 119847 configuration_baseline_mismatch and 103231
     * metrics_source_changed records in a 34 s compat capture, against 5 callbacks that
     * actually projected.
     *
     * WHEN TO OVERTURN. When a projection is proven to be derivable from one source per
     * process generation for every instance, which would make the instance part
     * redundant. That would show up as this key differing only by instance while every
     * instance carries the same source values.
     */
    private data class BaselineKey(
        val packageName: String,
        val scope: String,
        val scopeIdentity: Any? = null,
    )

    private data class ConfigurationBaseline(
        val generation: Long,
        val targetSpec: ViewportTargetSpec,
        val source: ConfigurationSource,
    ) {
        fun matchesSource(config: Configuration): Boolean =
            config.screenWidthDp == source.widthDp &&
                config.screenHeightDp == source.heightDp &&
                config.smallestScreenWidthDp == source.smallestWidthDp &&
                config.densityDpi == source.densityDpi
    }

    private data class MetricsBaseline(
        val generation: Long,
        val targetSpec: ViewportTargetSpec,
        val sourceDensityDpi: Int,
        val sourceSmallestWidthDp: Int,
        val sourceWidthPixels: Int,
        val sourceHeightPixels: Int,
    ) {
        fun matchesSource(metrics: DisplayMetrics): Boolean =
            metrics.densityDpi == sourceDensityDpi &&
                metrics.widthPixels == sourceWidthPixels &&
                metrics.heightPixels == sourceHeightPixels
    }

    private data class ConfigurationSource(
        val widthDp: Int,
        val heightDp: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
    ) {
        fun project(targetDensityDpi: Int): ConfigurationResult {
            val scale = densityDpi.toFloat() / targetDensityDpi
            return ConfigurationResult(
                scaleDp(widthDp, scale),
                scaleDp(heightDp, scale),
                scaleDp(smallestWidthDp, scale),
                targetDensityDpi,
            )
        }

        companion object {
            fun from(config: Configuration) = ConfigurationSource(
                config.screenWidthDp,
                config.screenHeightDp,
                config.smallestScreenWidthDp,
                config.densityDpi,
            )
        }
    }

    private data class ConfigurationResult(
        val widthDp: Int,
        val heightDp: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
    ) {
        fun matches(config: Configuration): Boolean =
            config.screenWidthDp == widthDp &&
                config.screenHeightDp == heightDp &&
                config.smallestScreenWidthDp == smallestWidthDp &&
                config.densityDpi == densityDpi

        fun applyTo(config: Configuration) {
            config.screenWidthDp = widthDp
            config.screenHeightDp = heightDp
            config.smallestScreenWidthDp = smallestWidthDp
            config.densityDpi = densityDpi
        }
    }

    private data class ConfigurationProjection(
        val targetSpec: ViewportTargetSpec,
        val generation: Long,
        val scope: String,
        val source: ConfigurationSource,
        val output: ConfigurationResult,
    ) {
        fun matchesRoute(route: RouteSnapshot, requestedScope: String): Boolean =
            generation == route.generation && scope == requestedScope && targetSpec == route.targetSpec

        fun matchesSource(config: Configuration): Boolean =
            config.screenWidthDp == source.widthDp &&
                config.screenHeightDp == source.heightDp &&
                config.smallestScreenWidthDp == source.smallestWidthDp &&
                config.densityDpi == source.densityDpi

        fun matchesOutput(config: Configuration): Boolean =
            config.screenWidthDp == output.widthDp &&
                config.screenHeightDp == output.heightDp &&
                config.smallestScreenWidthDp == output.smallestWidthDp &&
                config.densityDpi == output.densityDpi
    }

    private data class MetricsProjection(
        val targetSpec: ViewportTargetSpec,
        val generation: Long,
        val scope: String,
        val sourceDensityDpi: Int,
        val sourceSmallestWidthDp: Int,
        val sourceWidthPixels: Int,
        val sourceHeightPixels: Int,
        val widthPixels: Int,
        val heightPixels: Int,
        val outputDensityDpi: Int,
    ) {
        fun matchesRoute(route: RouteSnapshot, requestedScope: String): Boolean =
            generation == route.generation && scope == requestedScope && targetSpec == route.targetSpec
    }

    private class ProjectionKey(
        val packageName: String,
        val scope: String,
        val identity: Any?,
    ) {
        override fun equals(other: Any?): Boolean =
            other is ProjectionKey &&
                packageName == other.packageName &&
                scope == other.scope &&
                identity === other.identity

        override fun hashCode(): Int =
            31 * (31 * packageName.hashCode() + scope.hashCode()) +
                if (identity == null) 0 else System.identityHashCode(identity)
    }

    private data class RouteSnapshot(
        val targetSpec: ViewportTargetSpec,
        val mode: String,
        val generation: Long,
        val owner: RuntimeOwner,
    )

    private fun ViewportRouteContext.toSnapshot() = RouteSnapshot(
        targetSpec = targetSpec,
        mode = mode,
        generation = generation,
        owner = owner,
    )

    private fun sourceSmallestWidthDp(metrics: DisplayMetrics): Int? =
        sourceSmallestWidthDp(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)

    private fun sourceSmallestWidthDp(widthPixels: Int, heightPixels: Int, densityDpi: Int): Int? {
        if (densityDpi <= 0 || widthPixels <= 0 || heightPixels <= 0) return null
        val density = densityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        return minOf(
            (widthPixels / density).roundToInt(),
            (heightPixels / density).roundToInt(),
        ).takeIf { it > 0 }
    }

    private fun scaleDp(value: Int, scale: Float): Int =
        if (value == Configuration.SCREEN_WIDTH_DP_UNDEFINED) value
        else (value * scale).roundToInt()
}
