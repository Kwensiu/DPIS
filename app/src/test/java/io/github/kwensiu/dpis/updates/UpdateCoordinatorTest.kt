package io.github.kwensiu.dpis.updates

import org.junit.Assert.*
import org.junit.Test

class UpdateCoordinatorTest {
    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveStartupCheckInterval() {
        UpdateCoordinator(startupCheckIntervalMs = 0L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveFailureRetryInterval() {
        UpdateCoordinator(failureRetryIntervalMs = 0L)
    }

    @Test fun startupGateCoversProgressIntervalsAndOverflow() {
        val c = UpdateCoordinator(10, 3)
        assertEquals(UpdateCoordinator.StartupCheckReason.CHECK_IN_PROGRESS, c.evaluateStartupCheck(UpdateCoordinator.State(0, false, 0, true, false, false), 10).reason)
        val waiting = c.evaluateStartupCheck(UpdateCoordinator.State.initial(10, false, 0), 19)
        assertEquals(UpdateCoordinator.StartupCheckReason.WAITING_FOR_INTERVAL, waiting.reason)
        assertEquals(20L, waiting.nextAllowedAtMs)
        assertTrue(c.evaluateStartupCheck(UpdateCoordinator.State.initial(10, false, 0), 20).shouldStart)
        assertEquals(3L, c.evaluateStartupCheck(UpdateCoordinator.State.initial(10, true, 0), 12).requiredIntervalMs)
        assertEquals(Long.MAX_VALUE, c.evaluateStartupCheck(UpdateCoordinator.State.initial(Long.MAX_VALUE - 2, false, 0), Long.MAX_VALUE - 1).nextAllowedAtMs)
        assertEquals(Long.MIN_VALUE + 11, c.evaluateStartupCheck(UpdateCoordinator.State.initial(Long.MIN_VALUE + 1, false, 0), Long.MIN_VALUE + 2).nextAllowedAtMs)
    }

    @Test fun stateTransitionsAndPromptBranches() {
        val c = UpdateCoordinator()
        val initial = UpdateCoordinator.State.initial(10, false, -4)
        assertEquals(0, initial.lastPromptedUpdateVersionCode)
        val alreadyStarted = UpdateCoordinator.State(10, false, 0, true, false, false)
        assertSame(alreadyStarted, c.markStartupCheckStarted(alreadyStarted))
        val failed = c.markStartupCheckFinished(c.markStartupCheckStarted(initial), 99, false)
        assertTrue(failed.lastUpdateCheckFailed)
        assertFalse(failed.startupCheckInProgress)
        assertFalse(c.markStartupCheckFinished(failed, 100, true).lastUpdateCheckFailed)
        assertEquals(0, c.markPromptedVersion(initial, -1).lastPromptedUpdateVersionCode)
        assertEquals(UpdateCoordinator.PromptReason.SHOULD_PROMPT, c.evaluatePromptDecision(initial, 10, "1.1.0", 10, "1.0.0").reason)
        assertEquals(UpdateCoordinator.PromptReason.ALREADY_PROMPTED, c.evaluatePromptDecision(UpdateCoordinator.State.initial(0, false, 10), 10, "2.0.0", 10, "1.0.0").reason)
        assertFalse(UpdateCoordinator.isRemoteVersionNewer(1, "2.0.0", 2, "1.0.0"))
        assertTrue(UpdateCoordinator.isRemoteVersionNewer(2, "1.0.0", 1, "9.0.0"))
    }

    @Test fun semverParsingAndComparisonBranches() {
        assertArrayEquals(intArrayOf(2, 10, 3), UpdateCoordinator.parseSemVer("v2.10.3-beta.1"))
        assertArrayEquals(intArrayOf(1, 2, 3), UpdateCoordinator.parseSemVer("V1.2.3"))
        assertNull(UpdateCoordinator.parseSemVer(null))
        assertNull(UpdateCoordinator.parseSemVer("1.2"))
        assertNull(UpdateCoordinator.parseSemVer("x.2.3"))
        assertNull(UpdateCoordinator.parseSemVer("999999999999.2.3"))
        assertEquals(0, UpdateCoordinator.compareSemVer("nightly", "1.0.0"))
        assertEquals(1, UpdateCoordinator.compareSemVer("2.0.0", "1.0.0"))
        assertEquals(-1, UpdateCoordinator.compareSemVer("1.0.0", "2.0.0"))
        assertEquals(0, UpdateCoordinator.compareSemVer("1.2.3", "1.2.3"))
    }

    @Test fun downloadLifecycleHandlesRejectionsAndNoopTransitions() {
        val c = UpdateCoordinator()
        val empty = UpdateCoordinator.State.empty()
        assertEquals(UpdateCoordinator.DownloadStartReason.EMPTY_URL, c.requestDownloadStart(empty, "  ").reason)
        assertEquals(UpdateCoordinator.DownloadStartReason.INVALID_URL, c.requestDownloadStart(empty, "https://exa mple").reason)
        assertEquals(UpdateCoordinator.DownloadStartReason.HTTPS_REQUIRED, c.requestDownloadStart(empty, "http://example.com").reason)
        val started = c.requestDownloadStart(empty, " https://example.com/app.apk ")
        assertTrue(started.started)
        assertEquals("https://example.com/app.apk", started.normalizedUrl)
        assertEquals(UpdateCoordinator.DownloadStartReason.ALREADY_IN_PROGRESS, c.requestDownloadStart(started.nextState, "https://example.com/other").reason)
        assertSame(empty, c.requestDownloadCancel(empty))
        val cancelled = c.requestDownloadCancel(started.nextState)
        assertTrue(cancelled.downloadCancelRequested)
        val finished = c.markDownloadFinished(cancelled)
        assertFalse(finished.downloadInProgress)
        assertFalse(finished.downloadCancelRequested)
        assertSame(empty, c.markDownloadFinished(empty))
        assertFalse(c.markDownloadFinished(UpdateCoordinator.State(0, false, 0, false, false, true)).downloadCancelRequested)
    }
}
