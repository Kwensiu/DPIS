package io.github.kwensiu.dpis.diagnostics

import java.util.LinkedHashMap

internal class ProcessPerformanceCheckpoint {
    private var checkpointElapsedMs = 0L
    private var windowSequence = 0L
    private val previousRouteValues = HashMap<String, Long>()
    private val previousCounterValues = LinkedHashMap<String, Long>()

    @Synchronized
    fun reset(startElapsedMs: Long, counterBaseline: Map<String, Long> = emptyMap()) {
        checkpointElapsedMs = startElapsedMs
        windowSequence = 0L
        previousRouteValues.clear()
        previousCounterValues.clear()
        for ((key, value) in counterBaseline) {
            if (isResourceCounter(key) && previousCounterValues.size < MAX_COUNTER_KEYS) {
                previousCounterValues[key] = value
            }
        }
    }

    @Synchronized
    fun resetCounterBaseline(nowElapsedMs: Long) {
        checkpointElapsedMs = nowElapsedMs
        windowSequence = 0L
        previousCounterValues.clear()
    }

    @Synchronized
    fun snapshotDeltas(
        routes: Map<String, ProcessPerformance.RouteSnapshot>,
        counters: Map<String, Long>,
        nowElapsedMs: Long,
    ): Map<String, Long> {
        val startElapsedMs = checkpointElapsedMs
        val result = LinkedHashMap<String, Long>()
        result["checkpoint/window_start_monotonic_ms"] = startElapsedMs
        result["checkpoint/window_end_monotonic_ms"] = nowElapsedMs
        result["checkpoint/window_duration_ms"] = (nowElapsedMs - startElapsedMs).coerceAtLeast(0L)
        result["checkpoint/window_count"] = ++windowSequence
        result["checkpoint/window_first"] = if (windowSequence == 1L) 1L else 0L

        var routeCount = 0
        for ((route, snapshot) in routes) {
            if (!isResourceRoute(route)) continue
            if (routeCount >= MAX_ROUTE_KEYS) {
                result["checkpoint/route_deltas_truncated"] = 1L
                break
            }
            routeCount++
            val prefix = "delta/route/$route/"
            putDelta(result, previousRouteValues, prefix + "calls", snapshot.calls)
            putDelta(result, previousRouteValues, prefix + "applied", snapshot.applied)
            putDelta(result, previousRouteValues, prefix + "kept", snapshot.kept)
            putDelta(result, previousRouteValues, prefix + "skipped", snapshot.skipped)
            for ((reason, count) in snapshot.skipReasons) {
                putDelta(result, previousRouteValues, prefix + "skipReasons/$reason", count)
            }
            for ((path, count) in snapshot.pathCounts) {
                putDelta(result, previousRouteValues, prefix + "pathCounts/$path", count)
            }
        }
        if (!result.containsKey("checkpoint/route_deltas_truncated")) {
            result["checkpoint/route_deltas_truncated"] = 0L
        }

        var countersTruncated = false
        for ((key, value) in counters) {
            if (!isResourceCounter(key)) continue
            if (!previousCounterValues.containsKey(key) &&
                previousCounterValues.size >= MAX_COUNTER_KEYS
            ) {
                countersTruncated = true
                continue
            }
            val previous = if (previousCounterValues.containsKey(key)) {
                previousCounterValues.put(key, value) ?: 0L
            } else {
                previousCounterValues[key] = value
                0L
            }
            result["delta/counter/$key"] = (value - previous).coerceAtLeast(0L)
        }
        result["checkpoint/counter_deltas_truncated"] = if (countersTruncated) 1L else 0L
        checkpointElapsedMs = nowElapsedMs
        return result
    }

    private fun putDelta(
        output: MutableMap<String, Long>,
        previous: MutableMap<String, Long>,
        key: String,
        value: Long,
    ) {
        val oldValue = previous.put(key, value) ?: 0L
        output[key] = (value - oldValue).coerceAtLeast(0L)
    }

    private fun isResourceRoute(route: String): Boolean =
        route.startsWith("font.resources") ||
            route.startsWith("resources_impl.stored_metrics") ||
            route == "resources_impl.replay"

    private fun isResourceCounter(key: String): Boolean =
        key.startsWith("font.") || key.startsWith("resources") || key.startsWith("resource_")

    private companion object {
        const val MAX_ROUTE_KEYS = 16
        const val MAX_COUNTER_KEYS = 64
    }
}
