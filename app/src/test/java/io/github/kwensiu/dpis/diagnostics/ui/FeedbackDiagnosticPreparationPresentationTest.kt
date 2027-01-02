package io.github.kwensiu.dpis.diagnostics.ui

import android.content.Intent
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.DiagnosticPhase
import io.github.kwensiu.dpis.diagnostics.ExportBuilder
import io.github.kwensiu.dpis.diagnostics.deliverDiagnosticPath
import io.github.kwensiu.dpis.diagnostics.deliverDiagnosticShare
import io.github.kwensiu.dpis.diagnostics.ui.FeedbackDiagnosticPreparationPresentation.PathCopyRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackDiagnosticPreparationPresentationTest {
    @Test
    fun acceptedStopImmediatelyMovesToPackagingAndIgnoresRepeatedStop() {
        var stopCalls = 0
        val presentation = presentation(DiagnosticPhase.CAPTURING) {
            stopCalls++
            true
        }

        assertTrue(presentation.stop())
        assertEquals(DiagnosticPhase.PACKAGING, presentation.state.phase)
        assertFalse(presentation.stop())
        assertEquals(1, stopCalls)
    }

    @Test
    fun rejectedStopKeepsCaptureVisible() {
        val presentation = presentation(DiagnosticPhase.CAPTURING) { false }

        assertFalse(presentation.stop())
        assertEquals(DiagnosticPhase.CAPTURING, presentation.state.phase)
    }

    @Test
    fun resettingReadyResultClearsItsFileActionsWithoutLosingRecordingSettings() {
        val presentation = presentation(DiagnosticPhase.PREPARING) { false }
        presentation.setPerfettoEnabled(true)
        presentation.showReady(
            "result.zip",
            "12 KB",
            listOf(FeedbackDiagnosticPreparationPresentation.OutputEntry("diagnostic.txt", "10 KB")),
        )

        presentation.resetForRestart()

        val state = presentation.state
        assertEquals(DiagnosticPhase.PREPARING, state.phase)
        assertTrue(state.packageFileName.isEmpty())
        assertTrue(state.packageMetadata.isEmpty())
        assertTrue(state.outputEntries.isEmpty())
        assertTrue(state.perfettoEnabled)
        assertTrue(state.startEnabled)
    }

    @Test
    fun repeatedShareTapsLaunchOnceAndAllowRetryAfterFailureOrReturn() {
        val host = ShareHost()
        val page = host.readyPage()
        page.share()
        page.share()
        val failed = host.callbacks.single()
        failed(null)
        failed(Intent())
        assertEquals(listOf(R.string.feedback_diagnostic_share_preparation_failed), host.failures)
        assertEquals(0, host.launches)

        page.share()
        val success = host.callbacks[1]
        success(Intent())
        success(null)
        page.share()
        assertEquals(2, host.callbacks.size)
        assertEquals(1, host.launches)
        assertEquals(1, host.failures.size)

        host.share.cancel()
        page.share()
        host.callbacks[2](Intent())
        assertEquals(2, host.launches)
    }

    @Test
    fun staleShareSuccessAndFailureStaySilentAfterRestartReplacementDismissalHistoryOrRecreation() {
        for (outcome in listOf(Intent(), null)) {
            fun checkStale(invalidate: (ShareHost, FeedbackDiagnosticPreparationPresentation) -> Unit) {
                val host = ShareHost()
                val page = host.readyPage()
                page.share()
                invalidate(host, page)
                host.callbacks.single()(outcome)
                assertEquals(0, host.launches)
                assertTrue(host.failures.isEmpty())
            }

            checkStale { _, page -> page.start() }
            checkStale { host, _ -> host.completed = host.result("replacement") }
            checkStale { host, _ -> host.page = null }
            checkStale { _, page -> page.openCacheManagement() }
            checkStale { host, _ -> host.resumed = false }
            checkStale { host, page -> host.readyPage().show(page.state) }
        }
    }

    @Test
    fun oldCompletionCannotStealTheRetryAfterPauseAndResume() {
        val host = ShareHost()
        val page = host.readyPage()
        page.share()
        host.share.cancel()
        host.resumed = false
        page.share()
        host.resumed = true
        page.share()
        assertEquals(2, host.callbacks.size)
        host.callbacks.first()(null)
        host.callbacks.last()(Intent())
        assertEquals(1, host.launches)
        assertTrue(host.failures.isEmpty())
    }

    @Test
    fun dismissedResultSheetCanShareWithoutAPageOnlyForTheCurrentResumedResult() {
        val host = ShareHost()
        val first = host.completed
        host.share.start(null, first)
        host.callbacks.single()(Intent())
        assertEquals(1, host.launches)
        host.share.cancel()
        host.share.start(null, first)
        host.completed = host.result("replacement")
        host.callbacks.last()(null)
        host.share.start(null, first)
        assertEquals(2, host.callbacks.size)
        host.share.start(null, host.completed)
        host.share.cancel()
        host.callbacks.last()(Intent())
        assertEquals(1, host.launches)
        assertTrue(host.failures.isEmpty())
    }

    private inner class ShareHost {
        var page: FeedbackDiagnosticPreparationPresentation? = null
        var completed = result("original")
        var resumed = true
        val callbacks = mutableListOf<(Intent?) -> Unit>()
        var launches = 0
        val failures = mutableListOf<Int>()
        val share = MainDiagnosticShare(
            currentPage = { page },
            readyPackage = { completed.takeIf { resumed } },
            prepare = { selection, callback ->
                assertEquals(completed.selection, selection)
                callbacks.add(callback)
            },
            launch = { intent ->
                deliverDiagnosticShare(intent, { failures.add(it) }) { launches++ }
            },
        )

        fun result(version: String) = ExportBuilder.DiagnosticPackage(
            null, DiagnosticPackageCache.Selection("same.zip", version), null, 12L, emptyList(),
        )

        fun readyPage() = presentation(
            DiagnosticPhase.READY,
            onShare = { share.start(it, completed) },
            onHistory = share::cancel,
            onStop = { false },
        ).also { page = it }
    }

    @Test
    fun onlyTheLatestTapCanCopyAReadyPath() {
        val pending = mutableListOf<PathCopyRequest>()
        val page = presentation(DiagnosticPhase.PREPARING, { pending.add(it) }) { false }
        page.copyPackagePath()
        page.showReady("result.zip", "12 KB", emptyList())
        assertTrue(pending.isEmpty())
        page.copyPackagePath()
        page.copyPackagePath()
        assertEquals(2, pending.size)

        val clipboard = mutableListOf<String>()
        fun deliver(request: PathCopyRequest, path: String) =
            deliverDiagnosticPath(path, request.isCurrent(page), clipboard::add)

        assertEquals(R.string.feedback_diagnostic_path_copied, deliver(pending.last(), "/new/result.zip"))
        assertEquals(null, deliver(pending.first(), "/old/result.zip"))
        assertEquals(listOf("/new/result.zip"), clipboard)
    }

    @Test
    fun restartDismissPauseHistoryAndRecreationDiscardLatePathResults() {
        val pending = mutableListOf<PathCopyRequest>()
        val page = presentation(DiagnosticPhase.PREPARING, { pending.add(it) }) { false }
        fun request(): PathCopyRequest {
            page.showReady("same.zip", "12 KB", emptyList())
            page.copyPackagePath()
            return pending.last()
        }
        fun assertIgnored(request: PathCopyRequest, current: FeedbackDiagnosticPreparationPresentation?) {
            val valid = request.isCurrent(current)
            assertEquals(null, deliverDiagnosticPath("/old/same.zip", valid) { error("stale clipboard write") })
            assertEquals(null, deliverDiagnosticPath(null, valid) { error("failure wrote to clipboard") })
        }

        val beforeRestart = request()
        page.start()
        assertIgnored(beforeRestart, page)
        page.showReady("same.zip", "12 KB", emptyList())
        assertIgnored(beforeRestart, page)
        val beforeReplacement = request()
        page.showReady("same.zip", "12 KB", emptyList())
        assertIgnored(beforeReplacement, page)
        val beforeHistory = request()
        page.openCacheManagement()
        assertIgnored(beforeHistory, page)
        val beforePause = request()
        page.cancelPathCopy()
        assertIgnored(beforePause, page)
        val beforeDismiss = request()
        assertIgnored(beforeDismiss, null)
        val recreated = presentation(DiagnosticPhase.PREPARING) { false }
        recreated.show(page.state)
        assertIgnored(beforeDismiss, recreated)
    }

    private fun presentation(
        phase: DiagnosticPhase,
        onCopy: (PathCopyRequest) -> Unit = {},
        onShare: (FeedbackDiagnosticPreparationPresentation) -> Unit = {},
        onHistory: () -> Unit = {},
        onStop: () -> Boolean,
    ): FeedbackDiagnosticPreparationPresentation = FeedbackDiagnosticPreparationPresentation(
        initialState = FeedbackDiagnosticPreparationPresentation.State(
            appLabel = "Example",
            packageName = "com.example.app",
            appIcon = null,
            versionName = "1.0",
            rootStatus = "",
            logStatus = "",
            lsposedStatus = "",
            lsposedAvailabilityCode = 0,
            lsposedExplanation = "",
            startEnabled = true,
            phase = phase,
        ),
        onBack = {},
        onStart = {},
        onStop = onStop,
        onSave = {},
        onShare = onShare,
        onRefreshRootPermission = {},
        onRefreshLsposedAvailability = {},
        onExplainLsposedUnavailable = {},
        onCopyPackagePath = onCopy,
        onRestartAppChanged = {},
        onBackToStopChanged = {},
        onDurationEnabledChanged = {},
        onDurationSecondsChanged = {},
        onOpenCacheManagement = onHistory,
    )
}
