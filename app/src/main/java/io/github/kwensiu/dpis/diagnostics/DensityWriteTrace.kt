package io.github.kwensiu.dpis.diagnostics

import android.annotation.SuppressLint
import android.os.Process
import android.os.Trace
import io.github.kwensiu.dpis.diagnostics.DensityWriteTrace.reportGate
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Emits Perfetto slices for the density writers so a capture can attribute a written
 * `densityDpi` to the route that produced it.
 *
 * Why this exists: the QQ 2026-11-09 captures show `metrics` holding 340 and 436 while the
 * override record's own target is 404, and a counter-only capture cannot say which writer put
 * them there. `applyScaledDensityIfChanged`, `ResourceProjectionCoordinator`,
 * `DisplayHookInstaller`, `ResourcesReadFallback.applyFontOnly` and the metrics reuse cache all
 * touch the same field, and nothing in the trace distinguishes them.
 *
 * Cost discipline, copied from `ResourcesReadHooker.beginPerfettoRouteSection`: emit
 * nothing unless a capture is running, stay off non-main threads, and sample by stride. The
 * slice label is built only after those checks pass, because an unsampled call must not
 * allocate.
 */
object DensityWriteTrace {
    /**
     * Opens a slice naming the writer and the value it is about to store.
     *
     * Returns `true` when a slice was opened, which the caller must pair with [end]. Every
     * early return happens before the section opens, so a `false` result can never leave an
     * unbalanced section behind.
     */
    // This API intentionally returns an open slice; callers own closing it around their work.
    @SuppressLint("UnclosedTrace")
    @JvmStatic
    fun begin(writer: String, densityDpi: Int, detail: String? = null): Boolean {
        val captureActive = RuntimeTransport.isCaptureActive
        if (!captureActive) {
            shouldEmit(writer, captureActive)
            return false
        }
        RuntimeHotPathEvents.countRoute(
            "viewport.density_write",
            writer + "/" + densityDpi,
        )
        if (!shouldEmit(writer, captureActive)) return false
        val label = if (detail.isNullOrEmpty()) {
            "DPIS.density/$writer/$densityDpi"
        } else {
            "DPIS.density/$writer/$densityDpi/$detail"
        }
        return try {
            Trace.beginSection(label)
            true
        } catch (ignored: RuntimeException) {
            // Trace is diagnostic only. A capture must never break a runtime route.
            false
        }
    }

    /** Convenience for the "open, record one value, close" shape. */
    @JvmStatic
    fun instant(writer: String, densityDpi: Int, detail: String? = null) {
        if (!begin(writer, densityDpi, detail)) return
        try {
            // Instant markers have no route work between their trace edges.
        } finally {
            end()
        }
    }

    @JvmStatic
    fun end() {
        try {
            Trace.endSection()
        } catch (ignored: RuntimeException) {
            // An unbalanced section only affects the capture, never the route.
        }
    }

    private fun shouldEmit(writer: String, captureActive: Boolean): Boolean {
        val newCapture = captureSession.update(captureActive)
        if (!captureActive) {
            return false
        }
        if (newCapture) {
            counters.clear()
            gateReports.clear()
        }
        val mainThread = isProcessMainThread()
        // Counted only during a capture so the stride and gate budget describe this session.
        val call = counters.computeIfAbsent(writer) { AtomicLong() }.incrementAndGet()
        val sampled = mainThread && call % SAMPLE_STRIDE == 0L
        reportGate(writer, captureActive, mainThread, sampled)
        return sampled
    }

    /**
     * `Process.myTid`/`myPid` are not mocked by the JVM unit-test harness, so the comparison
     * is wrapped rather than called inline. A throw here would reach the caller's runtime
     * route, and observation code must never break a write. A false result only costs one
     * missing slice.
     */
    private fun isProcessMainThread(): Boolean = try {
        Process.myTid() == Process.myPid()
    } catch (ignored: RuntimeException) {
        false
    }

    /**
     * A capture cannot show why a slice was not emitted, so the first few calls per writer
     * publish the three guard results as a log line. Two captures have already been spent
     * establishing that the slices are absent without being able to say which guard rejects
     * them.
     */
    private fun reportGate(writer: String, captureActive: Boolean, mainThread: Boolean, sampled: Boolean) {
        val seen = gateReports.computeIfAbsent(writer) { AtomicInteger() }
        val index = seen.incrementAndGet()
        if (index > GATE_REPORT_LIMIT) return
        DpisLog.i(
            "DPIS_DENSITY_TRACE_GATE writer=$writer, call=$index" +
                ", captureActive=$captureActive, mainThread=$mainThread" +
                ", tid=${threadIdOrUnknown()}, pid=${processIdOrUnknown()}, sampled=$sampled",
        )
    }

    private fun threadIdOrUnknown(): Int = try {
        Process.myTid()
    } catch (ignored: RuntimeException) {
        -1
    }

    private fun processIdOrUnknown(): Int = try {
        Process.myPid()
    } catch (ignored: RuntimeException) {
        -1
    }

    /** Tracks the active edge so counters and gate reports reset for every capture session. */
    private val captureSession = DensityTraceSession()

    /** One counter per writer so a chatty route cannot starve a quiet one. */
    private val counters = ConcurrentHashMap<String, AtomicLong>()

    /** Per-writer budget for [reportGate] so a hot route cannot flood the log. */
    private val gateReports = ConcurrentHashMap<String, AtomicInteger>()

    internal fun resetForTest() {
        captureSession.reset()
        counters.clear()
        gateReports.clear()
    }

    /**
     * A density write happens at most a few times per frame, unlike a resources read, so the
     * stride is far tighter than the 512 used for the read route.
     */
    private const val SAMPLE_STRIDE = 16L

    private const val GATE_REPORT_LIMIT = 4
}

/** Tracks capture-session edges without making diagnostic counters part of route policy. */
internal class DensityTraceSession {
    private val active = AtomicBoolean()

    /** Returns true only for the first observed call of each active capture session. */
    fun update(captureActive: Boolean): Boolean {
        if (!captureActive) {
            active.set(false)
            return false
        }
        return active.compareAndSet(false, true)
    }

    fun reset() {
        active.set(false)
    }
}
