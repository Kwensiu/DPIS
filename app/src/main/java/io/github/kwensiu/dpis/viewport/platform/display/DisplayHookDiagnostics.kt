package io.github.kwensiu.dpis.viewport.platform.display

import android.annotation.SuppressLint
import android.os.Trace
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.runtime.probe.RuntimeHotPathEvidenceSampler
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal object DisplayHookDiagnostics {
    private val perfettoRouteSamples = AtomicInteger()
    private const val PERFETTO_ROUTE_SAMPLE_STRIDE = 512
    private const val PERFETTO_ROUTE_WARMUP_SAMPLES = 8
    private val LAST_MESSAGES = ConcurrentHashMap<String, String>()
    private val HOTPATH_SAMPLER = RuntimeHotPathEvidenceSampler()
    // DisplayViewportProjection closes this sampled section in its projection finally block.
    @SuppressLint("UnclosedTrace")
    fun beginPerfettoRouteSection(): Boolean {
        if (!RuntimeTransport.isCaptureAdvertised()) {
            return false
        }
        val sample = perfettoRouteSamples.incrementAndGet()
        if (sample > PERFETTO_ROUTE_WARMUP_SAMPLES &&
            sample % PERFETTO_ROUTE_SAMPLE_STRIDE != 0
        ) {
            return false
        }
        Trace.beginSection("DPIS.DisplayMetrics.slow")
        return true
    }

    fun logIfChanged(key: String, message: String): Boolean {
        val previous = LAST_MESSAGES.put(key, message)
        if (message != previous) {
            DpisLog.i(message)
            return true
        }
        return false
    }

    fun resetHotPathSamplerForTest() {
        HOTPATH_SAMPLER.resetForTest()
    }

    fun recordViewportProbeAtMostEvery(
        targetPackageName: String?,
        routeName: String?,
        detail: String?,
    ) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("probe", routeName ?: "", detail ?: ""),
        ) { detail ?: "" }
        if (sample.emit) {
            val sampledDetail = sample.detail
            DpisLog.i(
                ("DPIS_VIEWPORT Display callback: package=" + safeValue(targetPackageName)
                        + ", route=" + routeName
                        + ", " + sampledDetail)
            )
            RuntimeHotPathEvents.probe(
                targetPackageName,
                "viewport",
                routeName,
                sampledDetail
            )
        }
    }

    fun recordViewportSkipAtMostEvery(
        targetPackageName: String?,
        routeName: String?,
        detail: String?,
    ) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", routeName ?: "", detail ?: ""),
        ) { detail ?: "" }
        if (sample.emit) {
            val sampledDetail = sample.detail
            DpisLog.i(
                ("DPIS_VIEWPORT Display skip: package=" + safeValue(targetPackageName)
                        + ", route=" + routeName
                        + ", " + sampledDetail)
            )
            RuntimeHotPathEvents.skipped(
                targetPackageName,
                "viewport",
                routeName,
                sampledDetail
            )
        }
    }

    fun safeValue(value: String?): String {
        return if (value == null || value.isBlank()) "unknown" else value
    }

}
