package io.github.kwensiu.dpis.runtime.resources.impl

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.diagnostics.ProcessPerformanceOutcome
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.runtime.resources.FieldLookupCache
import io.github.kwensiu.dpis.runtime.resources.ResourceProjectionApplier
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.policy.ConfigurationTransientPolicy
import kotlin.math.roundToInt

/** Writes the resolved projection into the DisplayMetrics applications read. */
internal object ResourcesImplStoredMetrics {
    private const val RESOURCES_IMPL_CLASS_NAME = "android.content.res.ResourcesImpl"
    private val metricsFields = FieldLookupCache("mMetrics")
    private val implementationFields = FieldLookupCache("mResourcesImpl")

    private fun metricsField(resourcesImplClass: Class<*>): java.lang.reflect.Field? =
        metricsFields.get(resourcesImplClass)

    /**
     * Returns the live stored Metrics for read-only comparison, without allocating.
     *
     * WHY THIS EXISTS. [snapshot] builds a fresh DisplayMetrics on every call, and QQ drives
     * this read path thousands of times per second during scroll. Allocating that many objects
     * turned the hot path into steady GC pressure even after the write itself was skipped.
     *
     * WHY IT IS SAFE. Callers may only read fields from the result. The returned instance is
     * the live mMetrics, so a concurrent writer can change it between two field reads; the
     * comparison callers perform here tolerates that (worst case it takes the slow repair
     * path once). Anything that needs a stable copy across writes must still use [snapshot].
     *
     * WHEN TO OVERTURN. If a caller starts mutating the returned instance, or needs a value
     * frozen across a framework callback, switch it back to [snapshot].
     */
    @JvmStatic
    fun peek(resources: Any?): DisplayMetrics? {
        if (resources == null) return null
        val resourcesImpl = resourcesImplOf(resources) ?: return null
        val field = metricsField(resourcesImpl.javaClass) ?: return null
        return try {
            field.get(resourcesImpl) as? DisplayMetrics
        } catch (_: Throwable) {
            null
        }
    }

    /** Copies the authoritative stored Metrics, not updateConfiguration's scratch argument. */
    @JvmStatic
    // Snapshot the exact framework metrics object, including its emulated scaledDensity.
    @Suppress("DEPRECATION")
    fun snapshot(resources: Any?): DisplayMetrics? {
        if (resources == null) return null
        val resourcesImpl = resourcesImplOf(resources) ?: return null
        val field = metricsField(resourcesImpl.javaClass) ?: return null
        val stored = runCatching { field.get(resourcesImpl) as? DisplayMetrics }.getOrNull()
            ?: return null
        return DisplayMetrics().apply {
            widthPixels = stored.widthPixels
            heightPixels = stored.heightPixels
            densityDpi = stored.densityDpi
            density = stored.density
            scaledDensity = stored.scaledDensity
            xdpi = stored.xdpi
            ydpi = stored.ydpi
        }
    }

    /** updateConfiguration passes scratch Metrics; readers use the stored mMetrics field. */
    @JvmStatic
    fun apply(
        resourcesImpl: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int? = null,
        heightPx: Int? = null,
        path: String = "deferred",
        configuration: Configuration? = null,
        configurationPixelDensityDpi: Int? = null,
    ): Boolean = applyInternal(
        resourcesImpl,
        densityDpi,
        fontScale,
        widthPx,
        heightPx,
        path,
        path,
        configuration,
        configurationPixelDensityDpi,
        creationSeed = false,
    )

    // Restore the framework metric fields exactly as captured for this route.
    @Suppress("DEPRECATION")
    private fun applyInternal(
        resourcesImpl: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int?,
        heightPx: Int?,
        counterPath: String,
        diagnosticStage: String,
        configuration: Configuration? = null,
        configurationPixelDensityDpi: Int? = null,
        creationSeed: Boolean = false,
    ): Boolean {
        val captureActive = RuntimeTransport.isCaptureActive
        val startedAtNs = if (captureActive) System.nanoTime() else 0L
        val route = aggregateRoute(diagnosticStage)
        if (resourcesImpl == null || densityDpi <= 0) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_invalid_input",
                ProcessPerformanceOutcome.SKIPPED, "invalid_input",
            )
            return false
        }
        val field = metricsField(resourcesImpl.javaClass)
        if (field == null) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_metrics_field_unavailable",
                ProcessPerformanceOutcome.SKIPPED, "metrics_field_unavailable",
            )
            return false
        }
        val stored = runCatching { field.get(resourcesImpl) as? DisplayMetrics }.getOrNull()
        if (stored == null) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_stored_metrics_unavailable",
                ProcessPerformanceOutcome.SKIPPED, "stored_metrics_unavailable",
            )
            return false
        }
        val hasExplicitConfigurationDensity = configurationPixelDensityDpi?.let { it > 0 } == true
        val hasConfigurationDensity = configuration?.densityDpi?.let { it > 0 } == true
        if (creationSeed && configuration != null &&
            !hasConfigurationDensity && !hasExplicitConfigurationDensity
        ) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_creation_without_conversion_density",
                ProcessPerformanceOutcome.SKIPPED, "creation_without_conversion_density",
            )
            return false
        }
        val configurationPixelFallback = configuration?.takeIf {
            !ConfigurationTransientPolicy.isTransient(it) &&
                    ((widthPx == null && stored.widthPixels <= 0) ||
                            (heightPx == null && stored.heightPixels <= 0)) &&
                    it.screenWidthDp > 0 && it.screenHeightDp > 0
        }
        val configurationDensityDpi = configurationPixelDensityDpi
            ?.takeIf { it > 0 }
            ?: configuration?.densityDpi?.takeIf { it > 0 }
        val configurationDensity = configurationDensityDpi
            ?.div(DisplayMetrics.DENSITY_DEFAULT.toFloat())
        val preserveStoredDensity = creationSeed && configuration != null &&
            !hasConfigurationDensity && hasExplicitConfigurationDensity
        val preserveStoredScaledDensity = preserveStoredDensity ||
            (creationSeed && fontScale <= 0f)
        val targetWidthPx = widthPx ?: configurationPixelFallback
            ?.takeIf { stored.widthPixels <= 0 }
            ?.screenWidthDp
            ?.let { widthDp -> (widthDp * (configurationDensity ?: return@let null)).roundToInt() }
        val targetHeightPx = heightPx ?: configurationPixelFallback
            ?.takeIf { stored.heightPixels <= 0 }
            ?.screenHeightDp
            ?.let { heightDp -> (heightDp * (configurationDensity ?: return@let null)).roundToInt() }
        val density = if (preserveStoredDensity) stored.density
        else DensityOverride.densityFromDpi(densityDpi)
        val targetDensityDpi = if (preserveStoredDensity) stored.densityDpi else densityDpi
        val scaledDensity = if (preserveStoredScaledDensity) stored.scaledDensity
        else DensityOverride.scaledDensityFrom(densityDpi, if (fontScale > 0f) fontScale else 1f)
        val pixelsMatch =
            (targetWidthPx == null || targetWidthPx <= 0 || stored.widthPixels == targetWidthPx) &&
                    (targetHeightPx == null || targetHeightPx <= 0 ||
                            stored.heightPixels == targetHeightPx)
        if (stored.densityDpi == targetDensityDpi &&
            stored.density == density &&
            stored.scaledDensity == scaledDensity &&
            pixelsMatch
        ) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "write_attempt",
                ProcessPerformanceOutcome.KEPT, outcomePath = "same_value_noop",
            )
            return false
        }
        val densityDpiChanged = stored.densityDpi != targetDensityDpi
        val densityChanged = stored.density != density
        val scaledDensityChanged = stored.scaledDensity != scaledDensity
        val widthChanged = targetWidthPx != null && targetWidthPx > 0 && stored.widthPixels != targetWidthPx
        val heightChanged = targetHeightPx != null && targetHeightPx > 0 && stored.heightPixels != targetHeightPx
        recordStoredMetricsFieldChanges(
            diagnosticStage, densityDpiChanged, densityChanged, scaledDensityChanged,
            widthChanged, heightChanged,
            widthChanged && stored.widthPixels <= 0, heightChanged && stored.heightPixels <= 0,
            captureActive,
        )
        val densityBefore = stored.densityDpi
        stored.densityDpi = targetDensityDpi
        stored.density = density
        stored.scaledDensity = scaledDensity
        if (targetWidthPx != null && targetWidthPx > 0) stored.widthPixels = targetWidthPx
        if (targetHeightPx != null && targetHeightPx > 0) stored.heightPixels = targetHeightPx
        recordStoredMetricsOutcome(
            captureActive, startedAtNs, route, "write_attempt",
            ProcessPerformanceOutcome.APPLIED, outcomePath = "changed",
        )
        RuntimeHotPathEvents.countRoute(
            "resources_impl.stored_metrics_write",
            "from=" + densityBefore + "_to=" + targetDensityDpi + "_path=" + counterPath,
        )
        return true
    }

    @JvmStatic
    @Suppress("DEPRECATION")
    fun applyDecision(
        resourcesImpl: Any?,
        decision: ResourceProjectionDecision,
        fontScale: Float,
    ): Boolean {
        val captureActive = RuntimeTransport.isCaptureActive
        val startedAtNs = if (captureActive) System.nanoTime() else 0L
        val route = aggregateRoute("decision")
        if (resourcesImpl == null) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_resources_impl_unavailable",
                ProcessPerformanceOutcome.SKIPPED, "resources_impl_unavailable",
            )
            return false
        }
        if (!decision.writable) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_decision_not_writable",
                ProcessPerformanceOutcome.SKIPPED, "decision_not_writable",
            )
            return false
        }
        if (decision.target == null) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_decision_target_missing",
                ProcessPerformanceOutcome.SKIPPED, "decision_target_missing",
            )
            return false
        }
        val field = metricsField(resourcesImpl.javaClass)
        if (field == null) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_metrics_field_unavailable",
                ProcessPerformanceOutcome.SKIPPED, "metrics_field_unavailable",
            )
            return false
        }
        val stored = runCatching { field.get(resourcesImpl) as? DisplayMetrics }.getOrNull()
        if (stored == null) {
            recordStoredMetricsOutcome(
                captureActive, startedAtNs, route, "skip_stored_metrics_unavailable",
                ProcessPerformanceOutcome.SKIPPED, "stored_metrics_unavailable",
            )
            return false
        }
        val densityDpiBefore = stored.densityDpi
        val densityBefore = stored.density
        val scaledDensityBefore = stored.scaledDensity
        val widthBefore = stored.widthPixels
        val heightBefore = stored.heightPixels
        val applied = ResourceProjectionApplier.applyMetrics(decision, stored, fontScale)
        if (applied) {
            recordStoredMetricsFieldChanges(
                "decision",
                densityDpiBefore != stored.densityDpi,
                densityBefore != stored.density,
                scaledDensityBefore != stored.scaledDensity,
                widthBefore != stored.widthPixels,
                heightBefore != stored.heightPixels,
                widthBefore <= 0 && stored.widthPixels > 0,
                heightBefore <= 0 && stored.heightPixels > 0,
                captureActive,
            )
        }
        recordStoredMetricsOutcome(
            captureActive,
            startedAtNs,
            route,
            if (applied) "write_attempt" else "decision_no_change",
            if (applied) ProcessPerformanceOutcome.APPLIED else ProcessPerformanceOutcome.KEPT,
            outcomePath = if (applied) "changed" else "same_value_noop",
        )
        if (applied) {
            RuntimeHotPathEvents.countRoute(
                "resources_impl.stored_metrics_write",
                "from=" + densityDpiBefore + "_to=" + stored.densityDpi + "_path=decision",
            )
        }
        return applied
    }

    /** Returns the ResourcesImpl identity for a Resources wrapper at the platform boundary. */
    @JvmStatic
    fun implementationOf(resources: Any?): Any? = resources?.let(::resourcesImplOf)

    /** Returns the identity of the DisplayMetrics object stored in ResourcesImpl.mMetrics. */
    @JvmStatic
    fun storedMetricsIdentity(resources: Any?): Int? {
        if (resources == null) return null
        val resourcesImpl = resourcesImplOf(resources) ?: return null
        val field = metricsField(resourcesImpl.javaClass) ?: return null
        return runCatching { field.get(resourcesImpl)?.let(System::identityHashCode) }.getOrNull()
    }

    /** Returns the identity of the ResourcesImpl associated with a Resources wrapper. */
    @JvmStatic
    fun implementationIdentity(resources: Any?): Int? =
        resources?.let(::resourcesImplOf)?.let(System::identityHashCode)

    /** Seeds stored metrics before application code reads a newly created resource. */
    @JvmStatic
    fun applyToResources(
        resources: Any?,
        densityDpi: Int,
        fontScale: Float,
        widthPx: Int? = null,
        heightPx: Int? = null,
        configuration: Configuration? = null,
        configurationPixelDensityDpi: Int? = null,
    ): Boolean {
        val resourcesImpl = if (resources == null || densityDpi <= 0) {
            null
        } else {
            resourcesImplOf(resources)
        }
        return applyInternal(
            resourcesImpl,
            densityDpi,
            fontScale,
            widthPx,
            heightPx,
            "deferred",
            "seed",
            configuration,
            configurationPixelDensityDpi,
            creationSeed = true,
        )
    }

    private fun aggregateRoute(stage: String): String = when (stage) {
        "seed" -> "resources_impl.stored_metrics.seed"
        "decision" -> "resources_impl.stored_metrics.decision"
        "deferred" -> "resources_impl.stored_metrics.deferred"
        "windowBorrow" -> "resources_impl.stored_metrics.window_borrow"
        "stableTarget" -> "resources_impl.stored_metrics.stable_target"
        "main" -> "resources_impl.stored_metrics.main"
        "settledAfterUpdate" -> "resources_impl.stored_metrics.settled_after_update"
        else -> "resources_impl.stored_metrics.other"
    }

    private fun recordStoredMetricsFieldChanges(
        stage: String,
        densityDpiChanged: Boolean,
        densityChanged: Boolean,
        scaledDensityChanged: Boolean,
        widthChanged: Boolean,
        heightChanged: Boolean,
        widthRestored: Boolean,
        heightRestored: Boolean,
        captureActive: Boolean,
    ) {
        if (!captureActive) return
        val route = "resources_impl.stored_metrics_fields." + when (stage) {
            "main", "seed", "decision", "settledAfterUpdate", "deferred", "windowBorrow", "stableTarget" -> stage
            else -> "other"
        }
        val changed = (if (densityDpiChanged) 1 else 0) +
            (if (densityChanged) 1 else 0) +
            (if (scaledDensityChanged) 1 else 0) +
            (if (widthChanged) 1 else 0) +
            (if (heightChanged) 1 else 0)
        if (changed == 0) return
        RuntimeHotPathEvents.countRoute(route, "changed")
        if (densityDpiChanged) RuntimeHotPathEvents.countRoute(route, "densityDpi_changed")
        if (densityChanged) RuntimeHotPathEvents.countRoute(route, "density_changed")
        if (scaledDensityChanged) RuntimeHotPathEvents.countRoute(route, "scaled_density_changed")
        if (widthChanged) RuntimeHotPathEvents.countRoute(route, if (widthRestored) "width_restored" else "width_changed")
        if (heightChanged) RuntimeHotPathEvents.countRoute(route, if (heightRestored) "height_restored" else "height_changed")
        if (changed > 1) RuntimeHotPathEvents.countRoute(route, "multiple_fields_changed")
    }

    private fun recordStoredMetricsOutcome(
        captureActive: Boolean,
        startedAtNs: Long,
        route: String,
        path: String,
        outcome: ProcessPerformanceOutcome,
        reason: String? = null,
        outcomePath: String? = null,
    ) {
        if (!captureActive) return
        RuntimeHotPathEvents.recordBodySampleWithOutcome(
            null,
            route,
            System.nanoTime() - startedAtNs,
            path,
            outcome,
            reason,
            outcomePath,
        )
    }

    /** Cache fields only: a Resources wrapper can switch its implementation after an update. */
    private fun resourcesImplOf(resources: Any): Any? {
        if (RESOURCES_IMPL_CLASS_NAME == resources.javaClass.name ||
            metricsField(resources.javaClass) != null
        ) {
            return resources
        }
        val field = implementationFields.get(resources.javaClass)
            ?: return null
        return runCatching { field.get(resources) }.getOrNull()
    }

    @JvmStatic
    fun resetForTest() {
        metricsFields.clear()
        implementationFields.clear()
    }
}
