package io.github.kwensiu.dpis.diagnostics

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.TimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinatorLifecycleTest {
    @Test
    fun launchRunsWhileTraceLivenessIsStillActive() {
        val workers = Coordinator.CaptureWorkers()
        val polling = CountDownLatch(1)
        val releasePoll = CountDownLatch(1)
        try {
            val poll = workers.liveness.submit {
                polling.countDown()
                releasePoll.await()
            }
            assertTrue("liveness worker did not enter", polling.await(5, SECONDS))

            val launch = workers.probes.submit { assertFalse("poll ended before launch", poll.isDone) }
            launch.get(5, SECONDS)
        } finally {
            releasePoll.countDown()
            workers.shutdown()
        }
    }

    @Test
    fun finishIsRejectedUntilCaptureAndLaunchHaveStarted() {
        val attempt = Coordinator.CaptureAttempt()

        assertFalse(attempt.canFinish(captureStarted = false))
        assertFalse(attempt.canFinish(captureStarted = true))
        assertTrue(attempt.markLaunchStarted())
        assertTrue(attempt.canFinish(captureStarted = true))
        assertTrue(attempt.beginFinish(attempt))
        assertFalse(attempt.canFinish(captureStarted = true))
    }

    @Test
    fun deadlineRejectsAnUnconfirmedTargetBeforeTheLaunchWorkerReturns() {
        val attempt = Coordinator.CaptureAttempt()
        val workers = Coordinator.CaptureWorkers()
        val timer = Executors.newSingleThreadScheduledExecutor()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val expired = CountDownLatch(1)
        try {
            val launch = workers.probes.submit<Boolean> {
                assertTrue(attempt.markLaunchStarted())
                entered.countDown()
                release.await()
                attempt.confirmLaunch(now = 110)
            }
            assertTrue(entered.await(5, SECONDS))
            attempt.scheduleDeadline(timer, deadline = 110, now = 100) {
                assertEquals(Coordinator.CaptureAttempt.DeadlineAction.FAIL_START, attempt.deadlineAction(attempt, 110))
                expired.countDown()
            }

            assertTrue("deadline waited for launch", expired.await(5, SECONDS))
            assertFalse(launch.isDone)
            release.countDown()
            assertFalse("late success revived the capture", launch.get(5, SECONDS))
        } finally {
            release.countDown()
            workers.shutdown()
            timer.shutdownNow()
        }
    }

    @Test
    fun onlyTheCurrentDeadlineFinishesAConfirmedTarget() {
        val attempt = Coordinator.CaptureAttempt()
        val timer = Executors.newSingleThreadScheduledExecutor()
        try {
            attempt.scheduleDeadline(timer, deadline = 30_000, now = 0) {}
            assertTrue(attempt.markLaunchStarted())
            assertTrue(attempt.confirmLaunch(now = 29_999))

            assertEquals(Coordinator.CaptureAttempt.DeadlineAction.FINISH, attempt.deadlineAction(attempt, 30_000))
            val replacement = Coordinator.CaptureAttempt()
            assertEquals(Coordinator.CaptureAttempt.DeadlineAction.IGNORE, attempt.deadlineAction(replacement, 30_000))
            attempt.cancelDeadline()
            assertEquals(Coordinator.CaptureAttempt.DeadlineAction.IGNORE, attempt.deadlineAction(attempt, 30_000))
        } finally {
            timer.shutdownNow()
        }
    }

    @Test
    fun stoppedTraceExportFailureBecomesUnavailableResultForPackaging() {
        val stopped = io.github.kwensiu.dpis.diagnostics.device.PerfettoTrace.StopResult.ready(
            123L, false, byteArrayOf(1, 2), null, "stopped",
        )

        val result = Coordinator.CaptureAttempt.consumeStoppedTraceOrUnavailable(stopped) {
            throw java.io.IOException("export failed")
        }

        assertFalse(result.available)
        assertEquals(123L, result.sizeBytes)
        assertEquals("export failed", result.note)
        assertNull(result.traceFilePath)
    }

    @Test
    fun traceExpiryFinishesOnlyAutomaticReturnSessions() {
        val attempt = Coordinator.CaptureAttempt()

        assertTrue(attempt.shouldFinishAfterTraceExpiry(DiagnosticFinishMode.ON_RETURN))
        assertFalse(attempt.shouldFinishAfterTraceExpiry(DiagnosticFinishMode.MANUAL))
    }

    @Test
    fun acceptedStopRejectsQueuedLaunchAndDuplicateFinish() {
        val attempt = Coordinator.CaptureAttempt()
        assertTrue(attempt.acceptsLaunch(attempt))

        assertTrue(attempt.beginFinish(attempt))
        assertFalse(attempt.acceptsLaunch(attempt))
        assertFalse(attempt.beginFinish(attempt))
    }

    @Test
    fun manualStopWaitsForLaunchFailureBeforeRejectingTheResult() {
        assertFalse(launchOutcomeAfterManualStop(succeeds = false))
    }

    @Test
    fun manualStopWaitsForLaunchSuccessBeforeAcceptingTheResult() {
        assertTrue(launchOutcomeAfterManualStop(succeeds = true))
    }

    private fun launchOutcomeAfterManualStop(succeeds: Boolean): Boolean {
        val attempt = Coordinator.CaptureAttempt()
        assertTrue(attempt.markLaunchStarted())
        assertTrue(attempt.beginFinish(attempt))
        val entered = CountDownLatch(1)
        val outcome = FutureTask {
            entered.countDown()
            attempt.awaitLaunchSettled()
        }
        val finisher = Thread(outcome).apply { start() }
        try {
            assertTrue("finish worker did not start", entered.await(5, SECONDS))
            assertThrows(TimeoutException::class.java) { outcome.get(100, MILLISECONDS) }
            if (succeeds) assertTrue(attempt.confirmLaunch(now = 10))
            attempt.markLaunchSettled()
            return outcome.get(5, SECONDS)
        } finally {
            attempt.markLaunchSettled()
            finisher.join(5_000)
        }
    }

    @Test
    fun finishWaitsForPreparationToSettleBeforePackaging() {
        val attempt = Coordinator.CaptureAttempt()
        assertTrue(attempt.beginFinish(attempt))
        val settled = CountDownLatch(1)
        val finisher = Thread {
            attempt.awaitPreparationSettled()
            settled.countDown()
        }
        finisher.start()
        assertFalse("finish passed unfinished preparation", settled.await(100, java.util.concurrent.TimeUnit.MILLISECONDS))

        attempt.markPreparationSettled()
        assertTrue("finish did not resume after preparation settled", settled.await(5, SECONDS))
        finisher.join(5_000)
    }

    @Test
    fun expiredTimerCannotStopReplacementAttempt() {
        val oldAttempt = Coordinator.CaptureAttempt()
        val replacement = Coordinator.CaptureAttempt()
        val expiredTimer = { oldAttempt.beginFinish(replacement) }

        assertFalse(expiredTimer())
        assertFalse(oldAttempt.acceptsLaunch(replacement))
        assertTrue(replacement.acceptsLaunch(replacement))
        assertTrue(replacement.beginFinish(replacement))
    }

    @Test
    fun cancellationInvalidatesQueuedPreparationAndLaunch() {
        val attempt = Coordinator.CaptureAttempt()
        assertTrue(attempt.acceptsPreparation(attempt))
        assertTrue(attempt.acceptsLaunch(attempt))

        attempt.cancel()

        assertFalse(attempt.acceptsPreparation(attempt))
        assertFalse(attempt.acceptsLaunch(attempt))
        assertTrue(attempt.isCancelled)
    }

    @Test
    fun cancellationInvalidatesAttemptWhilePreparationWorkerIsUnsettled() {
        val attempt = Coordinator.CaptureAttempt()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val settled = CountDownLatch(1)
        val worker = Thread {
            entered.countDown()
            try {
                release.await()
            } finally {
                attempt.markPreparationSettled()
                settled.countDown()
            }
        }
        worker.start()
        assertTrue(entered.await(5, SECONDS))
        attempt.cancel()

        assertFalse("worker unexpectedly settled", settled.await(100, java.util.concurrent.TimeUnit.MILLISECONDS))
        assertFalse(attempt.acceptsPreparation(attempt))
        assertFalse(attempt.acceptsLaunch(attempt))
        release.countDown()
        assertTrue("worker cleanup did not complete", settled.await(5, SECONDS))
        worker.join(5_000)
    }

    @Test
    fun cancellationSuppressesDeliveryWithoutReopeningFinishOwnership() {
        val attempt = Coordinator.CaptureAttempt()
        assertTrue(attempt.markLaunchStarted())
        assertTrue(attempt.beginFinish(attempt))

        attempt.cancelDelivery()
        assertTrue(attempt.confirmLaunch(now = 10))
        attempt.markLaunchSettled()
        assertTrue(attempt.awaitLaunchSettled())
        assertFalse(attempt.shouldDeliver)
        assertFalse(attempt.acceptsLaunch(attempt))
        assertFalse(attempt.beginFinish(attempt))
    }
}
