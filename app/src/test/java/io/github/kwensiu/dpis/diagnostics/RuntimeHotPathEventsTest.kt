package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeHotPathEventsTest {
    @Before
    fun setUp() = resetDiagnosticSession()

    @After
    fun tearDown() = resetDiagnosticSession()

    private fun resetDiagnosticSession() {
        RuntimeEvents.cancel()
        RuntimeTransport.cancel { _ -> ShellResult(0, "") }
        flushDiagnosticDelivery()
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeHotPathEvents.resetForTest()
    }

    private fun flushDiagnosticDelivery() {
        // The transport writer can also emit bridge diagnostics.
        RuntimeTransport.flushForTest()
        RuntimeBridgeEvents.flushForTest()
    }

    private fun captureBridgeLines(): () -> List<String> {
        val lines = ArrayList<String>()
        RuntimeBridgeEvents.setBridgeSink { line -> synchronized(lines) { lines.add(line) } }
        return {
            flushDiagnosticDelivery()
            synchronized(lines) { lines.toList() }
        }
    }

    @Test
    fun doesNotRecordWhenDiagnosticClosed() {
        RuntimeHotPathEvents.begin(
            "com.example.app",
            "text_appearance",
            "view=android.widget.TextView, factor=1.2",
        )

        assertTrue(RuntimeEvents.snapshotForTest().isEmpty())
    }

    @Test
    fun recordsBeginAppliedEndWhenDiagnosticOpen() {
        RuntimeEvents.start("com.example.app", request())

        RuntimeHotPathEvents.begin(
            "com.example.app",
            "text_appearance",
            "view=android.widget.TextView, factor=1.2",
        )
        RuntimeHotPathEvents.applied(
            "com.example.app",
            "text_appearance",
            "view=android.widget.TextView, factor=1.2",
        )
        RuntimeHotPathEvents.end(
            "com.example.app",
            "text_appearance",
            "view=android.widget.TextView, factor=1.2",
        )

        val events = RuntimeEvents.stopSnapshot()
        assertEquals(3, events.size)
        assertTrue(events.any { event -> event.contains("stage=begin") })
        assertTrue(events.any { event -> event.contains("stage=applied") })
        assertTrue(events.any { event -> event.contains("stage=end") })
        assertTrue(events.any { event -> event.contains("durationMs=") })
    }

    @Test
    fun repeatedAppliedEmitsRepeatedWrite() {
        RuntimeEvents.start("com.example.app", request())

        RuntimeHotPathEvents.applied(
            "com.example.app",
            "paint_fallback",
            "paint=android.graphics.Paint, in=10.0, out=12.0",
        )
        RuntimeHotPathEvents.applied(
            "com.example.app",
            "paint_fallback",
            "paint=android.graphics.Paint, in=10.0, out=12.0",
        )

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(events.any { event -> event.contains("stage=repeated_write") })
    }

    @Test
    fun recordsViewportRouteWhenCategoryRouteProvided() {
        RuntimeEvents.start("com.example.app", request())

        RuntimeHotPathEvents.applied(
            "com.example.app",
            "viewport",
            "resources_read_configuration_override",
            "source=ResourcesRead(getConfiguration), widthDp=360->324",
        )

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.any { event ->
                event.contains("route=viewport") &&
                        event.contains("stage=applied") &&
                        event.contains("resources_read_configuration_override")
            },
        )
    }

    @Test
    fun preservesSystemServerPlaneForCallbackEvidence() {
        RuntimeEvents.start("com.example.app", request())

        RuntimeHotPathEvents.event(
            "com.example.app",
            "system_server",
            "system_server_callback",
            "mutation_attempt",
            "entry=config-dispatch, objects=configuration=0x1",
            "system_server",
        )
        RuntimeBridgeEvents.flushForTest()

        val events = RuntimeEvents.snapshotForTest()
        assertTrue(events.any { event -> event.contains("plane=system_server") })
    }

    @Test
    fun aggregatesHotPathCountsAndLatencyPercentiles() {
        RuntimeEvents.start("com.example.app", request())

        RuntimeHotPathEvents.begin(
            "com.example.app",
            "paint_fallback",
            "paint=android.graphics.Paint, in=10.0, out=12.0",
        )
        RuntimeHotPathEvents.applied(
            "com.example.app",
            "paint_fallback",
            "paint=android.graphics.Paint, in=10.0, out=12.0",
        )
        RuntimeHotPathEvents.end(
            "com.example.app",
            "paint_fallback",
            "paint=android.graphics.Paint, in=10.0, out=12.0",
        )
        RuntimeHotPathEvents.skipped(
            "com.example.app",
            "paint_fallback",
            "already applied",
        )
        RuntimeHotPathEvents.kept(
            "com.example.app",
            "paint_fallback",
            "reason=current_target",
        )

        val snapshot = RuntimeEvents.stopPerformanceSnapshot()
        assertEquals(1, snapshot.entries().size)
        val entry = snapshot.entries()[0]
        assertEquals("paint_fallback", entry.route)
        assertEquals(3L, entry.calls)
        assertEquals(1L, entry.applied)
        assertEquals(1L, entry.skipped)
        assertEquals(1L, entry.kept)
        assertEquals(1L, entry.measuredCalls)
        assertTrue(entry.p50Us >= 0L)
        assertTrue(entry.p95Us >= entry.p50Us)
        assertTrue(entry.p99Us >= entry.p95Us)
        assertEquals(java.lang.Long.valueOf(1L), entry.skipReasons["already_applied"])
    }

    @Test
    fun stableMetricsSkipKeepsThePolicyReason() {
        RuntimeEvents.start("com.example.app", request())

        RuntimeHotPathEvents.skipped(
            "com.example.app",
            "viewport",
            "resources_read_display_metrics_override",
            "source=ResourcesRead(getDisplayMetrics), reason=stable_metrics",
        )

        val snapshot = RuntimeEvents.stopPerformanceSnapshot()
        assertEquals(
            java.lang.Long.valueOf(1L),
            snapshot.entries()[0].skipReasons["stable"],
        )
    }

    @Test
    fun bodySampleStaysInTheAggregateAndOutOfTheTimeline() {
        RuntimeEvents.start("com.example.app", request())

        RuntimeHotPathEvents.recordBodySample(
            "com.example.app",
            "resources_read_display_metrics_override",
            2_000L,
        )

        assertTrue(RuntimeEvents.snapshotForTest().isEmpty())
        assertTrue(RuntimeHotPathEvents.performanceSnapshotForTest().isEmpty())
    }

    @Test
    fun bodySampleCountsEveryEntryAndStoresEveryStride() {
        RuntimeTransport.start(
            "com.example.app",
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )

        for (call in 1..RuntimeHotPathEvents.BODY_SAMPLE_STRIDE) {
            RuntimeHotPathEvents.recordBodySample(
                "com.example.app",
                "resources_read_display_metrics_override",
                call * 1_000L,
            )
        }

        val route = RuntimeHotPathEvents
            .performanceSnapshotForTest()["resources_read_display_metrics_override"]
        assertEquals(RuntimeHotPathEvents.BODY_SAMPLE_STRIDE.toLong(), route!!.calls)
        assertEquals(1L, route.measuredCalls)
        assertEquals(RuntimeHotPathEvents.BODY_SAMPLE_STRIDE, route.sampleStride)
        assertEquals(RuntimeHotPathEvents.BODY_SAMPLE_STRIDE.toLong(), route.maxUs)
        assertTrue(RuntimeEvents.snapshotForTest().isEmpty())
    }

    @Test
    fun keepsAreAggregatedWithoutPerCallbackTimelineRecords() {
        RuntimeEvents.start("com.example.app", request())

        RuntimeHotPathEvents.kept(
            "com.example.app",
            "paint_fallback",
            "reason=current_target",
        )

        assertTrue(RuntimeEvents.snapshotForTest().isEmpty())
        val snapshot = RuntimeEvents.stopPerformanceSnapshot()
        assertEquals(1L, snapshot.entries()[0].kept)
    }

    @Test
    fun emitsHotPathAndPerformanceToRegisteredBridgeSink() {
        val bridgeSnapshot = captureBridgeLines()
        RuntimeTransport.start(
            "com.example.app",
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )

        RuntimeHotPathEvents.begin(
            "com.example.app",
            "paint_fallback",
            "paint=android.graphics.Paint, in=10.0, out=12.0",
        )
        RuntimeHotPathEvents.applied(
            "com.example.app",
            "paint_fallback",
            "paint=android.graphics.Paint, in=10.0, out=12.0",
        )
        val bridgeLines = bridgeSnapshot()

        assertTrue(
            bridgeLines.any { line ->
                line.contains("DPIS DPIS_DIAG_HOTPATH") &&
                        line.contains("routeName=paint_fallback") &&
                        line.contains("sessionId=") &&
                        line.contains("correlationId=") &&
                        line.contains("plane=app-process")
            },
        )
        assertTrue(
            bridgeLines.any { line ->
                line.contains("DPIS DPIS_DIAG_PERF") &&
                        line.contains("route=paint_fallback")
            },
        )
    }

    @Test
    fun retainsAppliedDisplayMetricsUntilBridgeCanDeliver() {
        RuntimeHotPathEvents.applied(
            "app.getmoshi.android",
            "viewport",
            "display_metrics_override",
            "source=getRealMetrics, widthPx=1080->1080, heightPx=2376->2376, densityDpi=480->369",
        )

        val bridgeSnapshot = captureBridgeLines()
        val beforeCapture = bridgeSnapshot()
        assertTrue("Unexpected bridge delivery before capture: $beforeCapture", beforeCapture.isEmpty())
        assertEquals(
            1L,
            RuntimeHotPathEvents.performanceSnapshotForTest()["display_metrics_override"]!!.applied,
        )

        RuntimeTransport.start(
            "app.getmoshi.android",
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
        RuntimeBridgeEvents.emitSessionDiscovery(
            "app.getmoshi.android",
            "app.getmoshi.android",
        )

        val appliedLines = bridgeSnapshot().filter { line ->
            line.contains("routeName=display_metrics_override") &&
                    line.contains("stage=applied") &&
                    line.contains("densityDpi=480->369") &&
                    line.contains("delivery=retained-until-bridge")
        }
        assertEquals(1, appliedLines.size)
        assertEquals(
            1L,
            RuntimeHotPathEvents.performanceSnapshotForTest()["display_metrics_override"]!!.applied,
        )
    }

    @Test
    fun remoteAdvertisementRoutesHotPathAndPerformanceWithoutEventFile() {
        val enqueueCountBefore = RuntimeTransport.writeStats().enqueueCount
        val sessionId = "12345678-1234-1234-1234-123456789abc"
        RuntimeTransport.installRemoteAdvertisementForTest(
            readPropertySessionId = { sessionId },
        )
        val bridgeSnapshot = captureBridgeLines()

        RuntimeHotPathEvents.probe(
            "com.example.app",
            "viewport",
            "viewport_consistency",
            "bounds=1080x1920",
        )
        RuntimeBridgeEvents.emitPerformance("routes=probe:1")

        val delivered = bridgeSnapshot()
        assertTrue(delivered.any {
            it.contains("DPIS_DIAG_HOTPATH") && it.contains("sessionId=$sessionId") &&
                    it.contains("routeName=viewport_consistency")
        })
        assertTrue(delivered.any {
            it.contains("DPIS_DIAG_PERF") && it.contains("sessionId=$sessionId")
        })
        assertEquals(sessionId, RuntimeTransport.activeCorrelationId())
        assertEquals(enqueueCountBefore, RuntimeTransport.writeStats().enqueueCount)
    }

    @Test
    fun withdrawingRemoteAdvertisementStopsHotPathAndPerformanceDelivery() {
        val sessionId = "12345678-1234-1234-1234-123456789abc"
        var advertised = true
        var nowNanos = 1_000_000_000L
        RuntimeTransport.installRemoteAdvertisementForTest(
            readPropertySessionId = { if (advertised) sessionId else "" },
            nowNanos = { nowNanos },
        )
        val bridgeSnapshot = captureBridgeLines()
        RuntimeHotPathEvents.probe(
            "com.example.app",
            "viewport",
            "viewport_consistency",
            "bounds=1080x1920",
        )
        RuntimeBridgeEvents.emitPerformance("routes=probe:1")
        val delivered = bridgeSnapshot()
        assertTrue(delivered.any { it.contains("DPIS_DIAG_HOTPATH") })
        assertTrue(delivered.any { it.contains("DPIS_DIAG_PERF") })

        advertised = false
        nowNanos += 1_000_000_000L
        RuntimeHotPathEvents.probe(
            "com.example.app",
            "viewport",
            "viewport_consistency",
            "bounds=1080x1920",
        )
        RuntimeBridgeEvents.emitPerformance("routes=probe:2")
        val afterWithdrawal = bridgeSnapshot()
        assertEquals(delivered.size, afterWithdrawal.size)
        assertFalse(afterWithdrawal.any { it.contains("routes=probe:2") })
    }

    @Test
    fun bridgeFlushReturnsWhenInterrupted() {
        Thread.currentThread().interrupt()

        RuntimeBridgeEvents.flushForTest()

        assertTrue(Thread.interrupted())
    }

    @Test
    fun doesNotEmitDiagnosticFallbackLogWhenCaptureInactive() {
        RuntimeHotPathEvents.begin(
            "com.example.app",
            "text_appearance",
            "view=android.widget.TextView, factor=1.2",
        )

        assertFalse(RuntimeTransport.isCaptureActive)
    }

    @Test
    fun countRouteOnceCountsEveryOccurrenceButLogsOnlyTheFirstPerKey() {
        RuntimeTransport.start(
            "com.example.app",
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )

        repeat(5) {
            RuntimeHotPathEvents.countRouteOnce(
                "font.metrics.write",
                "480->486",
                "com.example.app|abc123|from=486/3.0375/3.0375,to=480/3.0/4.17",
                "package=com.example.app, scope=abc123, from=486/3.0375/3.0375,to=480/3.0/4.17",
            )
        }
        RuntimeHotPathEvents.countRouteOnce(
            "font.metrics.write",
            "480->486",
            "com.example.app|abc123|from=480/3.0/4.17,to=480/3.0/4.17",
            "package=com.example.app, scope=abc123, from=480/3.0/4.17,to=480/3.0/4.17",
        )

        assertEquals(
            6L,
            RuntimeHotPathEvents.counterSnapshot()["font.metrics.write/480->486"],
        )
    }

    @Test
    fun countRouteOnceStaysInvisibleWhenCaptureIsInactive() {
        RuntimeHotPathEvents.countRouteOnce(
            "font.metrics.write",
            "480->486",
            "com.example.app|abc123|from=486/3.0375/3.0375,to=480/3.0/4.17",
            "package=com.example.app, scope=abc123",
        )

        assertTrue(RuntimeHotPathEvents.counterSnapshot().isEmpty())
    }

    @Test
    fun countRouteOnceRelogsTheSameKeyAfterResetForTest() {
        RuntimeTransport.start(
            "com.example.app",
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
        RuntimeHotPathEvents.countRouteOnce(
            "font.metrics.write",
            "480->486",
            "key-a",
            "package=com.example.app",
        )

        RuntimeHotPathEvents.resetForHotReload()
        RuntimeHotPathEvents.countRouteOnce(
            "font.metrics.write",
            "480->486",
            "key-a",
            "package=com.example.app",
        )

        assertEquals(1L, RuntimeHotPathEvents.counterSnapshot()["font.metrics.write/480->486"])
    }

    @Test
    fun firstRouteCounterDeltaStartsBeforeItsFirstIncrement() {
        val bridgeSnapshot = captureBridgeLines()
        RuntimeTransport.start(
            "com.example.app",
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )

        RuntimeHotPathEvents.countRoute("resources_impl.replay", "incoming|420|480")
        RuntimeHotPathEvents.recordBodySample(
            "com.example.app",
            "resources_impl.replay",
            1_000L,
            "rewrite_required",
        )

        val aggregate = bridgeSnapshot().single { it.contains("DPIS_DIAG_PERF") }
        assertTrue(aggregate.contains("resources_impl.replay/incoming%7C420%7C480:1"))
        assertTrue(
            aggregate.contains("delta/counter/resources_impl.replay/incoming%7C420%7C480:1"),
        )
        assertTrue(aggregate.contains("delta/route/resources_impl.replay/calls:1"))
    }

    @Test
    fun bodyOutcomeSamplesAggregateChangeNoOpAndSkipWithoutTimelineRecords() {
        val bridgeSnapshot = captureBridgeLines()
        RuntimeTransport.start(
            "com.example.app",
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )

        RuntimeHotPathEvents.recordBodySampleWithOutcome(
            "com.example.app",
            "font.resources.metrics.apply",
            10_000L,
            "write_attempt",
            ProcessPerformanceOutcome.APPLIED,
            outcomePath = "changed",
        )
        RuntimeHotPathEvents.recordBodySampleWithOutcome(
            "com.example.app",
            "font.resources.metrics.apply",
            8_000L,
            "write_attempt",
            ProcessPerformanceOutcome.KEPT,
            outcomePath = "same_value_noop",
        )
        RuntimeHotPathEvents.recordBodySampleWithOutcome(
            "com.example.app",
            "font.resources.metrics.apply",
            5_000L,
            "skip_font_off",
            ProcessPerformanceOutcome.SKIPPED,
            reason = "font_off",
        )

        val route = RuntimeHotPathEvents.performanceSnapshotForTest()["font.resources.metrics.apply"]!!
        assertEquals(3L, route.calls)
        assertEquals(1L, route.applied)
        assertEquals(1L, route.kept)
        assertEquals(1L, route.skipped)
        assertEquals(1L, route.skipReasons["font_off"])
        assertEquals(2L, route.pathCounts["write_attempt"])
        assertEquals(1L, route.pathCounts["changed"])
        assertEquals(1L, route.pathCounts["same_value_noop"])
        assertEquals(1L, route.pathCounts["skip_font_off"])
        assertTrue(RuntimeEvents.snapshotForTest().isEmpty())
        assertTrue(bridgeSnapshot().any { it.contains("p50Us=unknown") && it.contains("measuredCalls=0") })
    }

    private fun request(): Coordinator.Request {
        return Coordinator.Request(
            "com.example.app",
            "Example",
            "1.2.3",
            true,
            true,
            true,
            false,
            ViewportTargetSpec.off(),
            ViewportApplyMode.OFF,
            120,
            FontApplyMode.FIELD_REWRITE,
            null,
            null,
            null,
        )
    }
}
