package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessPerformanceCheckpointTest {
    @Test
    fun checkpointsReportElapsedWindowsAndResourceDeltas() {
        val performance = ProcessPerformance()
        val checkpoint = ProcessPerformanceCheckpoint()
        val route = "font.resources.metrics.apply"
        val counter = "font.metrics.write/486_to_480"
        checkpoint.reset(1_000L, mapOf(counter to 4L))

        performance.recordBodySampleWithOutcome(
            route,
            10_000L,
            1,
            "write_attempt",
            ProcessPerformanceOutcome.APPLIED,
            outcomePath = "changed",
        )
        performance.recordBodySampleWithOutcome(
            route,
            5_000L,
            1,
            "skip_font_off",
            ProcessPerformanceOutcome.SKIPPED,
            reason = "font_off",
        )
        val first = checkpoint.snapshotDeltas(
            performance.snapshot(),
            mapOf(counter to 6L, "viewport.audit/sample" to 9L),
            1_500L,
        )

        assertEquals(1_000L, first["checkpoint/window_start_monotonic_ms"])
        assertEquals(1_500L, first["checkpoint/window_end_monotonic_ms"])
        assertEquals(500L, first["checkpoint/window_duration_ms"])
        assertEquals(1L, first["checkpoint/window_count"])
        assertEquals(1L, first["checkpoint/window_first"])
        assertEquals(2L, first["delta/route/$route/calls"])
        assertEquals(1L, first["delta/route/$route/applied"])
        assertEquals(1L, first["delta/route/$route/skipped"])
        assertEquals(1L, first["delta/route/$route/pathCounts/write_attempt"])
        assertEquals(1L, first["delta/route/$route/pathCounts/changed"])
        assertEquals(1L, first["delta/route/$route/pathCounts/skip_font_off"])
        assertEquals(1L, first["delta/route/$route/skipReasons/font_off"])
        assertEquals(2L, first["delta/counter/$counter"])
        assertTrue(first.keys.none { it.contains("viewport.audit") })

        performance.recordBodySampleWithOutcome(
            route,
            8_000L,
            1,
            "write_attempt",
            ProcessPerformanceOutcome.KEPT,
            outcomePath = "same_value_noop",
        )
        val second = checkpoint.snapshotDeltas(
            performance.snapshot(),
            mapOf(counter to 9L),
            2_000L,
        )

        assertEquals(1_500L, second["checkpoint/window_start_monotonic_ms"])
        assertEquals(500L, second["checkpoint/window_duration_ms"])
        assertEquals(2L, second["checkpoint/window_count"])
        assertEquals(0L, second["checkpoint/window_first"])
        assertEquals(1L, second["delta/route/$route/calls"])
        assertEquals(0L, second["delta/route/$route/applied"])
        assertEquals(1L, second["delta/route/$route/kept"])
        assertEquals(1L, second["delta/route/$route/pathCounts/same_value_noop"])
        assertEquals(3L, second["delta/counter/$counter"])
    }

    @Test
    fun counterDeltasStayBoundedAndMarkTruncation() {
        val checkpoint = ProcessPerformanceCheckpoint()
        checkpoint.reset(100L)
        val counters = (0 until 70).associate { "font.metrics.write/$it" to it.toLong() }

        val result = checkpoint.snapshotDeltas(emptyMap(), counters, 700L)

        assertEquals(64, result.keys.count { it.startsWith("delta/counter/") })
        assertEquals(1L, result["checkpoint/counter_deltas_truncated"])
    }

    @Test
    fun counterBaselineDoesNotEvictAndRecountUnchangedKeys() {
        val checkpoint = ProcessPerformanceCheckpoint()
        checkpoint.reset(100L)
        val initial = linkedMapOf<String, Long>().apply {
            repeat(64) { put("font.metrics.write/$it", 10L) }
        }
        checkpoint.snapshotDeltas(emptyMap(), initial, 200L)

        val reordered = linkedMapOf<String, Long>().apply {
            for (index in 1..64) put("font.metrics.write/$index", 10L)
            put("font.metrics.write/0", 10L)
        }
        val next = checkpoint.snapshotDeltas(emptyMap(), reordered, 300L)

        assertEquals(0L, next["delta/counter/font.metrics.write/0"])
        assertTrue(!next.containsKey("delta/counter/font.metrics.write/64"))
        assertEquals(1L, next["checkpoint/counter_deltas_truncated"])
    }
}
