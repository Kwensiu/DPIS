package io.github.kwensiu.dpis.diagnostics.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.diagnostics.viewport.ViewportDebugReporter
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerProbe
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.diagnostics.viewport.ViewportRuntimeAudit
import io.github.kwensiu.dpis.diagnostics.resources.ResourcesLifecycleEvidence
import java.util.concurrent.ConcurrentHashMap

/** Observes resolved projection values without owning route decisions or production state. */
internal object ResourceProjectionDiagnostics {
    private val LAST_MESSAGES = ConcurrentHashMap<String, String>()
    private val GATE_MARKERS = ConcurrentHashMap.newKeySet<String>()

    fun loaded() {
        emitGateMarker(
            null,
            "loaded",
            "buildId=${BuildConfig.DPIS_BUILD_ID},gateVersion=2",
        )
    }

    fun configMissing(packageName: String?) {
        logIfChanged(packageName + ":skip") { "ResourcesImpl skip: config is null" }
    }

    fun recordBefore(
        packageName: String?,
        resourceScope: Any?,
        config: Configuration,
        metrics: DisplayMetrics?
    ) {
        ResourcesLifecycleEvidence.record(
            packageName,
            "ResourcesImpl",
            resourceScope,
            config,
            metrics,
        )
    }

    fun transientConfiguration(packageName: String?, config: Configuration) {
        logIfChanged(packageName + ":transient") {
            "ResourcesImpl skip: reason=transient_configuration, widthDp=" +
                    config.screenWidthDp + ", heightDp=" + config.screenHeightDp +
                    ", densityDpi=" + config.densityDpi
        }
    }

    fun gateEarlyReturn(viewportDisabled: Boolean, owner: RuntimeOwner) {
        RuntimeHotPathEvents.countRoute("viewport.gate", "early_return")
        // A disabled viewport route takes precedence when both conditions are true.
        if (viewportDisabled) {
            RuntimeHotPathEvents.countRoute(
                "viewport.gate",
                "early_return_viewport_disabled",
            )
        } else if (owner == RuntimeOwner.SYSTEM_SERVER) {
            RuntimeHotPathEvents.countRoute(
                "viewport.gate",
                "early_return_owner_system_server",
            )
        } else {
            RuntimeHotPathEvents.countRoute(
                "viewport.gate",
                "early_return_owner_unknown",
            )
        }
    }

    fun gatePassed(owner: RuntimeOwner) {
        RuntimeHotPathEvents.countRoute("viewport.gate", "passed_gate")
        val passedOwnerPath = when (owner) {
            RuntimeOwner.APP_PROCESS -> "passed_gate_owner_app_process"
            RuntimeOwner.SYSTEM_SERVER -> "passed_gate_owner_system_server"
            else -> "passed_gate_owner_unknown"
        }
        RuntimeHotPathEvents.countRoute("viewport.gate", passedOwnerPath)
    }

    fun invalidDisplayConfiguration(packageName: String?, config: Configuration) {
        logIfChanged(packageName + ":invalid-config") {
            "ResourcesImpl viewport skip: invalid display configuration, " +
                    "widthDp=${config.screenWidthDp}, heightDp=${config.screenHeightDp}, " +
                    "smallestWidthDp=${config.smallestScreenWidthDp}, densityDpi=${config.densityDpi}, " +
                    "fontScale=${config.fontScale}"
        }
    }

    fun observeMarkers(
        packageName: String?,
        resolution: ViewportTargetResolution,
        config: Configuration,
        originalWidthPixels: Int,
        originalHeightPixels: Int,
    ) {
        ViewportRuntimeMarkerProbe.observeAppProcessProbe(
            packageName, resolution.spec, "ResourcesImpl",
        )
        ViewportRuntimeMarkerProbe.observeAppProcessConfiguration(
            packageName,
            resolution.spec,
            "ResourcesImpl",
            config,
            originalWidthPixels,
            originalHeightPixels,
        )
    }

    fun observeScope(packageName: String?, generation: Long, windowScoped: Boolean) {
        ViewportRuntimeAudit.observeScope(
            packageName,
            generation,
            if (windowScoped) ViewportRuntimeAudit.SCOPE_WINDOW else ViewportRuntimeAudit.SCOPE_DISPLAY,
        )
    }

    fun scopeTransitionRejected(packageName: String?, reason: String, episode: Long?) {
        RuntimeHotPathEvents.countRouteOnce(
            "viewport_scope_episode",
            reason,
            reason,
            "package=" + packageName + ", episode=" + episode,
        )
    }

    fun selectionConflict(packageName: String?) {
        RuntimeHotPathEvents.countRouteOnce(
            "viewport_audit",
            "RESOURCES_IMPL_RESULT_CONFLICT",
            packageName,
            "package=$packageName, path=ResourcesImpl",
        )
    }

    fun systemMarkerRejected(
        packageName: String?,
        resolution: ViewportTargetResolution,
        originalWidthPixels: Int,
        originalHeightPixels: Int,
        rejectedTargetPixels: Pair<Int, Int>,
    ) {
        RuntimeHotPathEvents.skipped(
            packageName,
            "viewport",
            "resources_impl_system_marker_gate",
            "path=ResourcesImpl,reason=${resolution.reason}," +
                    "inputMetrics=${originalWidthPixels}x${originalHeightPixels}," +
                    "targetMetrics=${rejectedTargetPixels.first}x${rejectedTargetPixels.second}," +
                    "decision=REJECT,enteredViewportApply=false",
        )
    }

    // The evidence records the actual field modified by the font route.
    @Suppress("DEPRECATION")
    fun fontOnlyApplied(
        packageName: String?,
        config: Configuration,
        metrics: DisplayMetrics?,
        originalWidthDp: Int,
        originalHeightDp: Int,
        originalSmallestWidthDp: Int,
        originalDensityDpi: Int,
        originalFontScale: Float,
        originalScaledDensity: Float,
    ) {
        val detail = ("source=ResourcesImpl"
                + ", widthDp=" + originalWidthDp
                + ", heightDp=" + originalHeightDp
                + ", smallestWidthDp=" + originalSmallestWidthDp
                + ", densityDpi=" + originalDensityDpi
                + ", fontScale=" + originalFontScale + "->" + config.fontScale
                + ", scaledDensity=" + originalScaledDensity + "->"
                + (if (metrics != null) metrics.scaledDensity else -1f))
        if (logIfChanged(packageName + ":observe") {
                "DPIS_VIEWPORT ResourcesImpl observe: widthDp=$originalWidthDp, " +
                        "heightDp=$originalHeightDp, smallestWidthDp=$originalSmallestWidthDp, " +
                        "densityDpi=$originalDensityDpi, fontScale=${originalFontScale} -> ${config.fontScale}, " +
                        "scaledDensity=$originalScaledDensity -> ${if (metrics != null) metrics.scaledDensity else -1f}"
            }) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_impl_observe",
                detail,
            )
        }
    }

    fun systemMarkerDecision(
        packageName: String?,
        resolution: ViewportTargetResolution,
        originalWidthPixels: Int,
        originalHeightPixels: Int,
        gateDecision: String,
        applyToConfiguration: Boolean,
    ) {
        val markerPixels = resolution.record?.virtualDisplayResult
        emitGateMarker(
            packageName,
            "decision",
            "buildId=${BuildConfig.DPIS_BUILD_ID},rawPx=" +
                    "${markerPixels?.widthPx ?: -1}x${markerPixels?.heightPx ?: -1}," +
                    "curPx=${originalWidthPixels}x${originalHeightPixels},tolerance=2," +
                    "decision=$gateDecision,enteredApply=$applyToConfiguration",
        )
    }

    fun reportViewport(
        store: DpisConfigStore?,
        packageName: String?,
        viewportMode: String?,
        originalWidthDp: Int,
        originalHeightDp: Int,
        originalDensityDpi: Int,
        result: ViewportOverride.Result,
        publishableSharedResult: VirtualDisplayOverride.Result?,
        applyToConfiguration: Boolean,
    ) {
        ViewportDebugReporter.report(
            store,
            packageName,
            viewportMode,
            originalWidthDp,
            originalHeightDp,
            originalDensityDpi,
            result,
            publishableSharedResult,
            applyToConfiguration,
        )
    }

    fun traceWindowBorrow(targetDensityDpi: Int, metricsDensityDpi: Int) {
        DensityWriteTrace.instant(
            "resources_impl_window_borrow",
            targetDensityDpi,
            "from=${metricsDensityDpi}",
        )
    }

    // Capture detail before the stored writer, which can touch the same metrics identity.
    fun windowBorrowDetail(
        config: Configuration,
        metrics: DisplayMetrics,
        originalWidthPixels: Int,
        originalHeightPixels: Int,
    ): String {
        return ("source=ResourcesImpl"
                + ", widthDp=" + config.screenWidthDp
                + ", heightDp=" + config.screenHeightDp
                + ", smallestWidthDp=" + config.smallestScreenWidthDp
                + ", metricsDensityDpi=" + metrics.densityDpi
                + ", inputMetricsWidthPx=" + originalWidthPixels
                + ", inputMetricsHeightPx=" + originalHeightPixels
                + ", metricsWidthPx=" + metrics.widthPixels
                + ", metricsHeightPx=" + metrics.heightPixels)
    }

    fun windowBorrowApplied(
        packageName: String?,
        config: Configuration,
        metrics: DisplayMetrics,
        detail: String,
    ) {
        if (logIfChanged(packageName + ":window-like-borrow") {
                "DPIS_VIEWPORT ResourcesImpl window-like borrow: widthDp=${config.screenWidthDp}, " +
                        "heightDp=${config.screenHeightDp}, smallestWidthDp=${config.smallestScreenWidthDp}, " +
                        "metricsDensityDpi=${metrics.densityDpi}, metricsWidthPx=${metrics.widthPixels}, " +
                        "metricsHeightPx=${metrics.heightPixels}"
            }) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_impl_window_like_borrow",
                detail,
            )
        }
    }

    fun traceStableConfiguration(targetDensityDpi: Int, configurationDensityDpi: Int) {
        DensityWriteTrace.instant(
            "resources_impl_stable_config",
            targetDensityDpi,
            "from=${configurationDensityDpi}",
        )
    }

    fun traceStableMetrics(targetDensityDpi: Int, metricsDensityDpi: Int) {
        DensityWriteTrace.instant(
            "resources_impl_stable_metrics",
            targetDensityDpi,
            "from=${metricsDensityDpi}",
        )
    }

    fun stableTargetDetail(
        config: Configuration,
        metrics: DisplayMetrics?,
        originalDensityDpi: Int,
        originalWidthPixels: Int,
        originalHeightPixels: Int,
    ): String {
        return ("source=ResourcesImpl"
                + ", widthDp=" + config.screenWidthDp
                + ", heightDp=" + config.screenHeightDp
                + ", smallestWidthDp=" + config.smallestScreenWidthDp
                + ", densityDpi=" + originalDensityDpi + "->" + config.densityDpi
                + ", metricsDensityDpi=" + (if (metrics != null) metrics.densityDpi else -1)
                + ", inputMetricsWidthPx=" + originalWidthPixels
                + ", inputMetricsHeightPx=" + originalHeightPixels
                + ", metricsWidthPx=" + (if (metrics != null) metrics.widthPixels else -1)
                + ", metricsHeightPx=" + (if (metrics != null) metrics.heightPixels else -1))
    }

    fun stableTargetApplied(
        packageName: String?,
        config: Configuration,
        metrics: DisplayMetrics?,
        originalDensityDpi: Int,
        detail: String,
    ) {
        if (logIfChanged(packageName + ":stable-target") {
                "DPIS_VIEWPORT ResourcesImpl stable target: widthDp=${config.screenWidthDp}, " +
                        "heightDp=${config.screenHeightDp}, smallestWidthDp=${config.smallestScreenWidthDp}, " +
                        "densityDpi $originalDensityDpi -> ${config.densityDpi}, " +
                        "metricsDensityDpi=${if (metrics != null) metrics.densityDpi else -1}, " +
                        "metricsWidthPx=${if (metrics != null) metrics.widthPixels else -1}, " +
                        "metricsHeightPx=${if (metrics != null) metrics.heightPixels else -1}"
            }) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_impl_stable_target",
                detail,
            )
        }
    }

    fun traceMain(targetDensityDpi: Int, originalDensityDpi: Int, storedMetricsApplied: Boolean) {
        DensityWriteTrace.instant(
            "resources_impl",
            targetDensityDpi,
            "from=${originalDensityDpi}, storedApplied=$storedMetricsApplied",
        )
    }

    fun projectionApplied(
        packageName: String?,
        resourceScope: Any?,
        config: Configuration,
        metrics: DisplayMetrics?,
        result: ViewportOverride.Result,
        resolution: ViewportTargetResolution,
        publishableSharedResult: VirtualDisplayOverride.Result?,
        observedInsetContent: Boolean,
        windowScoped: Boolean,
        applyToConfiguration: Boolean,
        originalWidthDp: Int,
        originalHeightDp: Int,
        originalSmallestWidthDp: Int,
        originalDensityDpi: Int,
        originalWidthPixels: Int,
        originalHeightPixels: Int,
        originalFontScale: Float,
        selectionSource: String,
        gateDecision: String,
    ) {
        val modeLabel = if (applyToConfiguration) "config" else "metrics"
        val scopeLabel = if (windowScoped) "window" else "display"
        ResourcesLifecycleEvidence.record(
            packageName,
            "ResourcesImpl(after)",
            resourceScope,
            config,
            metrics,
            "wDp=" + result.widthDp + ",hDp=" + result.heightDp +
                    ",swDp=" + result.smallestWidthDp + ",dpi=" + result.densityDpi +
                    ",inset=" + observedInsetContent +
                    ",pixels=" + (publishableSharedResult?.let { it.widthPx.toString() + "x" + it.heightPx }
                ?: "retained") +
                    ",reason=" + (resolution.reason ?: "none"),
            scopeLabel,
        )
        val detail = ("source=ResourcesImpl"
                + ", mode=" + modeLabel
                + ", scope=" + scopeLabel
                + ", widthDp=" + originalWidthDp + "->" + result.widthDp
                + ", heightDp=" + originalHeightDp + "->" + result.heightDp
                + ", smallestWidthDp=" + originalSmallestWidthDp + "->" + result.smallestWidthDp
                + ", densityDpi=" + originalDensityDpi + "->" + config.densityDpi
                + ", targetMetricsDensityDpi=" + result.densityDpi
                + ", resolutionReason=" + (resolution.reason ?: "unknown")
                + ", selectionSource=" + selectionSource
                + ", gateDecision=" + gateDecision
                + ", enteredViewportApply=" + applyToConfiguration
                + ", fontScale=" + originalFontScale + "->" + config.fontScale
                + ", metricsDensityDpi=" + (if (metrics != null) metrics.densityDpi else -1)
                + ", inputMetricsWidthPx=" + originalWidthPixels
                + ", inputMetricsHeightPx=" + originalHeightPixels
                + ", metricsWidthPx=" + (if (metrics != null) metrics.widthPixels else -1)
                + ", metricsHeightPx=" + (if (metrics != null) metrics.heightPixels else -1))

        if (logIfChanged(packageName + ":override") {
                "DPIS_VIEWPORT ResourcesImpl ($modeLabel) override: scope=$scopeLabel, " +
                        "widthDp $originalWidthDp -> ${result.widthDp}, " +
                        "heightDp $originalHeightDp -> ${result.heightDp}, " +
                        "smallestWidthDp $originalSmallestWidthDp -> ${result.smallestWidthDp}, " +
                        "resolution=${describeResolution(resolution)}, " +
                        "configurationDensityDpi $originalDensityDpi -> ${config.densityDpi}, " +
                        "targetMetricsDensityDpi=${result.densityDpi}, " +
                        "fontScale ${originalFontScale} -> ${config.fontScale}, " +
                        "metricsDensityDpi=${if (metrics != null) metrics.densityDpi else -1}, " +
                        "metricsWidthPx=${if (metrics != null) metrics.widthPixels else -1}, " +
                        "metricsHeightPx=${if (metrics != null) metrics.heightPixels else -1}"
            }) {
            RuntimeHotPathEvents.applied(
                packageName,
                "viewport",
                "resources_impl_override",
                detail,
            )
        }
    }

    fun systemMarkerEntered(
        packageName: String?,
        published: VirtualDisplayOverride.Result,
        widthPixels: Int,
        heightPixels: Int,
        resolution: ViewportTargetResolution,
    ) {
        emitGateMarker(
            packageName,
            "entered",
            "buildId=${BuildConfig.DPIS_BUILD_ID},rawMarkerW=${published.widthPx}," +
                    "rawMarkerH=${published.heightPx},curMetricsW=$widthPixels," +
                    "curMetricsH=$heightPixels,reason=${resolution.reason}",
        )
    }

    private fun emitGateMarker(packageName: String?, stage: String, detail: String) {
        val key = "$stage|$detail"
        if (!GATE_MARKERS.add(key)) return
        val routeName = "system_marker_gate_v2_$stage"
        RuntimeEvents.recordStructured(packageName, "viewport", routeName, "probe", "I", detail)
        DpisLog.i("DPIS_GATE_V2_${stage.uppercase()} $detail")
    }

    private fun logIfChanged(key: String?, message: () -> String): Boolean {
        if (key == null) {
            DpisLog.i(message())
            return true
        }
        val rendered = message()
        val previous = LAST_MESSAGES.put(key, rendered)
        if (rendered != previous) {
            DpisLog.i(rendered)
            return true
        }
        return false
    }

    private fun describeResolution(resolution: ViewportTargetResolution?): String {
        if (resolution == null) {
            return "none"
        }
        return ("{reason=" + resolution.reason
                + ",target=" + resolution.effectiveSmallestWidthDp
                + ",record=" + (if (resolution.record != null) "yes" else "no") + "}")
    }

    fun deferredStoredMetricsApplied(applied: Boolean) {
        RuntimeHotPathEvents.countBranch(
            "viewport.stored_metrics",
            applied,
            "applied=true_path=deferred",
            "applied=false_path=deferred",
        )
    }

    fun windowBorrowStoredMetricsApplied(applied: Boolean) {
        RuntimeHotPathEvents.countBranch(
            "viewport.stored_metrics",
            applied,
            "applied=true_path=windowBorrow",
            "applied=false_path=windowBorrow",
        )
    }

    fun stableTargetStoredMetricsApplied(applied: Boolean) {
        RuntimeHotPathEvents.countBranch(
            "viewport.stored_metrics",
            applied,
            "applied=true_path=stableTarget",
            "applied=false_path=stableTarget",
        )
    }

    fun mainStoredMetricsApplied(applied: Boolean) {
        RuntimeHotPathEvents.countBranch(
            "viewport.stored_metrics",
            applied,
            "applied=true_path=main",
            "applied=false_path=main",
        )
    }
}
