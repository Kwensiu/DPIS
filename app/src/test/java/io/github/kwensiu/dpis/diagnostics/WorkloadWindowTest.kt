package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkloadWindowTest {
    @Test
    fun acceptsTheSingleStartAndEndPairInsideTheCapture() {
        val window = WorkloadWindow.resolve(
            markerStream(
                marker("recording", CAPTURE_START + 100L),
                marker("workload_started", CAPTURE_START + 2_000L),
                marker("workload_ended", CAPTURE_START + 12_000L),
            ),
            CAPTURE_START,
            CAPTURE_END,
        )

        val available = window as WorkloadWindow.Available
        assertEquals(SESSION_ID, available.sessionId)
        assertEquals(CAPTURE_START + 2_000L, available.startedAtEpochMillis)
        assertEquals(CAPTURE_START + 12_000L, available.endedAtEpochMillis)
    }

    @Test
    fun reportsNoMarkerStreamWhenTheAutomationHostNeverWroteOne() {
        val window = WorkloadWindow.resolve("", CAPTURE_START, CAPTURE_END)

        assertEquals(
            WorkloadWindow.UnavailableReason.NO_MARKER_STREAM,
            (window as WorkloadWindow.Unavailable).reason,
        )
    }

    /**
     * The r356 capture recorded `workload_started` immediately followed by `stop_requested` and
     * never recorded an end. That aborted attempt must not be exported as a real window.
     */
    @Test
    fun rejectsAStartedWorkloadWithoutAnEnd() {
        val window = WorkloadWindow.resolve(
            markerStream(
                marker("workload_started", CAPTURE_START + 2_000L),
                marker("stop_requested", CAPTURE_START + 2_006L),
                marker("stop_accepted", CAPTURE_START + 2_015L),
            ),
            CAPTURE_START,
            CAPTURE_END,
        )

        assertEquals(
            WorkloadWindow.UnavailableReason.NO_END_MARKER,
            (window as WorkloadWindow.Unavailable).reason,
        )
    }

    @Test
    fun rejectsAWindowLeftBehindByAnEarlierCapture() {
        val previousCaptureStart = CAPTURE_START - 3_600_000L
        val window = WorkloadWindow.resolve(
            markerStream(
                marker("workload_started", previousCaptureStart + 2_000L),
                marker("workload_ended", previousCaptureStart + 12_000L),
                marker("recording", CAPTURE_START + 100L),
            ),
            CAPTURE_START,
            CAPTURE_END,
        )

        assertEquals(
            WorkloadWindow.UnavailableReason.OUTSIDE_SESSION,
            (window as WorkloadWindow.Unavailable).reason,
        )
    }

    @Test
    fun rejectsAnEndThatPrecedesItsStart() {
        val window = WorkloadWindow.resolve(
            markerStream(
                marker("workload_ended", CAPTURE_START + 2_000L),
                marker("workload_started", CAPTURE_START + 12_000L),
            ),
            CAPTURE_START,
            CAPTURE_END,
        )

        assertEquals(
            WorkloadWindow.UnavailableReason.END_NOT_AFTER_START,
            (window as WorkloadWindow.Unavailable).reason,
        )
    }

    @Test
    fun rejectsAnEndWithoutAStart() {
        val window = WorkloadWindow.resolve(
            markerStream(marker("workload_ended", CAPTURE_START + 2_000L)),
            CAPTURE_START,
            CAPTURE_END,
        )

        assertEquals(
            WorkloadWindow.UnavailableReason.NO_START_MARKER,
            (window as WorkloadWindow.Unavailable).reason,
        )
    }

    @Test
    fun rejectsBoundariesWrittenByDifferentAutomationSessions() {
        val window = WorkloadWindow.resolve(
            markerStream(
                marker("workload_started", CAPTURE_START + 2_000L, sessionId = "session-a"),
                marker("workload_ended", CAPTURE_START + 12_000L, sessionId = "session-b"),
            ),
            CAPTURE_START,
            CAPTURE_END,
        )

        assertEquals(
            WorkloadWindow.UnavailableReason.MIXED_SESSIONS,
            (window as WorkloadWindow.Unavailable).reason,
        )
    }

    /** A driver retry inside one capture must not merge both attempts into one long window. */
    @Test
    fun keepsTheLastCompleteAttemptWhenTheDriverRetries() {
        val window = WorkloadWindow.resolve(
            markerStream(
                marker("workload_started", CAPTURE_START + 1_000L),
                marker("workload_ended", CAPTURE_START + 2_000L),
                marker("workload_started", CAPTURE_START + 5_000L),
                marker("workload_ended", CAPTURE_START + 9_000L),
            ),
            CAPTURE_START,
            CAPTURE_END,
        )

        val available = window as WorkloadWindow.Available
        assertEquals(CAPTURE_START + 5_000L, available.startedAtEpochMillis)
        assertEquals(CAPTURE_START + 9_000L, available.endedAtEpochMillis)
    }

    @Test
    fun evidenceTextNamesTheStateAndReasonForAnalysisTools() {
        val unavailable = WorkloadWindow.Unavailable(WorkloadWindow.UnavailableReason.NO_MARKER_STREAM)
            .asEvidenceText(CAPTURE_START, CAPTURE_END)
        val available = WorkloadWindow.Available(
            SESSION_ID,
            CAPTURE_START + 2_000L,
            CAPTURE_START + 12_000L,
            CAPTURE_START + 1_000L,
            CAPTURE_START + 11_000L,
        ).asEvidenceText(CAPTURE_START, CAPTURE_END)

        assertTrue(unavailable.contains("state=unavailable"))
        assertTrue(unavailable.contains("reason=no_marker_stream"))
        assertTrue(unavailable.contains("sessionStartedEpochMs=$CAPTURE_START"))
        assertTrue(available.contains("state=available"))
        assertTrue(available.contains("reason=none"))
        assertTrue(available.contains("workloadWindowMs=10000"))
        assertTrue(available.contains("workloadStartedElapsedMs=${CAPTURE_START + 1_000L}"))
    }

    private fun marker(
        state: String,
        epochMillis: Long,
        sessionId: String = SESSION_ID,
    ): String = buildString {
        appendLine("state=$state")
        appendLine("sessionId=$sessionId")
        appendLine("emittedElapsedMs=${epochMillis - BOOT_EPOCH_OFFSET_MS}")
        appendLine("emittedEpochMs=$epochMillis")
        appendLine("experimentLabel=workload-window-test")
    }

    private fun markerStream(vararg blocks: String): String = blocks.joinToString("\n")

    private companion object {
        const val SESSION_ID = "857cc4d5-4a77-41d8-9515-30f69e7f8141"
        const val CAPTURE_START = 1_794_201_400_000L
        const val CAPTURE_END = CAPTURE_START + 30_000L
        const val BOOT_EPOCH_OFFSET_MS = 1_782_059_000_000L
    }
}
