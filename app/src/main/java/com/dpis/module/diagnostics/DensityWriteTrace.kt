package com.dpis.module.diagnostics

import android.os.Process
import android.os.Trace
import com.dpis.module.diagnostics.device.RuntimeTransport
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Emits Perfetto slices for the density writers so a capture can attribute a written
 * `densityDpi` to the route that produced it.
 *
 * Why this exists: the QQ 2026-11-09 captures show `metrics` holding 340 and 436 while the
 * override record's own target is 404, and a counter-only capture cannot say which writer put
 * them there. `applyScaledDensityIfChanged`, `ResourcesImplOverrideEngine`,
 * `DisplayHookInstaller`, `ResourcesMetricsRead.applyFontOnly` and the metrics reuse cache all
 * touch the same field, and nothing in the trace distinguishes them.
 *
 * Cost discipline, copied from `ResourcesReadHookInstaller.beginPerfettoRouteSection`: emit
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
    @JvmStatic
    fun begin(writer: String, densityDpi: Int, detail: String? = null): Boolean {
        if (!shouldEmit(writer)) return false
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
        if (begin(writer, densityDpi, detail)) {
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

    private fun shouldEmit(writer: String): Boolean {
        if (!RuntimeTransport.isCaptureActive) return false
        // A section opened on another thread would attribute the write to the wrong track.
        if (Process.myTid() != Process.myPid()) return false
        val counter = counters.computeIfAbsent(writer) { AtomicLong() }
        return counter.incrementAndGet() % SAMPLE_STRIDE == 0L
    }

    /** One counter per writer so a chatty route cannot starve a quiet one. */
    private val counters = ConcurrentHashMap<String, AtomicLong>()

    internal fun resetForTest() {
        counters.clear()
    }

    /**
     * A density write happens at most a few times per frame, unlike a resources read, so the
     * stride is far tighter than the 512 used for the read route.
     */
    private const val SAMPLE_STRIDE = 16L
}
