package com.dpis.module.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportBuilderEvidenceTest {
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
    fun performanceSummaryFallsBackToTargetMutationLogs() {
        val text = ExportBuilderFixtures.builder().buildDiagnosticText(
            ExportBuilderFixtures.result(
                listOf(
                    "11-15 06:13:20.100 source=lsposed-log category=runtime route=font " +
                            "stage=mutation_applied level=I package=com.example.app process=com.example.app " +
                            "message=DPIS DPIS_FONT Paint.setTextSize fallback applied: package=com.example.app, hookId=paint_set_text_size",
                ),
            ),
        )

        assertTrue(text.contains("source: target-process-log-fallback"))
        assertTrue(text.contains("route: paint_set_text_size,calls=1,applied=1"))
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
    fun timelineIdentifiesTargetProcessPlanSeparatelyFromConfigExpectedPlan() {
        val raw = "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                "(com.example.app:worker)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                "DPIS DPIS_DIAG_PLAN sessionId=s correlationId=s entry=selected-hook-plan " +
                "plane=app-process source=target-process-plan category=hook_plan " +
                "route=execution_plan stage=selected/pre-install routeName=selected_hook_plan " +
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
                    "DPIS DPIS_DIAG_PLAN sessionId=s correlationId=s entry=selected-hook-plan " +
                    "plane=app-process source=target-process-plan category=hook_plan " +
                    "route=execution_plan stage=selected/pre-install package=com.example.app " +
                    "process=com.example.app:worker attemptId=attempt-export-59 ownerUserId=10 " +
                    "installSource=modern-package-ready message=requestedViewportMode=auto"
        val registrationReceipt =
            "[ 2023-11-15T06:13:20.100     1000:  1234:  5678 I/LSPosedFramework ] " +
                    "(com.example.app:worker)[io.github.kwensiu.dpis,DPIS,id,0,1] " +
                    "DPIS DPIS_DIAG_PLAN sessionId=s correlationId=s entry=hook-registration-receipt " +
                    "plane=app-process source=target-process-plan category=hook_plan " +
                    "route=execution_plan stage=registration/receipt package=com.example.app " +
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
    fun performanceAggregateKeepsOuterProcessAndOnlyExplicitRoutes() {
        val event =
            "11-15 06:13:20.100 source=runtime-hotpath category=performance route=runtime " +
                "stage=aggregate process=com.example.app package=com.example.app " +
                "message=sessionId=session-1 correlationId=session-1 entry=performance " +
                "plane=app-process process=unknown,pid=123;route=resources_impl.replay,calls=1," +
                "applied=0,skipped=0,kept=0,measuredCalls=0,sampleStride=50," +
                "p50Us=unknown,p95Us=unknown,p99Us=unknown,maxUs=1," +
                "pathCounts=rewrite_required:1;counters=checkpoint/window_count:1|" +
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

        val replayRows = rows.filter { field(it, "route") == "resources_impl.replay" }
        assertTrue(replayRows.size == 1)
        assertTrue(field(replayRows.single(), "process") == "com.example.app")
        assertFalse(rows.any { field(it, "route").startsWith("sessionId=") })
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

        val viewport = ExportBuilderFixtures.unzip(
            ExportBuilderFixtures.builder().buildZip(
                ExportBuilderFixtures.result(
                    listOf("11-15 06:13:20.100 source=lsposed-log category=runtime route=app_process stage=route_callback_entered level=I package=com.example.app process=com.example.app message=DPIS package ready"),
                ),
            ),
        ).getValue("module-effects.tsv")
        assertTrue(viewport.contains("selected but no viewport route effect observed"))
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
