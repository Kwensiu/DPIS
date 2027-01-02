package io.github.kwensiu.dpis.runtime.resources.read

import android.content.res.Configuration
import android.content.res.Resources
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.runtime.probe.RuntimeHotPathEvidenceSampler
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal object ResourcesReadDiagnostics {
    private val LAST_MESSAGES = ConcurrentHashMap<String, String>()
    private val HOTPATH_SAMPLER = RuntimeHotPathEvidenceSampler()
    private val reusedDisplayMetricsHits = AtomicInteger()
    private val perfettoRouteSamples = AtomicInteger()
    private val diagnosticCorrelationSamples = AtomicInteger()
    private val decisionProbeCounts = Array(4) { AtomicInteger() }
    private val decisionProbeComplete = Array(4) { AtomicBoolean() }

    /** Capture the source once so both events describe the fields before the write. */
    internal fun recordBeforeMetricsWrite(
        packageName: String?,
        resources: Resources,
        result: DisplayMetrics,
        config: Configuration,
        decision: ResourceProjectionDecision,
    ): String? {
        if (!RuntimeTransport.isCaptureActive) return null
        val stored = ResourcesImplStoredMetrics.peek(resources)
        if (stored !== result && result.densityDpi != 441 && decision.metricsDensityDpi() != 441) return null
        val details = "resultIdentity=${System.identityHashCode(result)}, storedIdentity=${stored?.let(System::identityHashCode)}" +
                ", liveStoredMetrics=${stored === result}, beforeDpi=${result.densityDpi}" +
                ", beforePixels=${result.widthPixels}x${result.heightPixels}" +
                ", config=${config.screenWidthDp}x${config.screenHeightDp}/sw${config.smallestScreenWidthDp}@${config.densityDpi}"
        RuntimeHotPathEvents.event(
            packageName, "viewport", "resources_read.metrics_live_writer", "before_apply",
            "$details, targetDpi=${decision.metricsDensityDpi()}, scope=${decision.scope}, reason=${decision.reason}",
        )
        return details
    }

    @Suppress("DEPRECATION")
    internal fun recordInvalidMetrics(
        packageName: String?,
        result: DisplayMetrics,
        resources: Any?,
        scope: String,
    ) {
        if (!BuildConfig.DEBUG || !RuntimeTransport.isCaptureActive) return
        val invalidWidth = result.widthPixels <= 0
        val invalidHeight = result.heightPixels <= 0
        val invalidDensityDpi = result.densityDpi <= 0
        val invalidDensity = !result.density.isFinite() || result.density <= 0f
        val invalidScaledDensity = !result.scaledDensity.isFinite() || result.scaledDensity <= 0f
        if (!invalidWidth && !invalidHeight && !invalidDensityDpi &&
            !invalidDensity && !invalidScaledDensity
        ) return
        if (invalidWidth) RuntimeHotPathEvents.countRoute("resources_read.invalid_fields", "invalid_width")
        if (invalidHeight) RuntimeHotPathEvents.countRoute("resources_read.invalid_fields", "invalid_height")
        if (invalidDensityDpi) RuntimeHotPathEvents.countRoute("resources_read.invalid_fields", "invalid_density_dpi")
        if (invalidDensity) RuntimeHotPathEvents.countRoute("resources_read.invalid_fields", "invalid_density")
        if (invalidScaledDensity) RuntimeHotPathEvents.countRoute("resources_read.invalid_fields", "invalid_scaled_density")
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("invalid_fields", "metrics", packageName ?: "", scope),
        ) {
            val stored = ResourcesImplStoredMetrics.peek(resources)
            val resultIdentity = Integer.toHexString(System.identityHashCode(result))
            val storedIdentity = stored?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "none"
            val implIdentity = ResourcesImplStoredMetrics.implementationOf(resources)
                ?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "none"
            "source=ResourcesRead(getDisplayMetrics), reason=invalid_metrics_geometry, " +
                    "fields=" + listOfNotNull(
                        "invalid_width".takeIf { invalidWidth },
                        "invalid_height".takeIf { invalidHeight },
                        "invalid_density_dpi".takeIf { invalidDensityDpi },
                        "invalid_density".takeIf { invalidDensity },
                        "invalid_scaled_density".takeIf { invalidScaledDensity },
                    ).joinToString(",") +
                    ",pid=" + currentPid() + ",resourcesIdentity=" +
                    Integer.toHexString(System.identityHashCode(resources)) +
                    ",implIdentity=" + implIdentity + ",resultIdentity=" + resultIdentity +
                    ",storedIdentity=" + storedIdentity + ",sameIdentity=" +
                    (stored === result) + ",result=" + result.widthPixels + "x" +
                    result.heightPixels + "@" + result.densityDpi + ",density=" +
                    result.density + ",scaledDensity=" + result.scaledDensity +
                    ",stored=" + (stored?.let {
                        it.widthPixels.toString() + "x" + it.heightPixels + "@" + it.densityDpi +
                                ",storedDensity=" + it.density + ",storedScaledDensity=" + it.scaledDensity
                    } ?: "none") + ",scope=" + scope
        }
        if (sample.emit) {
            RuntimeHotPathEvents.event(
                packageName,
                "viewport",
                "resources_read.invalid_fields",
                "probe",
                sample.detail,
            )
        }
    }

    private fun currentPid(): Int = try {
        Process.myPid()
    } catch (_: RuntimeException) {
        0
    }

    internal fun recordMetricsSkip(packageName: String?, reason: String?, detail: String?) {
        if (reason == "invalid_metrics_geometry") {
            RuntimeHotPathEvents.countRoute(
                "resources_read_display_metrics_override",
                "invalid_metrics_geometry",
            )
        }
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", "metrics", packageName ?: "", reason ?: ""),
        ) { detail ?: "" }
        if (sample.emit) {
            RuntimeHotPathEvents.skipped(
                packageName,
                "viewport",
                "resources_read_display_metrics_override",
                sample.detail
            )
        }
    }

    internal fun recordConfigurationSkip(
        packageName: String?,
        reason: String,
        detail: String,
    ) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", "configuration", packageName ?: "", reason),
        ) { detail }
        if (sample.emit) {
            RuntimeHotPathEvents.skipped(
                packageName,
                "viewport",
                "resources_read_configuration_override",
                sample.detail,
            )
        }
    }

    fun resetHotPathSamplerForTest() {
        HOTPATH_SAMPLER.resetForTest()
        reusedDisplayMetricsHits.set(0)
        perfettoRouteSamples.set(0)
        diagnosticCorrelationSamples.set(0)
        decisionProbeCounts.forEach { it.set(0) }
        decisionProbeComplete.forEach { it.set(false) }
        ResourcesMetricsReadReuse.clearForTest()
    }

    /**
     * Correlates the high-frequency ResourcesRead route with frame evidence
     * without adding a per-call log or transport write. LSPosed already keeps
     * these low-volume DPIS log lines in the diagnostic package.
     */
    fun recordDiagnosticCorrelation(packageName: String?, path: String) {
        if (!RuntimeTransport.isCaptureActive || Process.myTid() != Process.myPid()) {
            return
        }
        val sample = diagnosticCorrelationSamples.incrementAndGet()
        if (sample % DIAGNOSTIC_CORRELATION_STRIDE != 0) {
            return
        }
        RuntimeBridgeEvents.emitDiagnosticHotPath(
            "viewport",
            "probe",
            "resources_read_display_metrics_override",
            packageName,
            "source=ResourcesRead(getDisplayMetrics), path=$path, sample=$sample, " +
                    "elapsedRealtime=${SystemClock.elapsedRealtime()}, tid=${Process.myTid()}",
        )
    }

    /**
     * Keep route-to-frame correlation cheap: only the process main thread and
     * one in every 512 slow-path entries gets an atrace slice. This is
     * diagnostic evidence only; it does not write transport records or alter
     * the metrics decision.
     */
    fun shouldBeginPerfettoRouteSection(captureActive: Boolean): Boolean {
        if (!captureActive) {
            return false
        }
        if (Process.myTid() != Process.myPid()) {
            return false
        }
        val sample = perfettoRouteSamples.incrementAndGet()
        if (sample % PERFETTO_ROUTE_SAMPLE_STRIDE != 0) {
            return false
        }
        return true
    }

    fun recordPerfettoRouteInstant() {
        if (!RuntimeTransport.isCaptureActive || Process.myTid() != Process.myPid()) {
            return
        }
        val sample = perfettoRouteSamples.incrementAndGet()
        if (sample % PERFETTO_ROUTE_SAMPLE_STRIDE != 0) {
            return
        }
        Trace.beginSection("DPIS.ResourcesRead.call")
        Trace.endSection()
    }

    private const val DECISION_PROBE_SAMPLES_PER_OUTCOME = 2
    private const val PERFETTO_ROUTE_SAMPLE_STRIDE = 512
    private const val DIAGNOSTIC_CORRELATION_STRIDE = 2048

    fun recordReusedDisplayMetricsSkip(packageName: String?) {
        if (!RuntimeTransport.isCaptureActive) {
            return
        }
        val hit = reusedDisplayMetricsHits.incrementAndGet()
        if (hit % RuntimeHotPathEvents.BODY_SAMPLE_STRIDE != 0) {
            return
        }
        // A reused metrics hit is already counted by recordBodySample as the
        // mutually exclusive fast path. Publish the sampled evidence without
        // incrementing the separate skipped outcome or route calls again.
        RuntimeHotPathEvents.event(
            packageName,
            "viewport",
            "resources_read_display_metrics_override",
            "skipped",
            "source=ResourcesRead(getDisplayMetrics), reason=reused_stable_metrics, hitCount=$hit",
        )
    }

    internal fun recordDecisionProbe(path: String, decision: ResourceProjectionDecision?) {
        if (!BuildConfig.DEBUG) return
        val pathIndex = if (path.contains("metrics")) 2 else 0
        val outcomeIndex = if (decision == null) 0 else 1
        val sampleIndex = pathIndex + outcomeIndex
        val complete = decisionProbeComplete[sampleIndex]
        if (complete.get()) return
        val sample = decisionProbeCounts[sampleIndex].incrementAndGet()
        if (sample > DECISION_PROBE_SAMPLES_PER_OUTCOME) {
            complete.set(true)
            return
        }
        val outcome = if (decision == null) "miss" else "hit"
        DpisLog.i(
            "ResourcesRead decision probe: path=" + path +
                    ", result=" + outcome +
                    ", scope=" + (decision?.scope?.name ?: "none") +
                    ", generation=" + (decision?.generation ?: 0L),
        )
        if (sample == DECISION_PROBE_SAMPLES_PER_OUTCOME) complete.set(true)
    }

    internal fun logIfChanged(key: String?, message: String): Boolean {
        if (key == null) {
            DpisLog.i(message)
            return true
        }
        val previous = LAST_MESSAGES.put(key, message)
        if (message != previous) {
            DpisLog.i(message)
            return true
        }
        return false
    }

    internal fun describeConfiguration(config: Configuration?): String {
        if (config == null) {
            return "null"
        }
        return ("{widthDp=" + config.screenWidthDp
                + ",heightDp=" + config.screenHeightDp
                + ",smallestWidthDp=" + config.smallestScreenWidthDp
                + ",densityDpi=" + config.densityDpi
                + ",fontScale=" + config.fontScale + "}")
    }

    internal fun describeViewportResult(result: ViewportOverride.Result?): String {
        if (result == null) {
            return "null"
        }
        return ("{widthDp=" + result.widthDp
                + ",heightDp=" + result.heightDp
                + ",smallestWidthDp=" + result.smallestWidthDp
                + ",densityDpi=" + result.densityDpi + "}")
    }

    internal fun describeNullable(value: Int?): String {
        return if (value == null) "none" else value.toString()
    }
}
