package io.github.kwensiu.dpis.diagnostics

import kotlin.math.min

internal object ProcessPerformanceParser {
    @JvmStatic
    fun parse(events: List<String>?): List<ProcessSummary> {
        if (events == null) {
            return emptyList()
        }
        val summaries = LinkedHashMap<String, ProcessSummary>()
        val orderedEvents = ArrayList<String?>(events.size)
        orderedEvents.addAll(events)
        LsposedTimelineParser.sortTimelineEvents(orderedEvents)
        val checkpointProcesses = HashMap<String, String>()
        for (nullableEvent in orderedEvents) {
            val event = nullableEvent ?: continue
            val structured = structuredFields(event)
            val message = aggregateMessage(event, structured) ?: continue
            val process = processName(event, structured, message)
            if (process == "unknown") continue
            val pid = valueOrDefault(field(message, "pid="), structured?.pid ?: "unknown")
            val checkpoint = checkpointWindow(event, structured, pid, message) ?: continue
            checkpointProcesses.putIfAbsent(checkpoint.windowKey, process)
        }

        val seenCheckpointWindows = HashSet<String>()
        val latestCheckpointEnds = HashMap<String, Long>()
        for (nullableEvent in orderedEvents) {
            val event = nullableEvent ?: continue
            val structured = structuredFields(event)
            val message = aggregateMessage(event, structured) ?: continue
            val rawProcess = processName(event, structured, message)
            val pid = valueOrDefault(field(message, "pid="), structured?.pid ?: "unknown")
            val checkpoint = checkpointWindow(event, structured, pid, message)
            val process = if (rawProcess == "unknown" && checkpoint != null) {
                checkpointProcesses[checkpoint.windowKey] ?: rawProcess
            } else {
                rawProcess
            }
            val summary = summaries.getOrPut("$process|$pid") {
                ProcessSummary(process, pid)
            }
            val counters = field(message, "counters=")
            val includeDeltas = checkpoint == null ||
                    seenCheckpointWindows.add(checkpoint.windowKey)
            val includeLatestSnapshot = if (checkpoint == null) {
                true
            } else {
                val processKey = "$process|${checkpoint.processIdentityKey}"
                val latestEnd = latestCheckpointEnds[processKey]
                if (latestEnd == null || checkpoint.endMonotonicMs >= latestEnd) {
                    if (latestEnd == null || checkpoint.endMonotonicMs > latestEnd) {
                        latestCheckpointEnds[processKey] = checkpoint.endMonotonicMs
                    }
                    true
                } else {
                    false
                }
            }
            if (counters.isNotBlank()) {
                parseCounts(
                    counters,
                    summary.counters,
                    includeDeltas = includeDeltas,
                    includeSnapshots = includeLatestSnapshot,
                )
            }
            if (!includeLatestSnapshot) continue
            val routeParts = message.split(";route=")
            for (routeIndex in 1 until routeParts.size) {
                val routePart = routeParts[routeIndex]
                if (routePart.isBlank()) {
                    continue
                }
                val route = parseRoute(routePart) ?: continue
                summary.routes[route.route] = route
            }
        }
        return summaries.values.sortedWith(
            compareBy<ProcessSummary> { it.process }.thenBy { it.pid },
        )
    }

    private fun aggregateMessage(
        event: String,
        structured: StructuredFields?,
    ): String? {
        val isAggregate = if (structured != null) {
            structured.category == "performance" && structured.stage == "aggregate"
        } else {
            event.contains("category=performance") && event.contains("stage=aggregate")
        }
        if (!isAggregate) return null
        return structured?.message ?: field(event, "message=")
    }

    private fun processName(
        event: String,
        structured: StructuredFields?,
        message: String,
    ): String = if (structured != null) {
        processNameOrNull(structured.process)
            ?: processNameOrNull(field(message, "process="))
            ?: "unknown"
    } else {
        processNameOrNull(tokenField(event.substringBefore("message="), "process="))
            ?: processNameOrNull(field(message, "process="))
            ?: "unknown"
    }

    private fun structuredFields(event: String): StructuredFields? {
        val columns = event.split('\t')
        if (columns.size < 9 || columns[2] != "performance" || columns[5] != "aggregate") {
            return null
        }
        return StructuredFields(
            category = columns[2],
            stage = columns[5],
            process = columns[6],
            pid = field(columns[8], "pid="),
            message = columns[8],
            sessionId = columns.getOrNull(16).orEmpty(),
            correlationId = columns.getOrNull(17).orEmpty(),
        )
    }

    private class StructuredFields(
        val category: String,
        val stage: String,
        val process: String,
        val pid: String,
        val message: String,
        val sessionId: String,
        val correlationId: String,
    )

    private data class CheckpointWindow(
        val processIdentityKey: String,
        val windowKey: String,
        val endMonotonicMs: Long,
    )

    @JvmStatic
    fun parseMutationAppliedFallback(events: List<String>?): List<ProcessSummary> {
        if (events == null) {
            return emptyList()
        }
        val summaries = LinkedHashMap<String, ProcessSummary>()
        for (event in events) {
            if (!event.contains("stage=mutation_applied")) {
                continue
            }
            val process = valueOrDefault(tokenField(event, "process="), "unknown")
            val route = appliedRoute(event)
            if (route.isBlank()) {
                continue
            }
            val summary = summaries.getOrPut("$process|unknown") {
                ProcessSummary(process, "unknown")
            }
            val routeSummary = summary.routes.getOrPut(route) { RouteSummary(route) }
            routeSummary.calls++
            routeSummary.applied++
        }
        return summaries.values.sortedBy { it.process }
    }

    private fun parseRoute(value: String): RouteSummary? {
        val fields = value.substringBefore(";counters=").split(',')
        if (fields.size < 2) {
            return null
        }
        val route = fields[0].trim()
        if (route.isBlank()) {
            return null
        }
        val summary = RouteSummary(route)
        for (i in 1 until fields.size) {
            val field = fields[i].trim()
            val separator = field.indexOf('=')
            if (separator <= 0) {
                continue
            }
            val name = field.substring(0, separator)
            val rawValue = field.substring(separator + 1)
            val numericValue = parseLong(rawValue)
            when (name) {
                "calls" -> summary.calls = numericValue
                "applied" -> summary.applied = numericValue
                "skipped" -> summary.skipped = numericValue
                "kept" -> summary.kept = numericValue
                "measuredCalls" -> summary.measuredCalls = numericValue
                "sampleStride" -> summary.sampleStride = numericValue.toInt()
                "p50Us" -> summary.p50Us = numericValue
                "p95Us" -> summary.p95Us = numericValue
                "p99Us" -> summary.p99Us = numericValue
                "maxUs" -> summary.maxUs = numericValue
                "skipReasons" -> parseCounts(rawValue, summary.skipReasons)
                "pathCounts" -> parseCounts(rawValue, summary.pathCounts)
            }
        }
        return summary
    }

    private fun field(value: String?, prefix: String): String {
        if (value == null) {
            return ""
        }
        var start = value.indexOf(prefix)
        if (start < 0) {
            return ""
        }
        start += prefix.length
        if (prefix == "message=") {
            return value.substring(start).trim()
        }
        val comma = value.indexOf(',', start)
        val semicolon = value.indexOf(';', start)
        var end = value.length
        if (comma >= 0) {
            end = min(end, comma)
        }
        if (semicolon >= 0) {
            end = min(end, semicolon)
        }
        return value.substring(start, end).trim()
    }

    fun tokenField(value: String?, prefix: String): String {
        if (value == null) {
            return ""
        }
        var start = value.indexOf(prefix)
        if (start < 0) {
            return ""
        }
        start += prefix.length
        var end = value.indexOf(' ', start)
        if (end < 0) {
            end = value.length
        }
        return value.substring(start, end).trim()
    }

    private fun appliedRoute(event: String?): String {
        val message = field(event, "message=")
        val hookId = field(message, "hookId=")
        if (!hookId.isBlank()) {
            return hookId
        }
        val routeName = tokenField(event, "routeName=")
        if (!routeName.isBlank()) {
            return routeName
        }
        return tokenField(event, "route=")
    }

    private fun parseCounts(
        value: String,
        target: MutableMap<String, Long>,
        includeDeltas: Boolean = true,
        includeSnapshots: Boolean = true,
    ) {
        for (entry in value.split('|')) {
            val separator = entry.lastIndexOf(':')
            if (separator <= 0) {
                continue
            }
            val key = decodeCounterKey(entry.substring(0, separator))
            val isDelta = key.startsWith("delta/")
            if ((isDelta && !includeDeltas) || (!isDelta && !includeSnapshots)) continue
            val count = entry.substring(separator + 1).toLongOrNull() ?: 0L
            target[key] = if (isDelta) {
                target.getOrDefault(key, 0L) + count
            } else {
                count
            }
        }
    }

    private fun checkpointWindow(
        event: String,
        structured: StructuredFields?,
        pid: String,
        message: String,
    ): CheckpointWindow? {
        if (pid.isBlank() || pid.equals("unknown", ignoreCase = true)) return null
        val counters = field(message, "counters=")
        val start = counterValue(counters, "checkpoint/window_start_monotonic_ms")
            ?.toLongOrNull() ?: return null
        val end = counterValue(counters, "checkpoint/window_end_monotonic_ms")
            ?.toLongOrNull() ?: return null
        val sessionId = structured?.sessionId?.takeIf { it.isNotBlank() }
            ?: tokenField(event.substringBefore("message="), "sessionId=")
        val correlationId = structured?.correlationId?.takeIf { it.isNotBlank() }
            ?: tokenField(event.substringBefore("message="), "correlationId=")
        val captureId = sequenceOf(sessionId, correlationId).firstOrNull {
            it.isNotBlank() && !it.equals("unknown", ignoreCase = true)
        } ?: return null
        val processIdentityKey = "$captureId|$pid"
        return CheckpointWindow(
            processIdentityKey = processIdentityKey,
            windowKey = "$processIdentityKey|$start|$end",
            endMonotonicMs = end,
        )
    }

    private fun counterValue(counters: String, key: String): String? {
        for (entry in counters.split('|')) {
            val separator = entry.lastIndexOf(':')
            if (separator > 0 && entry.substring(0, separator) == key) {
                return entry.substring(separator + 1)
            }
        }
        return null
    }

    private fun decodeCounterKey(value: String): String =
        value.replace("%7C", "|", ignoreCase = true).replace("%25", "%")

    private fun processNameOrNull(value: String?): String? {
        val normalized = value?.trim().orEmpty()
        return normalized.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
    }

    private fun valueOrDefault(value: String?, fallback: String): String {
        val normalized = value?.trim().orEmpty()
        return normalized.ifEmpty { fallback }
    }

    private fun parseLong(value: String): Long {
        return value.trim().toLongOrNull() ?: 0L
    }

    class ProcessSummary(
        @JvmField val process: String,
        @JvmField val pid: String,
    ) {
        @JvmField
        val routes: MutableMap<String, RouteSummary> = LinkedHashMap()

        @JvmField
        val counters: MutableMap<String, Long> = LinkedHashMap()
    }

    class RouteSummary(
        @JvmField val route: String,
    ) {
        @JvmField
        var calls: Long = 0

        @JvmField
        var applied: Long = 0

        @JvmField
        var skipped: Long = 0

        @JvmField
        var kept: Long = 0

        @JvmField
        val skipReasons: MutableMap<String, Long> = LinkedHashMap()

        @JvmField
        var measuredCalls: Long = 0

        @JvmField
        var sampleStride: Int = 0

        @JvmField
        var p50Us: Long = 0

        @JvmField
        var p95Us: Long = 0

        @JvmField
        var p99Us: Long = 0

        @JvmField
        var maxUs: Long = 0

        @JvmField
        val pathCounts: MutableMap<String, Long> = LinkedHashMap()
    }
}
