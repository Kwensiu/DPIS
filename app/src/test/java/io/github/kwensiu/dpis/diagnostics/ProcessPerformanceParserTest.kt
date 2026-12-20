package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class ProcessPerformanceParserTest {
    @Test
    fun groupsTransportSnapshotsByProcessAndPid() {
        val events = listOf(
            "08-12 23:00:00.000 source=runtime-transport " +
                    "category=performance route=runtime stage=aggregate " +
                    "package=com.example.app message=process=com.example.app,pid=123;" +
                    "route=paint_fallback,calls=20,applied=3,skipped=17,kept=4," +
                    "measuredCalls=3,sampleStride=50,p50Us=4,p95Us=20,p99Us=20,maxUs=30," +
                    "pathCounts=fast_path_reused_metrics:17|slow_path_resolve:3",
            "08-12 23:00:01.000 source=runtime-transport " +
                    "category=performance route=runtime stage=aggregate " +
                    "package=com.example.app message=process=com.google.android.webview,pid=456;" +
                    "route=webview_text_zoom,calls=2,applied=2,skipped=0," +
                    "measuredCalls=2,p50Us=5,p95Us=9,p99Us=9,maxUs=9",
        )

        val result = ProcessPerformanceParser.parse(events)

        assertEquals(2, result.size)
        assertEquals("com.example.app", result[0].process)
        assertEquals("123", result[0].pid)
        assertEquals(20L, result[0].routes["paint_fallback"]!!.calls)
        assertEquals(4L, result[0].routes["paint_fallback"]!!.kept)
        assertEquals(50, result[0].routes["paint_fallback"]!!.sampleStride)
        assertEquals(17L, result[0].routes["paint_fallback"]!!.pathCounts["fast_path_reused_metrics"])
        assertEquals("com.google.android.webview", result[1].process)
        assertEquals("456", result[1].pid)
        assertEquals(2L, result[1].routes["webview_text_zoom"]!!.applied)
    }

    @Test
    fun latestAggregateSnapshotWinsWhenInputArrivesOutOfOrder() {
        val events = listOf(
            "08-13 21:21:52.000 source=runtime-transport category=performance " +
                "route=runtime stage=aggregate package=com.example.app " +
                "message=process=com.example.app,pid=123;" +
                "route=paint_fallback,calls=30,applied=8,skipped=22,measuredCalls=8," +
                "p50Us=5,p95Us=20,p99Us=20,maxUs=30",
            "08-13 21:21:51.000 source=runtime-transport category=performance " +
                "route=runtime stage=aggregate package=com.example.app " +
                "message=process=com.example.app,pid=123;" +
                "route=paint_fallback,calls=20,applied=3,skipped=17,measuredCalls=3," +
                "p50Us=4,p95Us=20,p99Us=20,maxUs=30",
        )

        val result = ProcessPerformanceParser.parse(events)

        assertEquals(30L, result.single().routes["paint_fallback"]!!.calls)
        assertEquals(8L, result.single().routes["paint_fallback"]!!.applied)
    }

    @Test
    fun derivesFallbackCountsFromMutationAppliedLogs() {
        val events = listOf(
            "08-13 21:21:51.920 source=lsposed-log category=runtime route=font " +
                    "stage=mutation_applied level=I package=com.example.app " +
                    "process=com.example.app message=DPIS DPIS_FONT Paint.setTextSize " +
                    "fallback applied: package=com.example.app, hookId=paint_set_text_size",
            "08-13 21:21:54.816 source=lsposed-log category=runtime route=font " +
                    "stage=mutation_applied level=I package=com.example.app " +
                    "process=com.example.app message=DPIS DPIS_FONT TextView span rewrite " +
                    "applied: package=com.example.app, hookId=textview_set_text",
        )

        val result = ProcessPerformanceParser.parseMutationAppliedFallback(events)

        assertEquals(1, result.size)
        assertEquals("com.example.app", result[0].process)
        assertEquals("unknown", result[0].pid)
        assertEquals(1L, result[0].routes["paint_set_text_size"]!!.applied)
        assertEquals(1L, result[0].routes["textview_set_text"]!!.calls)
    }

    @Test
    fun parsesAggregateFromTimelineTsv() {
        val result = ProcessPerformanceParser.parse(
            listOf(
                "11-05 09:56:39.696\truntime-hotpath\tperformance\truntime\truntime\taggregate\tunknown\tcom.example.app\t" +
                    "process=unknown,pid=21185;route=font.resources.observe,calls=5138,measuredCalls=102,p50Us=2,p95Us=9,p99Us=3017,maxUs=7540;" +
                    "counters=font.scheduler.observe/lock_path:2670|font.scheduler.observe/invalid_args:1775",
            ),
        )

        assertEquals(1, result.size)
        assertEquals("unknown", result[0].process)
        assertEquals("21185", result[0].pid)
        assertEquals(5138L, result[0].routes["font.resources.observe"]!!.calls)
        assertEquals(2670L, result[0].counters["font.scheduler.observe/lock_path"])
    }

    @Test
    fun checkpointDeltasDeduplicateMirroredWindowsAndDecodeCounterKeys() {
        fun aggregate(source: String, time: String, start: Int, end: Int, calls: Int) =
            "$time source=$source sessionId=capture-1 correlationId=capture-1 " +
                "category=performance route=runtime stage=aggregate package=com.example.app " +
                "process=com.example.app message=process=unknown,pid=123;" +
                "route=resources_impl.replay,calls=$calls,applied=0,skipped=0,kept=0;" +
                "counters=checkpoint/window_start_monotonic_ms:$start|" +
                "checkpoint/window_end_monotonic_ms:$end|" +
                "delta/counter/font.metrics.write/486_to_480:7|" +
                "delta/counter/resources_impl.replay/incoming%7C420%7C480:3"

        val result = ProcessPerformanceParser.parse(
            listOf(
                aggregate("runtime-transport", "11-05 09:56:39.696", 100, 200, 1),
                aggregate("runtime-hotpath", "11-05 09:56:39.697", 100, 200, 1),
                aggregate("runtime-transport", "11-05 09:56:39.800", 200, 300, 2),
            ),
        ).single()

        assertEquals("com.example.app", result.process)
        assertEquals(2L, result.routes["resources_impl.replay"]!!.calls)
        assertEquals(14L, result.counters["delta/counter/font.metrics.write/486_to_480"])
        assertEquals(6L, result.counters["delta/counter/resources_impl.replay/incoming|420|480"])
    }

    @Test
    fun mirroredCheckpointUsesKnownProcessAndCountsItsDeltaOnce() {
        fun aggregate(source: String, time: String, process: String?) =
            "$time source=$source sessionId=capture-1 correlationId=capture-1 " +
                    "category=performance route=runtime stage=aggregate " +
                    (process?.let { "process=$it " } ?: "") +
                    "package=com.example.app message=process=unknown,pid=123;" +
                    "route=resources_impl.replay,calls=1,applied=1,skipped=0,kept=0;" +
                    "counters=checkpoint/window_start_monotonic_ms:100|" +
                    "checkpoint/window_end_monotonic_ms:200|" +
                    "delta/counter/font.metrics.write/486_to_480:7"

        val result = ProcessPerformanceParser.parse(
            listOf(
                aggregate("runtime-transport", "11-05 09:56:39.696", null),
                aggregate("runtime-hotpath", "11-05 09:56:39.697", "com.example.app"),
            ),
        ).single()

        assertEquals("com.example.app", result.process)
        assertEquals("123", result.pid)
        assertEquals(7L, result.counters["delta/counter/font.metrics.write/486_to_480"])
    }

    @Test
    fun olderCheckpointDoesNotReplaceSnapshotButItsUniqueDeltaIsCounted() {
        fun aggregate(
            time: String,
            start: Int,
            end: Int,
            calls: Int,
            snapshot: Int,
            windowCount: Int,
            delta: Int,
        ) =
            "$time source=runtime-transport sessionId=capture-1 correlationId=capture-1 " +
                    "category=performance route=runtime stage=aggregate " +
                    "process=com.example.app package=com.example.app " +
                    "message=process=unknown,pid=123;" +
                    "route=resources_impl.replay,calls=$calls,applied=0,skipped=0,kept=0;" +
                    "counters=checkpoint/window_start_monotonic_ms:$start|" +
                    "checkpoint/window_end_monotonic_ms:$end|" +
                    "checkpoint/window_count:$windowCount|" +
                    "resources_impl.replay/font_needs_rewrite:$snapshot|" +
                    "delta/counter/font.metrics.write/486_to_480:$delta"

        val result = ProcessPerformanceParser.parse(
            listOf(
                aggregate("11-05 09:56:39.696", 100, 200, 20, 20, 2, 5),
                aggregate("11-05 09:56:39.800", 0, 100, 10, 10, 1, 2),
            ),
        ).single()

        assertEquals(20L, result.routes["resources_impl.replay"]!!.calls)
        assertEquals(20L, result.counters["resources_impl.replay/font_needs_rewrite"])
        assertEquals(200L, result.counters["checkpoint/window_end_monotonic_ms"])
        assertEquals(2L, result.counters["checkpoint/window_count"])
        assertEquals(7L, result.counters["delta/counter/font.metrics.write/486_to_480"])
    }

}
