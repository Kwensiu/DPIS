package io.github.kwensiu.dpis.diagnostics

import java.util.LinkedHashMap
import android.annotation.SuppressLint
import android.os.SystemClock
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.LongAdder

object RuntimeHotPathEvents {
    private val active = ConcurrentHashMap<String, ActiveMeasurement>()
    private const val ROUTE_FONT = "font"

    /**
     * One stored body sample per 50 entries. The sample list holds 4096
     * values, so recording every entry would describe only the first two
     * seconds of this hook. Stride 50 still times every entry for `maxUs`
     * and lets percentiles cover a full scroll.
     */
    const val BODY_SAMPLE_STRIDE = 50
    private const val MAX_LOGGED_ONCE_KEYS = 4096

    private val performanceCheckpoint = ProcessPerformanceCheckpoint()
    private val performance = ProcessPerformance()
    private val routeCounters = ConcurrentHashMap<String, LongAdder>()
    private val performanceSessionLock = Any()
    private val probeDiagnosticEmitted = AtomicBoolean(false)
    /** Keys whose first observation was already logged by [countRouteOnce]. */
    private val loggedOnceKeys = BoundedLoggedOnceKeys(MAX_LOGGED_ONCE_KEYS)

    @Volatile
    private var performanceSessionPath = ""

    @Volatile
    private var counterDeadlineElapsedMs = 0L

    /** The deadline is process-local; target processes need their own explicit arm call. */
    @JvmStatic
    fun armCounterWindow(durationMs: Long) {
        counterDeadlineElapsedMs = if (durationMs > 0L) {
            SystemClock.elapsedRealtime() + durationMs
        } else {
            0L
        }
    }

    @JvmStatic
    fun begin(packageName: String?, route: String?, detail: String?) {
        begin(packageName, ROUTE_FONT, route, detail)
    }

    @JvmStatic
    fun begin(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        detail: String?,
    ) {
        val key = key(packageName, categoryRoute, routeName, detail)
        preparePerformanceSession()
        performance.call(routeName)
        RuntimeEvents.recordPerformanceCall(packageName, routeName)
        record(packageName, categoryRoute, routeName, "begin", detail)
        // The begin event may enqueue transport and bridge work. Start latency
        // measurement afterwards so percentiles describe the target hook work,
        // not diagnostic publication performed ahead of that work.
        active[key] = ActiveMeasurement(System.nanoTime())
    }

    @JvmStatic
    fun applied(packageName: String?, route: String?, detail: String?) {
        applied(packageName, ROUTE_FONT, route, detail)
    }

    @JvmStatic
    fun applied(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        detail: String?,
    ) {
        preparePerformanceSession()
        // Capture mutation latency before diagnostic publication. The event,
        // transport, and bridge writes below are evidence delivery work, not
        // the target route's mutation cost.
        recordDurationIfNeeded(packageName, categoryRoute, routeName, detail)
        RuntimeEvents.recordPerformanceApplied(packageName, routeName)
        performance.applied(routeName)
        recordPerformanceIfDue(packageName)
        record(packageName, categoryRoute, routeName, "applied", detail)
    }

    @JvmStatic
    fun skipped(packageName: String?, route: String?, detail: String?) {
        skipped(packageName, ROUTE_FONT, route, detail)
    }

    @JvmStatic
    fun skipped(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        detail: String?,
    ) {
        preparePerformanceSession()
        /**
         * calls contract:
         * - Counts every callback entering the hook, including begin and
         *   standalone skipped paths.
         * - A begin -> skipped pair counts twice (historical behavior).
         * - Do not deduplicate by checking active; that would make calls < skipped.
         */
        performance.call(routeName)
        RuntimeEvents.recordPerformanceCall(packageName, routeName)
        recordDurationIfNeeded(packageName, categoryRoute, routeName, detail)
        performance.skipped(routeName, skipReason(detail))
        RuntimeEvents.recordPerformanceSkipped(
            packageName,
            routeName,
            skipReason(detail),
        )
        recordPerformanceIfDue(packageName)
        record(packageName, categoryRoute, routeName, "skipped", detail)
        active.remove(key(packageName, categoryRoute, routeName, detail))
    }

    @JvmStatic
    fun kept(packageName: String?, route: String?, detail: String?) {
        kept(packageName, ROUTE_FONT, route, detail)
    }

    @JvmStatic
    fun kept(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        detail: String?,
    ) {
        preparePerformanceSession()
        performance.call(routeName)
        performance.kept(routeName)
        RuntimeEvents.recordPerformanceCall(packageName, routeName)
        RuntimeEvents.recordPerformanceKept(packageName, routeName)
        recordPerformanceIfDue(packageName)
        // Kept is an aggregate-only outcome. It is intentionally not emitted
        // as one timeline/transport/bridge record per callback because a kept
        // callback performs no mutation; the aggregate remains full-fidelity.
    }

    /**
     * Records one measured hook body without a per-call timeline event.
     * The same call stays in place after a fast path is added, so before and
     * after percentiles describe the same timed region.
     */
    @JvmStatic
    fun recordBodySample(
        packageName: String?,
        routeName: String?,
        durationNs: Long,
        path: String? = null,
    ) {
        if (!RuntimeTransport.isCaptureActive || !counterWindowOpen()) {
            return
        }
        preparePerformanceSession()
        performance.recordBodySample(
            routeName,
            durationNs,
            BODY_SAMPLE_STRIDE,
            path,
        )
        recordPerformanceIfDue(packageName)
    }

    internal fun recordBodySampleWithOutcome(
        packageName: String?,
        routeName: String?,
        durationNs: Long,
        path: String,
        outcome: ProcessPerformanceOutcome,
        reason: String? = null,
        outcomePath: String? = null,
    ) {
        if (!RuntimeTransport.isCaptureActive || !counterWindowOpen()) return
        preparePerformanceSession()
        performance.recordBodySampleWithOutcome(
            routeName,
            durationNs,
            BODY_SAMPLE_STRIDE,
            path,
            outcome,
            reason,
            outcomePath,
        )
        recordPerformanceIfDue(packageName)
    }

    /**
     * Counts one branch without building a label on the hot path.
     *
     * Callers on the Resources and Display callbacks run thousands of times per session.
     * Concatenating a label before the capture check would charge every call for a string
     * that only a capture reads, which is the allocation pressure that showed up as
     * sustained GC on device.
     */
    @JvmStatic
    fun countBranch(route: String?, success: Boolean, labelWhenTrue: String, labelWhenFalse: String) {
        if (!RuntimeTransport.isCaptureActive || !counterWindowOpen()) {
            return
        }
        countRoute(route, if (success) labelWhenTrue else labelWhenFalse)
    }

    @JvmStatic
    fun countRoute(route: String?, path: String?) {
        if (!RuntimeTransport.isCaptureActive || !counterWindowOpen()) {
            return
        }
        preparePerformanceSession()
        val normalizedPath = valueOrDefault(path, "unspecified")
            .replace("%", "%25")
            .replace("|", "%7C")
        val key = valueOrDefault(route, "unknown") + "/" + normalizedPath
        routeCounters.computeIfAbsent(key) { LongAdder() }.increment()
    }

    @JvmStatic
    fun counterSnapshot(): Map<String, Long> = routeCounters.entries.associate { entry ->
        entry.key to entry.value.sum()
    }

    /**
     * Counts one diagnostic branch and logs it once per distinct [detailsKey].
     *
     * This exists for probes whose interesting payload is the *values* seen on the first
     * occurrence of a state, not a per-call sample. Logging every occurrence would put a file
     * append on a hot path that runs tens of thousands of times per capture, so only the first
     * observation of each key is written and every occurrence is counted.
     */
    @JvmStatic
    fun countRouteOnce(route: String?, path: String?, detailsKey: String?, details: String?) {
        countRoute(route, path)
        if (!RuntimeTransport.isCaptureActive || !counterWindowOpen()) return
        val key = valueOrDefault(detailsKey, "unspecified")
        if (!loggedOnceKeys.add(key)) return
        DpisLog.i("${valueOrDefault(route, "unknown")} first observation: ${valueOrDefault(details, "")}")
    }

    @JvmStatic
    fun performanceSnapshotForTest(): Map<String, ProcessPerformance.RouteSnapshot> {
        return performance.snapshot()
    }

    @JvmStatic
    fun probe(packageName: String?, route: String?, detail: String?) {
        probe(packageName, ROUTE_FONT, route, detail)
    }

    @JvmStatic
    fun probe(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        detail: String?,
    ) {
        preparePerformanceSession()
        if (RuntimeTransport.isCaptureActive && probeDiagnosticEmitted.compareAndSet(false, true)) {
            RuntimeBridgeEvents.emitTransportDiagnostic(
                packageName,
                currentProcessName(),
                "probeEntered=true, category=$categoryRoute, routeName=$routeName, stage=probe",
            )
        }
        record(packageName, categoryRoute, routeName, "probe", detail)
    }

    @JvmStatic
    fun event(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        stage: String?,
        detail: String?,
    ) = event(packageName, categoryRoute, routeName, stage, detail, "app-process")

    @JvmStatic
    fun event(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        stage: String?,
        detail: String?,
        plane: String?,
    ) {
        record(packageName, categoryRoute, routeName, stage, detail, plane)
    }

    @JvmStatic
    fun end(packageName: String?, route: String?, detail: String?) {
        end(packageName, ROUTE_FONT, route, detail)
    }

    @JvmStatic
    fun end(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        detail: String?,
    ) {
        val key = key(packageName, categoryRoute, routeName, detail)
        val measurement = active.remove(key)
        val durationNs = measurement?.durationNsOr(System.nanoTime()) ?: -1L
        val durationMs = if (durationNs >= 0L) durationNs / 1_000_000L else -1L
        val message = if (durationMs >= 0L) {
            "$detail, durationMs=$durationMs"
        } else {
            detail
        }
        if (measurement != null && !measurement.durationRecorded) {
            performance.duration(routeName, durationNs)
            RuntimeEvents.recordPerformanceDuration(packageName, routeName, durationNs)
        }
        recordPerformanceIfDue(packageName)
        record(packageName, categoryRoute, routeName, "end", message)
    }

    @JvmStatic
    fun resetForTest() {
        active.clear()
        performance.reset()
        routeCounters.clear()
        performanceCheckpoint.reset(0L)
        probeDiagnosticEmitted.set(false)
        loggedOnceKeys.clear()
        performanceSessionPath = ""
        counterDeadlineElapsedMs = 0L
    }

    @JvmStatic
    fun resetForHotReload() {
        routeCounters.clear()
        loggedOnceKeys.clear()
        counterDeadlineElapsedMs = 0L
        performanceCheckpoint.resetCounterBaseline(monotonicNowMs())
    }

    private fun recordDurationIfNeeded(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        detail: String?,
    ) {
        val measurement = active[key(packageName, categoryRoute, routeName, detail)] ?: return
        if (!measurement.markDurationRecorded()) {
            return
        }
        val durationNs = measurement.durationNsOr(System.nanoTime())
        performance.duration(routeName, durationNs)
        RuntimeEvents.recordPerformanceDuration(packageName, routeName, durationNs)
    }

    private fun counterWindowOpen(): Boolean {
        val deadline = counterDeadlineElapsedMs
        return deadline == 0L || SystemClock.elapsedRealtime() <= deadline
    }

    private fun record(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        stage: String?,
        detail: String?,
        plane: String? = "app-process",
    ) {
        val message = "hot path route=$routeName, plane=${valueOrDefault(plane, "app-process")}, $detail"
        RuntimeEvents.recordStructured(
            packageName,
            valueOrDefault(categoryRoute, ROUTE_FONT),
            routeName,
            stage,
            "I",
            message,
        )
        RuntimeTransport.consumeDiscoveryDiagnostic()?.let { discovery ->
            RuntimeBridgeEvents.emitTransportDiagnostic(
                packageName,
                currentProcessName(),
                discovery,
            )
        }
        RuntimeBridgeEvents.emitHotPath(
            categoryRoute,
            stage,
            routeName,
            packageName,
            detail,
            plane,
        )
    }

    private fun key(
        packageName: String?,
        categoryRoute: String?,
        routeName: String?,
        detail: String?,
    ): String {
        return valueOrDefault(packageName, "unknown") +
                "|" + valueOrDefault(categoryRoute, ROUTE_FONT) +
                "|" + valueOrDefault(routeName, "unknown") +
                "|" + valueOrDefault(detail, "")
    }

    private fun recordPerformanceIfDue(packageName: String?) {
        if (!RuntimeTransport.isCaptureActive) {
            return
        }
        val wallClockNow = System.currentTimeMillis()
        if (!performance.shouldPublish(wallClockNow)) {
            return
        }
        val routes = performance.snapshot()
        val counters = LinkedHashMap(counterSnapshot())
        counters.putAll(
            performanceCheckpoint.snapshotDeltas(
                routes,
                counters,
                monotonicNowMs(),
            ),
        )
        RuntimeTransport.recordPerformanceSnapshot(
            packageName,
            currentProcessName(),
            currentPid(),
            routes,
            counters,
        )
    }

    @SuppressLint("NewApi")
    private fun currentProcessName(): String {
        // Application.getProcessName is unavailable before API 28; the linkage
        // fallback keeps this diagnostic-only signal optional on older devices.
        return try {
            android.app.Application.getProcessName()
        } catch (ignored: RuntimeException) {
            ""
        } catch (ignored: LinkageError) {
            ""
        }
    }

    private fun currentPid(): Int {
        return try {
            android.os.Process.myPid()
        } catch (ignored: RuntimeException) {
            0
        } catch (ignored: LinkageError) {
            0
        }
    }

    private fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000L

    private fun preparePerformanceSession() {
        val eventPath = RuntimeTransport.activeEventPath()
        if (eventPath.isBlank()) {
            return
        }
        if (eventPath != performanceSessionPath) {
            synchronized(performanceSessionLock) {
                if (eventPath != performanceSessionPath) {
                    performance.reset()
                    performanceCheckpoint.reset(monotonicNowMs(), counterSnapshot())
                    probeDiagnosticEmitted.set(false)
                    performanceSessionPath = eventPath
                }
            }
        }
    }

    private fun skipReason(detail: String?): String {
        if (detail.isNullOrBlank()) {
            return "unspecified"
        }
        val normalized = detail.lowercase()
        return when {
            normalized.contains("already") -> "already_applied"
            normalized.contains("no delta") || normalized.contains("unchanged") -> "no_delta"
            normalized.contains("unsupported") -> "unsupported"
            normalized.contains("exception") || normalized.contains("error") -> "error"
            normalized.contains("stable_") -> "stable"
            else -> "other"
        }
    }

    private fun valueOrDefault(value: String?, fallback: String): String {
        val normalized = value?.trim().orEmpty()
        return if (normalized.isEmpty()) fallback else normalized
    }

    private class ActiveMeasurement(private val startedAt: Long) {
        @Volatile
        private var mutationDurationNs = -1L

        @Volatile
        var durationRecorded = false
            private set

        @Synchronized
        fun markDurationRecorded(): Boolean {
            if (durationRecorded) {
                return false
            }
            mutationDurationNs = maxOf(0L, System.nanoTime() - startedAt)
            durationRecorded = true
            return true
        }

        fun durationNsOr(now: Long): Long {
            val recorded = mutationDurationNs
            return if (recorded >= 0L) recorded else maxOf(0L, now - startedAt)
        }
    }
}
