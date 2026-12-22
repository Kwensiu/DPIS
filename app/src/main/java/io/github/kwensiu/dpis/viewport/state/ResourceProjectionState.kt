package io.github.kwensiu.dpis.viewport.state

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

object ResourceProjectionState {
    internal val configurationProjectionByScope =
        ConcurrentHashMap<ProjectionKey, ConfigurationProjection>()
    internal val metricsProjectionByScope = ConcurrentHashMap<ProjectionKey, MetricsProjection>()
    internal val configurationBaselineByScope =
        ConcurrentHashMap<BaselineKey, ConfigurationBaseline>()
    internal val metricsBaselineByScope = ConcurrentHashMap<BaselineKey, MetricsBaseline>()
    internal val lastRejectedMetricsSourceByPackage =
        ConcurrentHashMap<String, RejectedMetricsRouteInput>()

    /**
     * Returns the projection only when it belongs to the current resource route.
     *
     * An identity can be reused across generations and a resource can have both display and
     * window projections.  Matching output geometry alone therefore cannot establish that the
     * current Configuration was produced by this route.
     */
    internal fun projectedConfiguration(
        identity: Any?,
        packageName: String?,
        generation: Long?,
        targetSpec: ViewportTargetSpec?,
        scope: String?,
        config: Configuration?,
    ): ConfigurationProjection? {
        if (identity == null || packageName.isNullOrBlank() || generation == null ||
            targetSpec == null || scope.isNullOrBlank() || config == null
        ) return null
        return configurationProjectionByScope[ProjectionKey(packageName, scope, identity)]
            ?.takeIf {
                it.generation == generation && it.targetSpec == targetSpec &&
                        it.scope == scope && it.matchesOutput(config)
            }
    }

    /**
     * Route-only fallback for callbacks whose wrapper identity differs from the reader hook's
     * identity (Resources versus ResourcesImpl). Every route discriminator and the complete
     * output geometry is still required; an old generation or another scope cannot match.
     */
    internal fun projectedConfigurationForRoute(
        packageName: String?,
        generation: Long?,
        targetSpec: ViewportTargetSpec?,
        scope: String?,
        config: Configuration?,
    ): ConfigurationProjection? {
        if (packageName.isNullOrBlank() || generation == null || targetSpec == null ||
            scope.isNullOrBlank() || config == null
        ) return null
        return configurationProjectionByScope.entries.firstOrNull { (key, projection) ->
            key.packageName == packageName && key.scope == scope &&
                    projection.generation == generation && projection.targetSpec == targetSpec &&
                    projection.scope == scope && projection.matchesOutput(config)
        }?.value
    }

    /** True only when this identity carries a projection from the exact current route. */
    internal fun hasProjectedConfiguration(
        identity: Any?,
        packageName: String?,
        generation: Long?,
        targetSpec: ViewportTargetSpec?,
        scope: String?,
        config: Configuration?,
    ): Boolean = projectedConfiguration(
        identity, packageName, generation, targetSpec, scope, config,
    ) != null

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
    internal data class BaselineKey(
        val packageName: String,
        val scope: String,
        val scopeIdentity: Any? = null,
    )

    internal data class ConfigurationBaseline(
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

    internal data class MetricsBaseline(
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

    internal data class ConfigurationSource(
        val widthDp: Int,
        val heightDp: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
    ) {
        fun project(
            targetDensityDpi: Int,
            writeTargetDensity: Boolean = true,
        ): ConfigurationResult {
            val scale = densityDpi.toFloat() / targetDensityDpi
            return ConfigurationResult(
                scaleDp(widthDp, scale),
                scaleDp(heightDp, scale),
                scaleDp(smallestWidthDp, scale),
                if (writeTargetDensity) targetDensityDpi else densityDpi,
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

    internal data class ConfigurationResult(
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

    internal data class RejectedConfigurationInput(
        val widthDp: Int,
        val heightDp: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
        val scope: String,
    ) {
        fun matches(config: Configuration, requestedScope: String): Boolean =
            scope == requestedScope &&
                    widthDp == config.screenWidthDp &&
                    heightDp == config.screenHeightDp &&
                    smallestWidthDp == config.smallestScreenWidthDp &&
                    densityDpi == config.densityDpi
    }

    internal data class ConfigurationProjection(
        val targetSpec: ViewportTargetSpec,
        val generation: Long,
        val scope: String,
        val source: ConfigurationSource,
        val output: ConfigurationResult,
        /** Density used to convert the source dp geometry into the recorded output pixels. */
        val pixelDensityDpi: Int? = null,
        /**
         * WHY. Repeated foreign Configuration reads can otherwise re-run the same failed baseline
         * lookup and increment audit counters on the UI thread.
         * WHAT. The last exact input declined because this route had no recorded source baseline;
         * compare its primitive fields before building a diagnostic signature string.
         * WHEN TO OVERTURN. Clear or remove this memo if baseline availability or route changes
         * without changing the projection key; current code retries whenever a baseline appears.
         */
        val lastRejectedSourceInput: RejectedConfigurationInput? = null,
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

    /**
     * WHY. A foreign metrics density can recur after another instance projected the package,
     * while this resource has no source baseline of its own.
     * WHAT. Retain the primitive fields needed to identify the rejected input without a formatted
     * signature allocation on each repeat.
     * WHEN TO OVERTURN. Remove this tuple once each Metrics instance always has a baseline.
     */
    internal data class RejectedMetricsSourceInput(
        val widthPixels: Int,
        val heightPixels: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
        val scope: String,
    ) {
        fun matches(metrics: DisplayMetrics, requestedScope: String): Boolean =
            scope == requestedScope &&
                    widthPixels == metrics.widthPixels &&
                    heightPixels == metrics.heightPixels &&
                    smallestWidthDp == (sourceSmallestWidthDpFromPixels(
                metrics.widthPixels,
                metrics.heightPixels,
                metrics.densityDpi
            ) ?: 0) &&
                    densityDpi == metrics.densityDpi
    }

    /**
     * WHY. Metrics projections are per Resources identity, but a foreign density from the same
     * upstream writer can recur with different pixel extents across those identities.
     * WHAT. Qualify one rejected foreign density by package route, generation, and scope; the
     * caller has already checked that this instance has no baseline and the density is neither
     * its own source nor an exact output geometry.
     * WHEN TO OVERTURN. Narrow the key back to full geometry if any rejected density can be
     * corrected differently based only on width/height after those per-instance guards.
     */
    internal data class RejectedMetricsRouteInput(
        val targetSpec: ViewportTargetSpec,
        val generation: Long,
        val scope: String,
        val widthPixels: Int,
        val heightPixels: Int,
        val smallestWidthDp: Int,
        val densityDpi: Int,
    ) {
        fun matches(
            route: RouteSnapshot,
            requestedScope: String,
            requestedWidthPixels: Int,
            requestedHeightPixels: Int,
            requestedSmallestWidthDp: Int,
            requestedDensityDpi: Int,
        ): Boolean =
            targetSpec == route.targetSpec &&
                    generation == route.generation &&
                    scope == requestedScope &&
                    widthPixels == requestedWidthPixels &&
                    heightPixels == requestedHeightPixels &&
                    smallestWidthDp == requestedSmallestWidthDp &&
                    densityDpi == requestedDensityDpi
    }

    internal data class MetricsProjection(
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
        /**
         * WHY. Repeated foreign Metrics callbacks for this instance can retry a missing-baseline
         * lookup even when the input is unchanged.
         * WHAT. Memoize this projection key's most recently declined primitive metrics tuple.
         * WHEN TO OVERTURN. Remove this field if the route-wide memo fully replaces local state or
         * every projection update replaces this record before a repeat can occur.
         */
        val lastRejectedSourceInput: RejectedMetricsSourceInput? = null,
    ) {
        fun matchesRoute(route: RouteSnapshot, requestedScope: String): Boolean =
            generation == route.generation && scope == requestedScope && targetSpec == route.targetSpec
    }

    internal class ProjectionKey(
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

    internal data class RouteSnapshot(
        val targetSpec: ViewportTargetSpec,
        val mode: String,
        val generation: Long,
        val owner: RuntimeOwner,
        val requestedMode: String = mode,
        val autoFallbackAllowed: Boolean = false,
    )

    internal fun sourceSmallestWidthDpFromPixels(
        widthPixels: Int,
        heightPixels: Int,
        densityDpi: Int
    ): Int? {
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
