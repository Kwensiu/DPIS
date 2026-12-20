package io.github.kwensiu.dpis.diagnostics

/**
 * The debug workload interval recovered for one capture, or the explicit reason a capture
 * cannot attribute one.
 *
 * The marker stream (`diagnostic-automation-status.txt`) is a control-plane log shared by the
 * automation host, the marker receiver, and session lifecycle states, and its file can outlive
 * the capture that wrote it. A window is therefore only trusted when its `workload_started` and
 * `workload_ended` markers both fall inside the capture being exported. Every other case is
 * reported as [Unavailable] with a stable reason token, so an exported package never carries a
 * window recorded by another run and an analyst can always tell "no workload" from
 * "marker pipeline broken".
 *
 * The automation producer and this resolver are debug/diagnostic-only. They do not touch runtime
 * hooks, resources, font, or viewport behavior.
 */
internal sealed class WorkloadWindow {
    /** Stable tokens consumed by the diagnostic analysis tools; do not rename silently. */
    enum class UnavailableReason(val token: String) {
        /** No marker stream was readable for this capture. */
        NO_MARKER_STREAM("no_marker_stream"),

        /** The stream carries workload markers, but none inside this capture's session bounds. */
        OUTSIDE_SESSION("outside_session"),

        /** A start was recorded without a matching end; typically an aborted capture. */
        NO_END_MARKER("no_end_marker"),

        /** An end was recorded without a preceding start. */
        NO_START_MARKER("no_start_marker"),

        /** The recorded boundaries do not describe a forward interval. */
        END_NOT_AFTER_START("end_not_after_start"),

        /** The two boundaries were written by different automation sessions. */
        MIXED_SESSIONS("mixed_sessions"),
    }

    /** A start/end pair recorded inside this capture. */
    class Available(
        val sessionId: String,
        val startedAtEpochMillis: Long,
        val endedAtEpochMillis: Long,
        val startedAtElapsedMillis: Long,
        val endedAtElapsedMillis: Long,
    ) : WorkloadWindow()

    /** No trusted interval exists; analysis must fall back to the full trace. */
    class Unavailable(val reason: UnavailableReason) : WorkloadWindow()

    /**
     * Renders the `workload-window.txt` entry body for this capture.
     *
     * Both clock domains are emitted for an available window: epoch bounds identify the capture,
     * and elapsed-realtime bounds are the ones comparable with Perfetto's boot-clock `ts`. Capture
     * bounds are always emitted so a reader can verify the window belongs to this package without
     * re-reading the raw marker stream.
     */
    fun asEvidenceText(
        sessionStartedAtEpochMillis: Long,
        sessionFinishedAtEpochMillis: Long,
    ): String = buildString {
        appendLine("state=${if (this@WorkloadWindow is Available) "available" else "unavailable"}")
        appendLine("reason=${(this@WorkloadWindow as? Unavailable)?.reason?.token ?: "none"}")
        appendLine("source=$MARKER_STREAM_SOURCE")
        appendLine("sessionStartedEpochMs=$sessionStartedAtEpochMillis")
        appendLine("sessionFinishedEpochMs=$sessionFinishedAtEpochMillis")
        val window = this@WorkloadWindow as? Available ?: return@buildString
        appendLine("automationSessionId=${window.sessionId}")
        appendLine("workloadStartedEpochMs=${window.startedAtEpochMillis}")
        appendLine("workloadEndedEpochMs=${window.endedAtEpochMillis}")
        appendLine("workloadStartedElapsedMs=${window.startedAtElapsedMillis}")
        appendLine("workloadEndedElapsedMs=${window.endedAtElapsedMillis}")
        appendLine("workloadWindowMs=${window.endedAtEpochMillis - window.startedAtEpochMillis}")
    }

    companion object {
        private const val MARKER_STREAM_SOURCE = "diagnostic-automation-status.txt"
        private const val STATE_WORKLOAD_STARTED = "workload_started"
        private const val STATE_WORKLOAD_ENDED = "workload_ended"

        private class Marker(
            val state: String,
            val sessionId: String,
            val epochMillis: Long,
            val elapsedMillis: Long,
        )

        /**
         * Resolves the trusted interval for one capture.
         *
         * A marker belongs to the capture when its emission time falls inside the session
         * bounds. Among those, the last start and the first end at or after it describe the final
         * complete interval, so a driver that retries leaves one unambiguous window instead of
         * merging attempts.
         */
        fun resolve(
            markerStream: String,
            sessionStartedAtEpochMillis: Long,
            sessionFinishedAtEpochMillis: Long,
        ): WorkloadWindow {
            val workloadMarkers = parseMarkers(markerStream).filter {
                it.state == STATE_WORKLOAD_STARTED || it.state == STATE_WORKLOAD_ENDED
            }
            if (workloadMarkers.isEmpty()) {
                return Unavailable(UnavailableReason.NO_MARKER_STREAM)
            }
            val insideCapture = workloadMarkers.filter {
                it.epochMillis in sessionStartedAtEpochMillis..sessionFinishedAtEpochMillis
            }
            if (insideCapture.isEmpty()) {
                return Unavailable(UnavailableReason.OUTSIDE_SESSION)
            }
            val start = insideCapture.lastOrNull { it.state == STATE_WORKLOAD_STARTED }
                ?: return Unavailable(UnavailableReason.NO_START_MARKER)
            val ends = insideCapture.filter { it.state == STATE_WORKLOAD_ENDED }
            if (ends.isEmpty()) {
                return Unavailable(UnavailableReason.NO_END_MARKER)
            }
            // An end that exists but never follows the start is a broken pair, not a missing end.
            val end = ends.firstOrNull { it.epochMillis > start.epochMillis }
                ?: return Unavailable(UnavailableReason.END_NOT_AFTER_START)
            if (start.sessionId.isEmpty() ||
                end.sessionId.isEmpty() ||
                start.sessionId != end.sessionId
            ) {
                return Unavailable(UnavailableReason.MIXED_SESSIONS)
            }
            return Available(
                start.sessionId,
                start.epochMillis,
                end.epochMillis,
                start.elapsedMillis,
                end.elapsedMillis,
            )
        }

        /**
         * Reads the `key=value` blocks written by the automation host and marker receiver. Blocks
         * are separated by a blank line. A record without both clock readings cannot be placed in
         * time or compared with the trace, so it is dropped rather than guessed at.
         */
        private fun parseMarkers(markerStream: String): List<Marker> {
            val markers = ArrayList<Marker>()
            var fields = LinkedHashMap<String, String>()
            for (line in markerStream.lineSequence()) {
                val stripped = line.trim()
                if (stripped.isEmpty()) {
                    addMarker(fields, markers)
                    fields = LinkedHashMap()
                    continue
                }
                val separator = stripped.indexOf('=')
                if (separator <= 0) continue
                fields[stripped.substring(0, separator)] = stripped.substring(separator + 1)
            }
            addMarker(fields, markers)
            return markers
        }

        private fun addMarker(fields: Map<String, String>, markers: MutableList<Marker>) {
            val state = fields["state"].orEmpty()
            if (state.isEmpty()) return
            val epochMillis = fields["emittedEpochMs"]?.toLongOrNull() ?: return
            val elapsedMillis = fields["emittedElapsedMs"]?.toLongOrNull() ?: return
            markers.add(Marker(state, fields["sessionId"].orEmpty(), epochMillis, elapsedMillis))
        }
    }
}
