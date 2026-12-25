package io.github.kwensiu.dpis.diagnostics

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.Assert.assertFalse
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
    fun acceptedStopRejectsQueuedLaunchAndLateLaunchFailure() {
        val attempt = Coordinator.CaptureAttempt()
        assertTrue(attempt.acceptsLaunch(attempt))

        assertTrue(attempt.beginFinish(attempt))
        assertFalse(attempt.acceptsLaunch(attempt))
        assertFalse(attempt.beginFinish(attempt))
    }

    @Test
    fun finishWaitsForAnInFlightTargetLaunchToSettle() {
        val attempt = Coordinator.CaptureAttempt()
        assertTrue(attempt.markLaunchStarted())
        assertTrue(attempt.beginFinish(attempt))

        val settled = CountDownLatch(1)
        val finisher = Thread {
            attempt.awaitLaunchSettled()
            settled.countDown()
        }
        finisher.start()
        assertFalse("finish passed an unsettled target launch", settled.await(100, java.util.concurrent.TimeUnit.MILLISECONDS))

        attempt.markLaunchSettled()
        assertTrue("finish did not resume after target launch settled", settled.await(5, SECONDS))
        finisher.join(5_000)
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
        assertTrue(attempt.beginFinish(attempt))

        attempt.cancelDelivery()
        assertFalse(attempt.shouldDeliver)
        assertFalse(attempt.acceptsLaunch(attempt))
        assertFalse(attempt.beginFinish(attempt))
    }
}
