package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportBuilderEvidenceTest {
    private val uiSnapshot = PerformanceSnapshot.Collector().apply {
        call("font.ui_snapshot")
        applied("font.ui_snapshot")
        duration("font.ui_snapshot", 27_000L)
    }.snapshot()

    @Test
    fun performanceSummaryPrefersTargetProcessAggregate() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(
                listOf(
                    "11-15 06:13:20.100 source=runtime-transport category=performance " +
                            "route=runtime stage=aggregate package=com.example.app " +
                            "message=process=com.example.app,pid=123;route=paint_fallback,calls=20,applied=3,skipped=17,measuredCalls=3,p50Us=4,p95Us=20,p99Us=20,maxUs=30",
                ),
            ),
        )

        assertTrue(text.contains("source: target-process-lsposed-aggregate"))
        assertTrue(text.contains("route: paint_fallback,calls=20"))
        assertFalse(text.contains("source: ui-process-fallback"))
    }

    @Test
    fun performanceExportsPreferTargetMutationLogsOverUiSnapshot() {
        val mutation = "11-15 06:13:20.100 source=lsposed-log category=runtime route=font " +
            "stage=mutation_applied level=I package=com.example.app process=com.example.app " +
            "message=DPIS DPIS_FONT Paint.setTextSize fallback applied: package=com.example.app, hookId=paint_set_text_size"
        val files = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(
                ExportBuilderFixtures.result(listOf(mutation), performanceSnapshot = uiSnapshot),
            ),
        )
        val text = files.getValue("diagnostic.txt")
        val effects = files.getValue("module-effects.tsv")

        assertTrue(text.contains("source: target-process-log-fallback"))
        assertTrue(text.contains("route: paint_set_text_size,calls=1,applied=1"))
        assertTrue(text.contains("p95Us=unknown"))
        assertFalse(text.contains("source: ui-process-fallback"))
        val row = effects.lineSequence().single { it.startsWith("target-process-log-fallback\t") }
            .split('\t')
        assertEquals(listOf("paint_set_text_size", "1", "1"), row.subList(4, 7))
        assertEquals("unknown", row[11])
        assertFalse(effects.contains("ui-process-fallback"))
    }

    @Test
    fun performanceExportsUseUiSnapshotWhenTargetEvidenceIsUnavailable() {
        val files = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(
                ExportBuilderFixtures.result(emptyList(), performanceSnapshot = uiSnapshot),
            ),
        )
        val text = files.getValue("diagnostic.txt")
        val effects = files.getValue("module-effects.tsv")

        assertTrue(text.contains("source: ui-process-fallback\nentries: 1\nroute: font.ui_snapshot\n"))
        assertTrue(text.contains("p95Us: 27"))
        val row = effects.lineSequence().single { it.startsWith("ui-process-fallback\t") }.split('\t')
        assertEquals("dpis-ui", row[1])
        assertEquals(listOf("font.ui_snapshot", "1", "1"), row.subList(4, 7))
        assertEquals("27", row[11])
        assertEquals("ui_process_snapshot", row[17])
    }

    @Test
    fun timelineOrdersEventsAndKeepsSlowMutationBreakdown() {
        val entries = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(
                ExportBuilderFixtures.result(
                    listOf(
                        "11-15 06:13:20.300 source=runtime-hotpath category=runtime route=font stage=end routeName=paint_text_size package=com.example.app process=com.example.app message=durationMs=2",
                        "11-15 06:13:20.100 source=runtime-hotpath category=runtime route=font stage=begin routeName=paint_text_size package=com.example.app process=com.example.app message=view=TextView",
                        "11-15 06:13:20.200 source=runtime-hotpath category=font route=textview_sp_rewrite stage=slow_mutation_breakdown package=com.example.app process=com.example.app message=frameworkUs=5200,bookkeepingUs=40,totalUs=5240",
                    ),
                ),
            ),
        )
        val timeline = entries.getValue("timeline.tsv")

        assertTrue(timeline.indexOf("06:13:20.100") < timeline.indexOf("06:13:20.300"))
        assertTrue(timeline.contains("slow_mutation_breakdown"))
        assertTrue(timeline.contains("frameworkUs=5200"))
    }

    @Test
    fun flutterSupplementTimelineIdentitySurvivesTsvExport() {
        val raw = "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                "(com.example.app)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                "DPIS DPIS_DIAG_PLAN sessionId=capture-63 correlationId=capture-63 " +
                "entry=flutter-supplement-attempt plane=app-process " +
                "source=target-process-flutter-supplement category=hook_plan " +
                "route=flutter_package_ready_supplement stage=supplement/invocation-began " +
                "process=com.example.app package=com.example.app attemptId=supplement-attempt " +
                "ownerUserId=10 installSource=hot-reload-replay"
        val timeline = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder(rawLog = raw).buildZip(
                ExportBuilderFixtures.result(emptyList()),
            ),
        ).getValue("timeline.tsv")

        listOf(
            "target-process-flutter-supplement",
            "flutter_package_ready_supplement",
            "supplement/invocation-began",
            "com.example.app",
            "supplement-attempt",
            "10",
            "hot-reload-replay",
            "capture-63",
        ).forEach { assertTrue("missing $it in $timeline", timeline.contains(it)) }
    }

    @Test
    fun typefaceSupplementAttemptIdentitySurvivesTsvExport() {
        val raw = "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                "(com.example.app)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                "DPIS DPIS_DIAG_PLAN sessionId=capture-64 correlationId=capture-64 " +
                "entry=typeface-supplement-attempt plane=app-process " +
                "source=target-process-typeface-supplement category=hook_plan " +
                "route=typeface_package_ready_supplement stage=supplement/invocation-began " +
                "process=com.example.app package=com.example.app attemptId=typeface-attempt " +
                "ownerUserId=10 installSource=hot-reload-replay"
        val timeline = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder(rawLog = raw).buildZip(
                ExportBuilderFixtures.result(emptyList()),
            ),
        ).getValue("timeline.tsv")

        listOf(
            "target-process-typeface-supplement",
            "typeface_package_ready_supplement",
            "supplement/invocation-began",
            "com.example.app",
            "typeface-attempt",
            "10",
            "hot-reload-replay",
            "capture-64",
        ).forEach { assertTrue("missing $it in $timeline", timeline.contains(it)) }
    }

    @Test
    fun moduleEffectsUseObservedTargetAggregate() {
        val entries = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(
                ExportBuilderFixtures.result(
                    listOf(
                        "11-15 06:13:20.100 source=runtime-transport category=performance route=runtime stage=aggregate package=com.example.app message=process=com.example.app,pid=123;route=paint_fallback,calls=20,applied=3,skipped=17,measuredCalls=3,p50Us=4,p95Us=20,p99Us=20,maxUs=30",
                    ),
                ),
            ),
        )
        assertTrue(entries.getValue("module-effects.tsv").contains("paint_fallback"))
    }

    @Test
    fun reportSeparatesRequestedAutoModeFromConfigExpectedSystemMode() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(emptyList()),
        )

        assertTrue(text.contains("viewport: widthDp=411, mode=auto"))
        assertTrue(text.contains("configExpectedViewportMode: system"))
    }

    @Test
    fun reportLabelsResolvedDiagnosticHookPlanAsConfigExpected() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(
                emptyList(),
                hookPlanDiagnostics = Coordinator.Host.HookPlanDiagnostics(
                    viewportHandlingEnabled = true,
                    fontHandlingEnabled = false,
                    resourcesImplRouteEnabled = true,
                    resourcesReadRouteEnabled = false,
                    resolvedViewportMode = "compat",
                ),
            ),
        )

        assertTrue(text.contains("viewport: widthDp=411, mode=auto"))
        assertTrue(text.contains("configExpectedViewportMode: compat"))
        assertTrue(text.contains("hookPlanBasis: config-derived/expected"))
        assertTrue(text.contains("configExpectedResourcesReadRouteEnabled: false"))
    }

    @Test
    fun timelineIdentifiesTargetProcessViewportIntentSeparatelyFromConfigExpectedPlan() {
        val raw = "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                "(com.example.app:worker)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                "DPIS DPIS_DIAG_PLAN sessionId=s correlationId=s entry=selected-viewport-install-intent " +
                "plane=app-process source=target-process-plan category=viewport_install_intent " +
                "route=viewport_install_intent stage=selected/pre-install routeName=viewport_install_intent " +
                "package=com.example.app process=com.example.app:worker " +
                "message=ownerUserId=10,installSource=legacy-handle-load-package," +
                "requestedViewportMode=auto,resolvedViewportMode=system,viewportEnabled=true"
        val result = ExportBuilderFixtures.result(
            emptyList(),
            hookPlanDiagnostics = Coordinator.Host.HookPlanDiagnostics(
                viewportHandlingEnabled = false,
                fontHandlingEnabled = false,
                resourcesImplRouteEnabled = false,
                resourcesReadRouteEnabled = false,
                resolvedViewportMode = "compat",
            ),
        )
        val builder = ExportBuilderFixtures.builder(rawLog = raw)
        val report = builder.buildDiagnosticText(result)
        val timeline = ExportBuilderFixtures.unzip(builder.buildZip(result)).getValue("timeline.tsv")

        assertTrue(report.contains("hookPlanBasis: config-derived/expected"))
        assertTrue(report.contains("configExpectedViewportMode: compat"))
        assertTrue(timeline.contains("target-process-plan"))
        assertTrue(timeline.contains("selected/pre-install"))
        assertTrue(timeline.contains("com.example.app:worker"))
        assertTrue(timeline.contains("ownerUserId=10"))
        assertTrue(timeline.contains("resolvedViewportMode=system"))
    }

    @Test
    fun structuredTimelineKeepsAttemptReceiptsAndIndependentEffectCorrelation() {
        val selectedPlan =
            "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                    "(com.example.app:worker)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                    "DPIS DPIS_DIAG_PLAN sessionId=s correlationId=s entry=selected-viewport-install-intent " +
                    "plane=app-process source=target-process-plan category=viewport_install_intent " +
                    "route=viewport_install_intent stage=selected/pre-install package=com.example.app " +
                    "process=com.example.app:worker attemptId=attempt-export-59 ownerUserId=10 " +
                    "installSource=modern-package-ready message=requestedViewportMode=auto"
        val registrationReceipt =
            "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                    "(com.example.app:worker)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                    "DPIS DPIS_DIAG_PLAN sessionId=s correlationId=s entry=hook-registration-receipt " +
                    "plane=app-process source=target-process-plan category=hook_registration " +
                    "route=viewport_install_intent stage=registration/receipt package=com.example.app " +
                    "process=com.example.app:worker attemptId=attempt-export-59 ownerUserId=10 " +
                    "installSource=modern-package-ready registrationFlavor=modern " +
                    "registrationOutcome=handle_returned hookId=dpis.test.registration " +
                    "executable=public+int+java.lang.String.length%28%29"
        val routeEffect =
            "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                    "(com.example.app:worker)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                    "DPIS DPIS_DIAG_HOTPATH sessionId=s correlationId=s entry=paint_text_size " +
                    "plane=app-process route=font stage=mutation_applied " +
                    "routeName=paint_text_size package=com.example.app detail=applied=true"
        val builder = ExportBuilderFixtures.builder(
            rawLog = "$selectedPlan\n$registrationReceipt\n$routeEffect",
        )
        val timeline = ExportBuilderFixtures.unzip(
            builder.buildZip(ExportBuilderFixtures.result(emptyList())),
        ).getValue("timeline.tsv")
        val columns = timeline.lineSequence().first().split('\t')
        val rows = timeline.lineSequence().drop(1).filter { it.isNotBlank() }.toList()
        val receipt = rows.single { it.contains("\tregistration/receipt\t") }.split('\t')
        val effect = rows.single { it.contains("\tmutation_applied\t") }.split('\t')

        assertTrue(columns.contains("attemptId"))
        assertTrue(columns.contains("registrationOutcome"))
        assertTrue(columns.contains("sessionId"))
        assertTrue(columns.contains("correlationId"))
        assertTrue(columns.contains("plane"))
        assertTrue(receipt[columns.indexOf("attemptId")] == "attempt-export-59")
        assertTrue(receipt[columns.indexOf("registrationOutcome")] == "handle_returned")
        assertTrue(receipt[columns.indexOf("hookId")] == "dpis.test.registration")
        assertTrue(receipt[columns.indexOf("executable")] == "public int java.lang.String.length()")
        assertTrue(receipt[columns.indexOf("sessionId")] == "s")
        assertTrue(receipt[columns.indexOf("correlationId")] == "s")
        assertTrue(effect[columns.indexOf("attemptId")].isEmpty())
        assertTrue(effect[columns.indexOf("sessionId")] == "s")
        assertTrue(effect[columns.indexOf("correlationId")] == "s")
        assertTrue(effect[columns.indexOf("plane")] == "app-process")
    }



    @Test
    fun emptyRuntimeAnalysisKeepsRawEvidenceNote() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(emptyList()),
        )

        assertTrue(text.contains("[runtime-summary]"))
        assertTrue(text.contains("timelineEvents: 0"))
        assertTrue(text.contains("runtimeEvents: 0"))
        assertTrue(text.contains("[runtime-anomalies]\nnone observed"))
        assertTrue(
            ExportBuilderFixtures.section(text, "[runtime-timeline]", "[raw-log]")
                .contains("no runtime events captured; see lsposed-log.txt for raw evidence"),
        )
    }

    @Test
    fun runtimeSummarySeparatesSessionEventsFromTimelineTsvRows() {
        val result = ExportBuilderFixtures.result(
            listOf(
                "11-15 06:13:20.100 source=runtime-hotpath category=runtime route=font stage=callback_entered process=com.example.app package=com.example.app message=callback",
                "11-15 06:13:20.200 session requested",
                "11-15 06:13:20.300 source=runtime-hotpath category=runtime route=font stage=applied process=com.example.app package=com.example.app message=applied",
            ),
        )
        val files = ExportBuilderFixtures.unzip(ExportBuilderFixtures.builder().buildZip(result))
        val diagnostic = files.getValue("diagnostic.txt")
        val timeline = files.getValue("timeline.tsv")

        assertTrue(diagnostic.contains("timelineEvents: 3"))
        assertTrue(diagnostic.contains("timelineTsvDataRows: 2"))
        assertTrue(diagnostic.contains("timelineEventScope: full captured session event list"))
        assertEquals(2, timeline.lineSequence().drop(1).count { it.isNotBlank() })
    }

    @Test
    fun performanceSummaryKeepsRouteAndCounterScopesSeparate() {
        val events = listOf(
            "11-15 18:08:13.714 source=runtime-transport category=performance route=runtime stage=aggregate package=com.example.app message=process=main,pid=123;route=resources_impl.stored_metrics.deferred,calls=16842,applied=0,skipped=0,kept=0,measuredCalls=0,sampleStride=50,p50Us=0,p95Us=0,p99Us=0,maxUs=0,pathCounts=changed:16842;counters=font.metrics.write/486_to_480:16712|delta/counter/font.metrics.write/486_to_480:12",
            "11-15 18:08:13.700 source=runtime-hotpath category=runtime route=system_server stage=mutation_applied plane=system_server process=system_server package=com.example.app message=fields=viewport|font_scale",
            "11-15 18:08:13.710 source=runtime-hotpath category=runtime route=system_server stage=configuration_observed plane=system_server process=system_server package=com.example.app message=before=fontScale:1.0,widthDp:411,heightDp:891,densityDpi:420;after=fontScale:1.3,widthDp:411,heightDp:891,densityDpi:420",
        )
        val result = ExportBuilderFixtures.result(events)
        val builder = ExportBuilderFixtures.builder()
        val text = builder.buildDiagnosticText(result)
        val effects = ExportBuilderFixtures.unzip(builder.buildZip(result)).getValue("module-effects.tsv")
        val rows = effects.lineSequence().drop(1).map { it.split('\t') }.toList()
        val header = effects.lineSequence().first().split('\t')
        fun field(row: List<String>, name: String): String = row[header.indexOf(name)]

        assertTrue(text.contains("route: resources_impl.stored_metrics.deferred,calls=16842"))
        assertTrue(text.contains("pathCounts=changed:16842"))
        assertTrue(text.contains("counter: font.metrics.write/486_to_480=16712"))
        assertTrue(text.contains("target-process counters have no Perfetto deadline gate"))
        assertTrue(text.contains("countSemantics: route pathCounts and checkpoint counters are distinct populations and need not match"))
        assertTrue(text.contains("counterIdentity: font.metrics.write/<from>_to_<to> records originalDensityDpi to targetDensityDpi from FontMetricsRead; no metrics field is identified"))
        assertTrue(text.contains("routeCounterGapAttribution: unknown; no event correlation joins transition counters to route pathCounts"))
        assertTrue(text.contains("mutationFieldScope: field labels describe mutation domains; measured before/after Configuration values identify changed fields"))
        assertTrue(text.contains("fields=viewport|font_scale"))
        assertTrue(text.contains("before=fontScale:1.0,widthDp:411,heightDp:891,densityDpi:420;after=fontScale:1.3,widthDp:411,heightDp:891,densityDpi:420"))

        val route = rows.first {
            field(it, "route") == "resources_impl.stored_metrics.deferred" &&
                    field(it, "evidenceType") == "route_aggregate"
        }
        val counter = rows.first {
            field(it, "counter") == "font.metrics.write/486_to_480" &&
                    field(it, "evidenceType") == "counter_snapshot"
        }
        val checkpointCounter = rows.first {
            field(it, "counter") == "font.metrics.write/486_to_480" &&
                    field(it, "evidenceType") == "checkpoint_counter_delta"
        }
        assertEquals("16842", field(route, "calls"))
        assertEquals("changed:16842", field(route, "pathCounts"))
        assertTrue(field(route, "scope").contains("session-lifetime aggregate"))
        assertEquals("16712", field(counter, "counterValue"))
        assertTrue(field(counter, "scope").contains("diagnostic transport is active"))
        assertTrue(field(counter, "counterIdentity").contains("originalDensityDpi/targetDensityDpi"))
        assertTrue(field(counter, "note").contains("route attribution=unknown"))
        assertEquals("12", field(checkpointCounter, "counterValue"))
        assertTrue(field(checkpointCounter, "scope").contains("emitted process-local checkpoint deltas"))
    }

    @Test
    fun probeConfigurationAndObservedStageUseDistinctSignals() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(
                timelineEvents = listOf(
                    "11-15 18:08:13.700 source=runtime-hotpath category=runtime route=font stage=probe process=com.example.app package=com.example.app message=probe entered",
                ),
                probeHooksEnabled = false,
            ),
        )

        assertTrue(text.contains("probeHooksEnabledConfigured: false"))
        assertTrue(text.contains("probeStageEventsObserved: true"))
        assertTrue(text.contains("probeStageEvents: 1"))
        assertTrue(text.contains("probeStageEventScope: captured timeline entries with stage=probe"))
        assertFalse(text.contains("probeHooksEnabledObserved:"))
    }


    @Test
    fun eventOnlyProcessRemainsUnknownWithoutAggregate() {
        val event =
            "11-15 06:13:20.100 source=runtime-hotpath category=runtime route=font stage=callback_entered " +
                "process=ilink.ServiceProcess package=com.example.app message=callback observed"
        val files = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(ExportBuilderFixtures.result(listOf(event))),
        )
        val performance = ExportBuilderFixtures.section(
            files.getValue("diagnostic.txt"),
            "[performance-summary]",
            "[perfetto]",
        )

        assertTrue(performance.contains("timeline events may exist without an aggregate"))
        assertTrue(performance.contains("entries: 0"))
        assertFalse(performance.contains("process: ilink.ServiceProcess"))
        assertTrue(files.getValue("timeline.tsv").contains("ilink.ServiceProcess"))
    }


    @Test
    fun textAndTsvSummariesUseMergedLsposedPerformanceEvents() {
        val rawLog =
            "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                "(com.example.app)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                "DPIS DPIS_DIAG_PERF sessionId=capture-1 correlationId=capture-1 " +
                "process=com.example.app,pid=456;route=font.resources.observe," +
                "calls=9,applied=0,skipped=0,kept=0,measuredCalls=0"
        val builder = ExportBuilderFixtures.builder(rawLog = rawLog)
        val mutation = "11-15 06:13:20.200 source=lsposed-log category=runtime route=font " +
            "stage=mutation_applied package=com.example.app process=com.example.app " +
            "message=Paint.setTextSize fallback applied: package=com.example.app, hookId=paint_set_text_size"
        val files = ExportBuilderFixtures.unzip(
            builder.buildZip(ExportBuilderFixtures.result(listOf(mutation), performanceSnapshot = uiSnapshot)),
        )
        val report = files.getValue("diagnostic.txt")
        val effects = files.getValue("module-effects.tsv")

        assertTrue(report.contains("source: target-process-lsposed-aggregate"))
        assertTrue(report.contains("route: font.resources.observe,calls=9"))
        assertTrue(effects.contains("\tcom.example.app\t456\tfont\tfont.resources.observe\t9\t"))
        assertFalse(report.contains("source: target-process-log-fallback"))
        assertFalse(report.contains("source: ui-process-fallback"))
        assertFalse(effects.contains("target-process-log-fallback"))
        assertFalse(effects.contains("ui-process-fallback"))
    }

    @Test
    fun performanceAggregateKeepsOuterProcessAndOnlyExplicitRoutes() {
        val event =
            "11-15 06:13:20.100 source=runtime-hotpath category=performance route=runtime " +
                "stage=aggregate process=com.example.app package=com.example.app " +
                "message=sessionId=session-1 correlationId=session-1 entry=performance " +
                "plane=app-process process=unknown,pid=123;route=resources_impl.replay,calls=1," +
                "applied=0,skipped=0,kept=0,measuredCalls=0,sampleStride=50," +
                "p50Us=unknown,p95Us=unknown,p99Us=unknown,maxUs=1," +
                "pathCounts=rewrite_required:1;counters=" +
                "resources_impl.replay/font_needs_rewrite:2|checkpoint/window_count:1|" +
                "delta/counter/resources_impl.replay/font_needs_rewrite:1"
        val builder = ExportBuilderFixtures.builder()
        val files = ExportBuilderFixtures.unzip(
            builder.buildZip(ExportBuilderFixtures.result(listOf(event))),
        )
        val effects = files.getValue("module-effects.tsv")
        val header = effects.lineSequence().first().split('\t')
        val rows = effects.lineSequence().drop(1)
            .filter { it.isNotBlank() }
            .map { it.split('\t') }
            .toList()
        fun field(row: List<String>, name: String): String = row[header.indexOf(name)]

        val replayRows = rows.filter {
            field(it, "route") == "resources_impl.replay" &&
                    field(it, "evidenceType") == "route_aggregate"
        }
        assertTrue(replayRows.size == 1)
        assertTrue(field(replayRows.single(), "process") == "com.example.app")
        assertFalse(rows.any { field(it, "route").startsWith("sessionId=") })
        val counterSnapshot = rows.single {
            field(it, "evidenceType") == "counter_snapshot" &&
                    field(it, "counter") == "resources_impl.replay/font_needs_rewrite"
        }
        assertTrue(field(counterSnapshot, "process") == "com.example.app")
        assertTrue(field(counterSnapshot, "counterValue") == "2")
        val checkpoint = rows.single {
            field(it, "evidenceType") == "checkpoint_counter_delta"
        }
        assertTrue(field(checkpoint, "process") == "com.example.app")
        assertTrue(field(checkpoint, "pid") == "123")
        assertTrue(field(checkpoint, "counter") == "resources_impl.replay/font_needs_rewrite")
        assertTrue(field(checkpoint, "counterValue") == "1")
    }

    @Test
    fun performanceExportsMergeMirrorsAndKeepTheNewestCheckpoint() {
        fun aggregate(
            source: String,
            time: String,
            process: String?,
            start: Int,
            end: Int,
            calls: Int,
            snapshot: Int,
            windowCount: Int,
            delta: Int,
        ) =
            "$time source=$source sessionId=capture-1 correlationId=capture-1 " +
                    "category=performance route=runtime stage=aggregate " +
                    (process?.let { "process=$it " } ?: "") +
                    "package=com.example.app message=process=unknown,pid=123;" +
                    "route=resources_impl.replay,calls=$calls,applied=0,skipped=0,kept=0;" +
                    "counters=checkpoint/window_start_monotonic_ms:$start|" +
                    "checkpoint/window_end_monotonic_ms:$end|" +
                    "checkpoint/window_count:$windowCount|" +
                    "resources_impl.replay/font_needs_rewrite:$snapshot|" +
                    "delta/counter/font.metrics.write/486_to_480:$delta"

        val result = ExportBuilderFixtures.result(
            listOf(
                aggregate("runtime-transport", "11-05 09:56:39.696", null, 100, 200, 20, 20, 2, 5),
                aggregate("runtime-hotpath", "11-05 09:56:39.697", "com.example.app", 100, 200, 20, 20, 2, 5),
                aggregate("runtime-transport", "11-05 09:56:39.800", "com.example.app", 0, 100, 10, 10, 1, 2),
            ),
        )
        val builder = ExportBuilderFixtures.builder()
        val report = builder.buildDiagnosticText(result)
        val effects = ExportBuilderFixtures.unzip(builder.buildZip(result))
            .getValue("module-effects.tsv")
        val performance = ExportBuilderFixtures.section(report, "[performance-summary]", "[perfetto]")
        val header = effects.lineSequence().first().split('\t')
        val rows = effects.lineSequence().drop(1)
            .filter { it.isNotBlank() }
            .map { it.split('\t') }
            .toList()
        fun field(row: List<String>, name: String): String = row[header.indexOf(name)]

        assertTrue(performance.contains("processes: 1"))
        assertTrue(performance.contains("process: com.example.app,pid=123"))
        assertTrue(performance.contains("route: resources_impl.replay,calls=20"))
        assertTrue(performance.contains("counter: checkpoint/window_end_monotonic_ms=200"))
        assertTrue(performance.contains("counter: resources_impl.replay/font_needs_rewrite=20"))
        assertTrue(performance.contains("counter: delta/counter/font.metrics.write/486_to_480=7"))

        val routes = rows.filter {
            field(it, "evidenceType") == "route_aggregate" &&
                    field(it, "route") == "resources_impl.replay"
        }
        assertEquals(1, routes.size)
        assertEquals("com.example.app", field(routes.single(), "process"))
        assertEquals("20", field(routes.single(), "calls"))
        val snapshot = rows.single {
            field(it, "evidenceType") == "counter_snapshot" &&
                    field(it, "counter") == "resources_impl.replay/font_needs_rewrite"
        }
        assertEquals("20", field(snapshot, "counterValue"))
        val checkpoint = rows.single {
            field(it, "evidenceType") == "checkpoint_counter_delta" &&
                    field(it, "counter") == "font.metrics.write/486_to_480"
        }
        assertEquals("7", field(checkpoint, "counterValue"))
    }

    @Test
    fun viewportAuditCountersAreShownAsExplicitViolations() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(
                listOf(
                    "11-15 06:13:20.100 source=runtime-transport category=performance " +
                        "route=runtime stage=aggregate package=com.example.app " +
                        "message=process=com.example.app,pid=123;route=viewport,calls=4," +
                        "applied=1,skipped=3;" +
                        "counters=viewport_audit/MISSING_PROJECTION:3|" +
                        "viewport_audit/STABLE_REWRITE:7",
                ),
            ),
        )

        val anomalies = ExportBuilderFixtures.section(text, "[runtime-anomalies]", "[performance-summary]")
        assertTrue(anomalies.contains("viewportAuditCounters:"))
        assertTrue(anomalies.contains("viewportAuditViolations:"))
        assertTrue(anomalies.contains("MISSING_PROJECTION=3"))
        assertFalse(anomalies.contains("none observed"))
    }

    @Test
    fun runtimeSummaryUsesChronologicalBoundsForUnorderedEvents() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(
                listOf(
                    "11-15 06:13:21.200 source=runtime-hotpath category=runtime " +
                        "route=viewport stage=end package=com.example.app message=durationMs=2",
                    "11-15 06:13:20.100 source=runtime-hotpath category=runtime " +
                        "route=viewport stage=begin package=com.example.app message=start",
                ),
            ),
        )

        assertTrue(text.contains("firstEvent: 11-15 06:13:20.100"))
        assertTrue(text.contains("lastEvent: 11-15 06:13:21.200"))
    }

    @Test
    fun wechatDpiConfigAddsAppSpecificDiagnosticPlan() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(emptyList(), "com.tencent.mm", 600),
        )

        assertTrue(
            ExportBuilderFixtures.section(text, "[app-config]", "[diagnostic-plan]")
                .contains("appSpecific: wechatDpi=600")
        )
        assertTrue(
            ExportBuilderFixtures.section(text, "[diagnostic-plan]", "[runtime-summary]")
                .contains("wechatDpiRoute: selected (targetDpi=600)")
        )
    }

    @Test
    fun runtimeAnalysisKeepsTimelineAndFlagsRepeatedWrites() {
        val warning =
            "11-14 22:13:21.100 source=runtime-hotpath category=warning route=font stage=repeated_write level=W package=com.example.app process=com.example.app message=same runtime hot path repeated within 300ms"
        val longEvent =
            "11-14 22:13:21.200 source=runtime-hotpath category=runtime route=font stage=end routeName=paint_text_size_fallback level=I package=com.example.app process=com.example.app message=durationMs=17"
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(listOf(warning, longEvent)),
        )

        assertTrue(text.indexOf("[runtime-summary]") < text.indexOf("[runtime-timeline]"))
        assertTrue(text.contains("stageCounts: repeated_write=1"))
        assertTrue(
            ExportBuilderFixtures.section(text, "[runtime-timeline]", "[runtime-self-test]")
                .contains(warning)
        )
        assertTrue(text.contains("maxDurationMs: 17"))
    }

    @Test
    fun runtimeSelfTestReportsLsposedHotpathProbe() {
        val raw = "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                "(com.example.app)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                "DPIS DPIS_DIAG_HOTPATH route=font stage=probe routeName=process_entry " +
                "package=com.example.app detail=process-entry"
        val text = ExportBuilderFixtures.builder(rawLog = raw)
            .buildDiagnosticText(ExportBuilderFixtures.result(emptyList()))

        assertTrue(text.contains("[runtime-self-test]"))
        assertTrue(text.contains("lsposedHotpathProbe: found"))
    }

    @Test
    fun runtimeSelfTestReportsWechatHotpathProbe() {
        val raw = "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                "(com.tencent.mm)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                "DPIS DPIS_DIAG_HOTPATH route=wechat_dpi stage=mutation_applied " +
                "routeName=displaymetrics package=com.tencent.mm detail=targetDpi=390"
        val text = ExportBuilderFixtures.builder(rawLog = raw).buildDiagnosticText(
            ExportBuilderFixtures.result(emptyList(), "com.tencent.mm", 390),
        )

        assertTrue(text.contains("lsposedHotpathProbe: found"))
    }

    @Test
    fun timelineExcludesUnstructuredCoordinatorNotes() {
        val entries = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(
                ExportBuilderFixtures.result(
                    listOf(
                        "11-15 06:13:20.050 session requested",
                        "11-15 06:13:20.100 source=runtime-transport category=runtime route=self_test stage=self_test package=com.example.app message=ui-self-test",
                    ),
                ),
            ),
        )
        val timeline = entries.getValue("timeline.tsv")

        assertFalse(timeline.contains("session requested"))
        assertTrue(timeline.contains("ui-self-test"))
    }

    @Test
    fun moduleEffectsReportUnobservedSelectedRoutes() {
        val wechat = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(
                ExportBuilderFixtures.result(
                    listOf(
                        "11-15 06:13:20.100 source=runtime-transport category=performance route=runtime stage=aggregate package=com.tencent.mm message=process=com.tencent.mm,pid=21619;route=textview_current_px_fallback,calls=100,applied=10,skipped=0,kept=90,measuredCalls=10,p50Us=4,p95Us=20,p99Us=20,maxUs=30",
                    ),
                    "com.tencent.mm",
                    380,
                ),
            ),
        ).getValue("module-effects.tsv")
        assertTrue(wechat.contains("selected but no WeChat DPI route effect observed"))
        val unobservedWechat = wechat.lineSequence().first { it.contains("\twechat_dpi\t") }
        assertTrue(unobservedWechat.split('\t').drop(5).take(11).all { it == "unknown" })

        val viewport = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(
                ExportBuilderFixtures.result(
                    listOf("11-15 06:13:20.100 source=lsposed-log category=runtime route=app_process stage=route_callback_entered level=I package=com.example.app process=com.example.app message=DPIS package ready"),
                ),
            ),
        ).getValue("module-effects.tsv")
        assertTrue(viewport.contains("selected but no viewport route effect observed"))
        val unobservedViewport = viewport.lineSequence().first { it.contains("\tviewport\t") }
        assertTrue(unobservedViewport.split('\t').drop(5).take(11).all { it == "unknown" })
    }

    @Test
    fun moduleEffectsReportOutcomePathsAndUnknownLatency() {
        val event =
            "11-15 06:13:20.100 source=runtime-transport category=performance " +
                "route=runtime stage=aggregate package=com.example.app " +
                "message=process=ilink.ServiceProcess,pid=28673;" +
                "route=font.resources.metrics.apply,calls=4,applied=1,skipped=1,kept=2," +
                "measuredCalls=0,sampleStride=50,p50Us=0,p95Us=0,p99Us=0,maxUs=18," +
                "skipReasons=font_off:1," +
                "pathCounts=write_attempt:2|changed:1|same_value_noop:1|skip_font_off:1;" +
                "route=resources_impl.replay,calls=1,applied=0,skipped=0,kept=1," +
                "measuredCalls=0,sampleStride=50,p50Us=0,p95Us=0,p99Us=0,maxUs=5," +
                "pathCounts=replay_classified:1|same_value_replay:1"
        val result = ExportBuilderFixtures.result(listOf(event), "com.example.app", 480)
        val builder = ExportBuilderFixtures.builder()
        val files = ExportBuilderFixtures.unzip(builder.buildZip(result))
        val effects = files.getValue("module-effects.tsv")
        val route = effects.lineSequence().first { it.contains("\tfont.resources.metrics.apply\t") }
        val replay = effects.lineSequence().first { it.contains("\tresources_impl.replay\t") }
        assertTrue(replay.split('\t')[3] == "font")
        val columns = route.split('\t')

        assertTrue(columns[5] == "4")
        assertTrue(columns[6] == "1")
        assertTrue(columns[7] == "1")
        assertTrue(columns[8] == "2")
        assertTrue(columns[10] == "unknown")
        assertTrue(columns[11] == "unknown")
        assertTrue(columns[12] == "unknown")
        assertTrue(columns[13] == "18")
        assertTrue(columns[14] == "font_off:1")
        assertTrue(columns[15] == "write_attempt:2|changed:1|same_value_noop:1|skip_font_off:1")

        val diagnosticText = builder.buildDiagnosticText(result)
        assertTrue(diagnosticText.contains("p50Us=unknown"))
        assertTrue(diagnosticText.contains("skipReasons=font_off:1"))
        assertTrue(
            diagnosticText.contains(
                "pathCounts=write_attempt:2|changed:1|same_value_noop:1|skip_font_off:1",
            ),
        )
    }

    @Test
    fun wechatDpiEvidenceSeparatesAppliedRouteFromBottomTabFailure() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(
                listOf(
                    "11-15 06:13:20.100 source=runtime-transport category=runtime route=wechat_dpi stage=route_callback_entered routeName=package_ready package=com.tencent.mm message=source=package_ready",
                    "11-15 06:13:20.200 source=runtime-hotpath category=runtime route=wechat_dpi stage=mutation_applied routeName=displaymetrics package=com.tencent.mm message=targetDpi=600",
                    "11-15 06:13:20.300 source=runtime-hotpath category=runtime route=wechat_dpi stage=skipped routeName=bottom_tab_icon package=com.tencent.mm message=reason=init_method_not_found",
                ),
                "com.tencent.mm",
                600,
            ),
        )

        assertTrue(text.contains("[wechat-dpi-evidence]"))
        assertTrue(text.contains("routeEntry: observed"))
        assertTrue(text.contains("displayMetrics: mutation applied"))
        assertTrue(text.contains("bottomTabIcon: skipped (reason=init_method_not_found)"))
    }
}
