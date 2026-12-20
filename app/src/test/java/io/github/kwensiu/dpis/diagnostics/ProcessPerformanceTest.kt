package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessPerformanceTest {
    @Test
    fun aggregatesRouteCountsAndLatencyPercentiles() {
        val performance = ProcessPerformance()

        performance.call("paint_fallback")
        performance.applied("paint_fallback")
        performance.skipped("paint_fallback", "known_applied")
        performance.kept("paint_fallback")
        performance.duration("paint_fallback", 1_000L)
        performance.duration("paint_fallback", 20_000L)
        performance.duration("paint_fallback", 10_000L)

        val route = performance.snapshot()["paint_fallback"]!!

        assertEquals(1L, route.calls)
        assertEquals(1L, route.applied)
        assertEquals(1L, route.skipped)
        assertEquals(1L, route.kept)
        assertEquals(3L, route.measuredCalls)
        assertEquals(10L, route.p50Us)
        assertEquals(20L, route.p95Us)
        assertEquals(20L, route.p99Us)
        assertEquals(20L, route.maxUs)
        assertEquals(1L, route.skipReasons["known_applied"])
    }

    @Test
    fun publishCadenceIsBoundedAndResettable() {
        val performance = ProcessPerformance()

        assertTrue(performance.shouldPublish(1_000L))
        assertTrue(!performance.shouldPublish(1_100L))
        assertTrue(performance.shouldPublish(1_500L))

        performance.call("font")
        performance.reset()
        assertTrue(performance.snapshot().isEmpty())
        assertTrue(performance.shouldPublish(2_000L))
    }

    @Test
    fun bodySamplesCoverTheSessionInsteadOfTheFirstEntries() {
        val performance = ProcessPerformance()

        for (call in 1..5) {
            performance.recordBodySample(
                "resources_read_display_metrics_override",
                call * 1_000L,
                2,
                if (call % 2 == 0) "fast_path_reused_metrics" else "slow_path_resolve",
            )
        }

        val route = performance.snapshot()["resources_read_display_metrics_override"]!!
        assertEquals(5L, route.calls)
        assertEquals(2L, route.measuredCalls)
        assertEquals(2, route.sampleStride)
        assertEquals(2L, route.p50Us)
        assertEquals(5L, route.maxUs)
        assertEquals(2L, route.pathCounts["fast_path_reused_metrics"])
        assertEquals(3L, route.pathCounts["slow_path_resolve"])
    }

    @Test
    fun routeOutcomeCountsCloseWithoutDoubleCountingFastEvidence() {
        val performance = ProcessPerformance()

        performance.recordBodySample(
            "resources_read_display_metrics_override",
            1_000L,
            1,
            "fast_path_reused_metrics",
        )
        performance.recordBodySample(
            "resources_read_display_metrics_override",
            1_000L,
            1,
            "slow_path_resolve/first_scope",
        )
        performance.call("resources_read_display_metrics_override")
        performance.skipped(
            "resources_read_display_metrics_override",
            "system_server_owns_relative_viewport",
        )

        val route = performance.snapshot()["resources_read_display_metrics_override"]!!
        val fast = route.pathCounts["fast_path_reused_metrics"] ?: 0L
        val slow = route.pathCounts.filterKeys { it.startsWith("slow_path_resolve/") }.values.sum()
        assertEquals(route.calls, fast + slow + route.skipped)
    }

    @Test
    fun slowPathReasonCategoriesCloseOverTheSlowPathBaseline() {
        ResourcesMetricsReadReuse.clearForTest()
        val performance = ProcessPerformance()
        val firstScope = Any()
        val configScope = Any()
        ResourcesMetricsReadReuse.remember(
            configScope,
            480,
            3.0f.toBits(),
            3.0f.toBits(),
            1080,
            2208,
            1_000L,
            configurationWidthDp = 432,
            configurationHeightDp = 883,
            configurationSmallestWidthDp = 432,
        )
        val configDecision = ResourcesMetricsReadReuse.displayMetricsDecision(
            configScope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_001L,
            configurationWidthDp = 518,
        )
        val generationScope = Any()
        ResourcesMetricsReadReuse.remember(generationScope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_000L)
        ResourcesMetricsReadReuse.bump()
        val ttlScope = Any()
        val generationDecision = ResourcesMetricsReadReuse.displayMetricsDecision(
            generationScope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_001L,
        )
        ResourcesMetricsReadReuse.remember(ttlScope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 2_000L)
        val sourceScope = Any()
        val ttlDecision = ResourcesMetricsReadReuse.displayMetricsDecision(
            ttlScope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208,
            2_000L + ResourcesMetricsReadReuse.REUSE_TTL_NANOS,
        )
        ResourcesMetricsReadReuse.remember(sourceScope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 3_000L)
        val sourceDecision = ResourcesMetricsReadReuse.displayMetricsDecision(
            sourceScope, 320, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 3_001L,
        )
        val decisions = listOf(
            ResourcesMetricsReadReuse.displayMetricsDecision(
                firstScope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_000L,
            ),
            configDecision,
            generationDecision,
            ttlDecision,
            sourceDecision,
        )

        decisions.forEach { decision ->
            performance.recordBodySample(
                "resources_read_display_metrics_override",
                1_000L,
                1,
                ResourcesMetricsReadReuse.slowPathLabel(decision),
            )
        }

        val route = performance.snapshot()["resources_read_display_metrics_override"]!!
        val slowPathCount = route.pathCounts
            .filterKeys { it.startsWith("slow_path_resolve/") }
            .values
            .sum()

        assertEquals(route.calls, slowPathCount)
        assertEquals(1L, route.pathCounts["slow_path_resolve/first_scope"])
        assertEquals(1L, route.pathCounts["slow_path_resolve/generation_changed"])
        assertEquals(1L, route.pathCounts["slow_path_resolve/config_changed"])
        assertEquals(1L, route.pathCounts["slow_path_resolve/ttl_expired"])
        assertEquals(1L, route.pathCounts["slow_path_resolve/source_changed"])
        ResourcesMetricsReadReuse.clearForTest()
    }
}
