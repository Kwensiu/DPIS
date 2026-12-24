package io.github.kwensiu.dpis.viewport.state

import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.runtime.resources.ResourcesConfigurationReadReuse
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Reuses a resolved display-metrics read while the resource configuration is unchanged. */
object ResourcesMetricsReadReuse {
    /**
     * Time-based expiry is only a safety net. Correctness comes from the
     * generation, configuration, and source signatures, all of which are part of
     * the cache key. At one second, scrolling expired entries constantly and paid
     * the full ownership/lane resolution again even though nothing had changed;
     * that repeated recompute is visible jank in resource-heavy apps.
     */
    const val REUSE_TTL_NANOS: Long = 10_000_000_000L

    @Suppress("DEPRECATION") // Include legacy scaledDensity in source identity and cached metric restoration.
    internal fun isValidViewportSource(metrics: DisplayMetrics): Boolean =
        isValidViewportSource(
            metrics.densityDpi,
            metrics.density.toBits(),
            metrics.scaledDensity.toBits(),
            metrics.widthPixels,
            metrics.heightPixels,
        )

    internal fun isValidViewportSource(
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
    ): Boolean {
        val density = Float.fromBits(densityBits)
        val scaledDensity = Float.fromBits(scaledDensityBits)
        return widthPx > 0 &&
                heightPx > 0 &&
                densityDpi > 0 &&
                density.isFinite() &&
                density > 0f &&
                scaledDensity.isFinite() &&
                scaledDensity > 0f
    }

    /**
     * Verifies that stored metrics are the still-fresh cached projection for this exact
     * resource identity, configuration geometry, and ownership scope.
     */
    @Suppress("DEPRECATION") // Compare the cached legacy scaledDensity value exactly.
    internal fun matchesKnownCurrentMetrics(
        scope: Any?,
        metrics: DisplayMetrics,
        configurationWidthDp: Int,
        configurationHeightDp: Int,
        configurationSmallestWidthDp: Int,
        viewportScope: String,
        nowNanos: Long,
    ): Boolean {
        if (viewportScope == ViewportSourceSnapshot.SCOPE_UNKNOWN ||
            !isValidViewportSource(metrics)
        ) {
            return false
        }
        val entry = freshEntry(scope, nowNanos)?.takeIf {
            it.scope.get() === scope && it.viewportScope == viewportScope
        } ?: return false

        return matchesConfiguration(
            entry,
            configurationWidthDp,
            configurationHeightDp,
            configurationSmallestWidthDp,
        ) && matchesResult(
            entry,
            metrics.densityDpi,
            metrics.density.toBits(),
            metrics.scaledDensity.toBits(),
            metrics.widthPixels,
            metrics.heightPixels,
        )
    }

    internal enum class CacheMissReason {
        FIRST_SCOPE,
        GENERATION_CHANGED,
        CONFIG_CHANGED,
        TTL_EXPIRED,
        OTHER,
    }

    internal enum class CacheHitKind {
        THREAD_LOCAL,
        WEAK_MAP,
        ALREADY_APPLIED_RESULT,
        NONE,
    }

    internal data class DisplayMetricsDecision(
        val hit: Boolean,
        val hitKind: CacheHitKind = CacheHitKind.NONE,
        val missReason: CacheMissReason? = null,
        val missDetail: String? = null,
    )

    internal fun slowPathLabel(decision: DisplayMetricsDecision): String =
        "slow_path_resolve/" + when (decision.missReason) {
            CacheMissReason.FIRST_SCOPE -> "first_scope"
            CacheMissReason.GENERATION_CHANGED -> "generation_changed"
            CacheMissReason.CONFIG_CHANGED -> "config_changed"
            CacheMissReason.TTL_EXPIRED -> "ttl_expired"
            CacheMissReason.OTHER -> if (decision.missDetail?.startsWith("source_") == true) {
                "source_changed"
            } else {
                "other"
            }

            null -> "other"
        }

    private val entries = Collections.synchronizedMap(WeakHashMap<Any, Entry>())
    private val generation = AtomicInteger()
    private val lastEntry = ThreadLocal<Entry?>()

    @JvmStatic
    fun matchesDisplayMetrics(
        scope: Any?,
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
        nowNanos: Long,
        configurationWidthDp: Int = 0,
        configurationHeightDp: Int = 0,
        configurationSmallestWidthDp: Int = 0,
        viewportScope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ): Boolean {
        return displayMetricsDecision(
            scope,
            densityDpi,
            densityBits,
            scaledDensityBits,
            widthPx,
            heightPx,
            nowNanos,
            configurationWidthDp,
            configurationHeightDp,
            configurationSmallestWidthDp,
            viewportScope,
        ).hit
    }

    @JvmStatic
    internal fun displayMetricsDecision(
        scope: Any?,
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
        nowNanos: Long,
        configurationWidthDp: Int = 0,
        configurationHeightDp: Int = 0,
        configurationSmallestWidthDp: Int = 0,
        viewportScope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ): DisplayMetricsDecision {
        if (viewportScope == ViewportSourceSnapshot.SCOPE_UNKNOWN) {
            return DisplayMetricsDecision(
                false,
                missReason = CacheMissReason.OTHER,
                missDetail = "unknown_scope"
            )
        }
        val signature = configurationSignature(scope)
        val effectiveWidthDp =
            if (configurationWidthDp != 0) configurationWidthDp else signature.first
        val effectiveHeightDp =
            if (configurationHeightDp != 0) configurationHeightDp else signature.second
        val effectiveSmallestWidthDp = if (configurationSmallestWidthDp != 0) {
            configurationSmallestWidthDp
        } else {
            signature.third
        }
        val localEntry = lastEntry.get()
        if (localEntry != null && localEntry.scope.get() === scope &&
            localEntry.viewportScope == viewportScope &&
            matchesEntry(
                localEntry,
                densityDpi,
                densityBits,
                scaledDensityBits,
                widthPx,
                heightPx,
                effectiveWidthDp,
                effectiveHeightDp,
                effectiveSmallestWidthDp,
                nowNanos,
            )
        ) {
            io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
                "viewport.metrics.cache",
                "threadlocal_hit",
            )
            return DisplayMetricsDecision(
                hit = true,
                hitKind = CacheHitKind.THREAD_LOCAL,
            )
        }
        val entry = if (scope == null) null else entries[scope]
        val missReason = when {
            scope == null -> CacheMissReason.OTHER
            entry == null -> CacheMissReason.FIRST_SCOPE
            entry.viewportScope != viewportScope -> CacheMissReason.CONFIG_CHANGED
            nowNanos - entry.rememberedAtNanos >= REUSE_TTL_NANOS -> CacheMissReason.TTL_EXPIRED
            entry.generation != generation.get() -> CacheMissReason.GENERATION_CHANGED
            !matchesConfiguration(
                entry,
                effectiveWidthDp,
                effectiveHeightDp,
                effectiveSmallestWidthDp,
            ) -> CacheMissReason.CONFIG_CHANGED

            matchesResult(
                entry,
                densityDpi,
                densityBits,
                scaledDensityBits,
                widthPx,
                heightPx,
            ) -> {
                io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
                    "viewport.metrics.cache",
                    "already_applied_result",
                )
                lastEntry.set(entry)
                return DisplayMetricsDecision(
                    hit = true,
                    hitKind = CacheHitKind.ALREADY_APPLIED_RESULT,
                )
            }

            !matchesSource(
                entry,
                densityDpi,
                densityBits,
                scaledDensityBits,
                widthPx,
                heightPx,
            ) -> CacheMissReason.OTHER

            else -> null
        }
        if (missReason != null) {
            io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
                "viewport.metrics.cache",
                "decision_miss",
            )
            if (missReason == CacheMissReason.TTL_EXPIRED) {
                io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
                    "viewport.metrics.cache",
                    "ttl_expired",
                )
            } else if (missReason == CacheMissReason.GENERATION_CHANGED) {
                io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
                    "viewport.metrics.cache",
                    "generation_mismatch",
                )
            }
            if (missReason == CacheMissReason.OTHER) {
                io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
                    "viewport.metrics.cache",
                    "decision_miss_source_changed",
                )
            }
            return DisplayMetricsDecision(
                hit = false,
                missReason = missReason,
                missDetail = if (missReason == CacheMissReason.OTHER) {
                    entry?.let { cached ->
                        sourceMissDetail(
                            cached,
                            densityDpi,
                            densityBits,
                            scaledDensityBits,
                            widthPx,
                            heightPx,
                        )
                    } ?: "source_changed"
                } else {
                    null
                },
            )
        }
        io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
            "viewport.metrics.cache",
            "weak_map_hit",
        )
        lastEntry.set(entry!!)
        return DisplayMetricsDecision(
            hit = true,
            hitKind = CacheHitKind.WEAK_MAP,
        )
    }

    @JvmStatic
    @Suppress("DEPRECATION") // Restore the cached legacy scaledDensity value with the projected metrics.
    fun applyCachedSource(
        scope: Any?,
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
        metrics: DisplayMetrics,
        nowNanos: Long,
        viewportScope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ): Boolean {
        if (viewportScope == ViewportSourceSnapshot.SCOPE_UNKNOWN) return false
        if (!isValidViewportSource(
                densityDpi,
                densityBits,
                scaledDensityBits,
                widthPx,
                heightPx,
            )
        ) {
            return false
        }
        val entry = freshEntry(scope, nowNanos)?.takeIf {
            it.scope.get() === scope && it.viewportScope == viewportScope
        } ?: return false

        val signature = configurationSignature(scope)
        if (!matchesConfiguration(entry, signature.first, signature.second, signature.third) ||
            !matchesSource(entry, densityDpi, densityBits, scaledDensityBits, widthPx, heightPx)
        ) {
            return false
        }
        DensityWriteTrace.instant("reuse_source", entry.densityDpi, "from=$densityDpi")
        metrics.densityDpi = entry.densityDpi
        metrics.density = Float.fromBits(entry.densityBits)
        metrics.scaledDensity = Float.fromBits(entry.scaledDensityBits)
        metrics.widthPixels = entry.widthPx
        metrics.heightPixels = entry.heightPx
        lastEntry.set(entry)
        return true
    }

    @JvmStatic
    @Suppress("DEPRECATION") // Restore the cached legacy scaledDensity value with the projected metrics.
    fun applyCachedConfiguration(
        scope: Any?,
        configurationWidthDp: Int,
        configurationHeightDp: Int,
        configurationSmallestWidthDp: Int,
        fontScale: Float,
        metrics: DisplayMetrics,
        nowNanos: Long,
        sourceDensityDpi: Int? = null,
        sourceDensityBits: Int? = null,
        sourceScaledDensityBits: Int? = null,
        sourceWidthPx: Int? = null,
        sourceHeightPx: Int? = null,
        allowSourceDrift: Boolean = false,
        viewportScope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ): Boolean {
        if (viewportScope == ViewportSourceSnapshot.SCOPE_UNKNOWN) return false
        val entry = freshEntry(
            scope,
            nowNanos,
            ignoreTtl = false,
        )?.takeIf { it.viewportScope == viewportScope } ?: return false
        if (!matchesConfiguration(
                entry,
                configurationWidthDp,
                configurationHeightDp,
                configurationSmallestWidthDp,
            ) ||
            kotlin.math.abs(
                Float.fromBits(entry.scaledDensityBits) /
                        Float.fromBits(entry.densityBits) - fontScale,
            ) > 0.0001f
            || (sourceDensityDpi != null &&
                    !matchesSource(
                        entry,
                        sourceDensityDpi,
                        sourceDensityBits ?: return false,
                        sourceScaledDensityBits ?: return false,
                        sourceWidthPx ?: return false,
                        sourceHeightPx ?: return false,
                    ))
        ) {
            return false
        }
        DensityWriteTrace.instant("reuse_configuration", entry.densityDpi, "from=$sourceDensityDpi")
        metrics.densityDpi = entry.densityDpi
        metrics.density = Float.fromBits(entry.densityBits)
        metrics.scaledDensity = Float.fromBits(entry.scaledDensityBits)
        metrics.widthPixels = entry.widthPx
        metrics.heightPixels = entry.heightPx
        lastEntry.set(entry)
        return true
    }

    @JvmStatic
    fun remember(
        scope: Any?,
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
        nowNanos: Long,
        configurationWidthDp: Int = 0,
        configurationHeightDp: Int = 0,
        configurationSmallestWidthDp: Int = 0,
        sourceDensityDpi: Int = densityDpi,
        sourceDensityBits: Int = densityBits,
        sourceScaledDensityBits: Int = scaledDensityBits,
        sourceWidthPx: Int = widthPx,
        sourceHeightPx: Int = heightPx,
        viewportScope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ) {
        if (scope == null || viewportScope == ViewportSourceSnapshot.SCOPE_UNKNOWN) return
        val signature = configurationSignature(scope)
        val entry = Entry(
            scope = WeakReference(scope),
            densityDpi = densityDpi,
            densityBits = densityBits,
            scaledDensityBits = scaledDensityBits,
            widthPx = widthPx,
            heightPx = heightPx,
            sourceDensityDpi = sourceDensityDpi,
            sourceDensityBits = sourceDensityBits,
            sourceScaledDensityBits = sourceScaledDensityBits,
            sourceWidthPx = sourceWidthPx,
            sourceHeightPx = sourceHeightPx,
            configurationWidthDp = if (configurationWidthDp != 0) configurationWidthDp else signature.first,
            configurationHeightDp = if (configurationHeightDp != 0) configurationHeightDp else signature.second,
            configurationSmallestWidthDp = if (configurationSmallestWidthDp != 0) {
                configurationSmallestWidthDp
            } else {
                signature.third
            },
            rememberedAtNanos = nowNanos,
            generation = generation.get(),
            viewportScope = viewportScope,
        )
        entries[scope] = entry
        lastEntry.set(entry)
    }

    @JvmStatic
    fun invalidateConfigurationReads() {
        ResourcesConfigurationReadReuse.invalidate()
    }

    @JvmStatic
    fun bump() {
        generation.incrementAndGet()
        lastEntry.remove()
        ResourcesConfigurationReadReuse.invalidate()
    }

    @JvmStatic
    fun clearForTest() {
        entries.clear()
        generation.set(0)
        lastEntry.remove()
        ResourcesConfigurationReadReuse.invalidate()
    }

    private fun configurationSignature(scope: Any?): Triple<Int, Int, Int> {
        val configuration = (scope as? Resources)?.configuration ?: return Triple(0, 0, 0)
        return Triple(
            configuration.screenWidthDp,
            configuration.screenHeightDp,
            configuration.smallestScreenWidthDp,
        )
    }

    private fun freshEntry(
        scope: Any?,
        nowNanos: Long,
        ignoreTtl: Boolean = false,
    ): Entry? {
        if (scope == null) return null
        val entry = entries[scope] ?: return null
        val expired = nowNanos - entry.rememberedAtNanos >= REUSE_TTL_NANOS
        val generationMismatch = entry.generation != generation.get()
        if (generationMismatch || (expired && !ignoreTtl)) {
            if (generationMismatch) {
                io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
                    "viewport.metrics.cache",
                    "apply_cache_generation_mismatch",
                )
            } else if (expired) {
                io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents.countRoute(
                    "viewport.metrics.cache",
                    "apply_cache_ttl_expired",
                )
            }
            return null
        }
        return entry
    }


    private fun sourceMissDetail(
        entry: Entry,
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
    ): String = when {
        entry.sourceWidthPx != widthPx || entry.sourceHeightPx != heightPx ->
            "source_geometry_changed"

        entry.sourceDensityDpi != densityDpi || entry.sourceDensityBits != densityBits ->
            "source_density_changed"

        entry.sourceScaledDensityBits != scaledDensityBits ->
            "source_scaled_density_changed"

        else -> "source_changed"
    }

    private fun matchesResult(
        entry: Entry,
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
    ): Boolean = entry.densityDpi == densityDpi &&
            entry.densityBits == densityBits &&
            entry.scaledDensityBits == scaledDensityBits &&
            entry.widthPx == widthPx &&
            entry.heightPx == heightPx

    private fun matchesSource(
        entry: Entry,
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
    ): Boolean = entry.sourceDensityDpi == densityDpi &&
            entry.sourceDensityBits == densityBits &&
            entry.sourceScaledDensityBits == scaledDensityBits &&
            entry.sourceWidthPx == widthPx &&
            entry.sourceHeightPx == heightPx

    private fun matchesConfiguration(
        entry: Entry,
        configurationWidthDp: Int,
        configurationHeightDp: Int,
        configurationSmallestWidthDp: Int,
    ): Boolean = entry.configurationWidthDp == configurationWidthDp &&
            entry.configurationHeightDp == configurationHeightDp &&
            entry.configurationSmallestWidthDp == configurationSmallestWidthDp

    private fun matchesEntry(
        entry: Entry,
        densityDpi: Int,
        densityBits: Int,
        scaledDensityBits: Int,
        widthPx: Int,
        heightPx: Int,
        configurationWidthDp: Int,
        configurationHeightDp: Int,
        configurationSmallestWidthDp: Int,
        nowNanos: Long,
    ): Boolean = isFresh(entry, nowNanos) &&
            entry.densityDpi == densityDpi &&
            entry.densityBits == densityBits &&
            entry.scaledDensityBits == scaledDensityBits &&
            entry.widthPx == widthPx &&
            entry.heightPx == heightPx &&
            entry.configurationWidthDp == configurationWidthDp &&
            entry.configurationHeightDp == configurationHeightDp &&
            entry.configurationSmallestWidthDp == configurationSmallestWidthDp

    private fun isFresh(entry: Entry, nowNanos: Long): Boolean =
        nowNanos - entry.rememberedAtNanos < REUSE_TTL_NANOS &&
                entry.generation == generation.get()

    internal class Entry(
        val scope: WeakReference<Any>,
        val densityDpi: Int,
        val densityBits: Int,
        val scaledDensityBits: Int,
        val widthPx: Int,
        val heightPx: Int,
        val sourceDensityDpi: Int,
        val sourceDensityBits: Int,
        val sourceScaledDensityBits: Int,
        val sourceWidthPx: Int,
        val sourceHeightPx: Int,
        val configurationWidthDp: Int,
        val configurationHeightDp: Int,
        val configurationSmallestWidthDp: Int,
        val rememberedAtNanos: Long,
        val generation: Int,
        val viewportScope: String,
    )
}
