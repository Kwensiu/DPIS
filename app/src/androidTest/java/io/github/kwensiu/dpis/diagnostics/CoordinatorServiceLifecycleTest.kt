package io.github.kwensiu.dpis.diagnostics

import android.os.Handler
import android.os.HandlerThread
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoordinatorServiceLifecycleTest {
    @Test
    fun manualFinishStopsTheServiceOnceBeforePackaging() = Fixture().use { fixture ->
        fixture.start()
        await(fixture.host.launchCalled)
        assertTrue(fixture.coordinator.finishForManualStop())
        await(fixture.host.finished)

        assertNotNull(fixture.host.result)
        assertEquals(1, fixture.host.stopCountWhenPackaging)
        assertEquals(1, fixture.host.stopCount.get())
    }

    @Test
    fun packagingFailureDoesNotStopTheServiceAgain() = Fixture().use { fixture ->
        fixture.host.failPackaging = true
        fixture.start()
        await(fixture.host.launchCalled)
        assertTrue(fixture.coordinator.finishForManualStop())
        await(fixture.host.finished)

        assertNull(fixture.host.result)
        assertEquals(1, fixture.host.stopCountWhenPackaging)
        assertEquals(1, fixture.host.stopCount.get())
    }

    @Test
    fun manualStopDuringAFailedLaunchReportsStartupFailureWithoutPackaging() = Fixture().use { fixture ->
        val release = CountDownLatch(1)
        fixture.host.launchSucceeds = false
        fixture.host.onLaunch = { await(release) }
        try {
            fixture.start()
            await(fixture.host.launchCalled)
            assertTrue(fixture.coordinator.finishForManualStop())
            await(fixture.host.stopped)
        } finally {
            release.countDown()
        }
        await(fixture.host.unavailable)
        assertFalse(fixture.coordinator.isRunning())
        assertEquals(1L, fixture.host.finished.count)
        assertEquals(1L, fixture.host.launchAccepted.count)
        assertEquals(0, fixture.host.stopCountWhenPackaging)
        assertEquals(1, fixture.host.stopCount.get())
    }

    @Test
    fun automaticStopDuringAFailedLaunchDoesNotAnnounceAReport() = Fixture().use { fixture ->
        val release = CountDownLatch(1)
        fixture.host.launchSucceeds = false
        fixture.host.onLaunch = { await(release) }
        try {
            fixture.start()
            await(fixture.host.launchCalled)
            assertTrue(fixture.coordinator.finishForAutomation())
            await(fixture.host.stopped)
        } finally {
            release.countDown()
        }
        await(fixture.host.unavailable)
        assertEquals(0, fixture.host.autoFinishNotices.get())
        assertEquals(0, fixture.host.stopCountWhenPackaging)
        assertEquals(1L, fixture.host.finished.count)
        assertEquals(1, fixture.host.stopCount.get())
    }

    @Test
    fun launchFailureStopsTheServiceAndReportsUnavailable() = Fixture().use { fixture ->
        fixture.host.launchSucceeds = false
        fixture.start()
        await(fixture.host.unavailable)

        assertEquals(1, fixture.host.stopCount.get())
    }

    @Test
    fun cancellationSuppressesTheQueuedLaunchFailureWithoutStoppingTheServiceAgain() = Fixture().use { fixture ->
        fixture.host.launchSucceeds = false
        val allowDelivery = CountDownLatch(1)
        fixture.host.onStarted = {
            fixture.handler.post { allowDelivery.await(5, TimeUnit.SECONDS) }
        }
        try {
            fixture.start()
            await(fixture.host.stopped)
            fixture.coordinator.cancel()
        } finally {
            allowDelivery.countDown()
        }
        val callbacksDrained = CountDownLatch(1)
        fixture.handler.post { callbacksDrained.countDown() }
        await(callbacksDrained)

        assertEquals(1L, fixture.host.unavailable.count)
        assertEquals(1, fixture.host.stopCount.get())
    }

    @Test
    fun expiredDeadlineBeforeDispatchDoesNotLaunchOrPublishAnEmptyPackage() = Fixture().use { fixture ->
        fixture.host.onStarted = {
            fixture.coordinator.scheduleFinishAfterDelay(1)
            await(fixture.host.stopped)
        }
        fixture.start()
        await(fixture.host.unavailable)

        assertEquals(1L, fixture.host.launchCalled.count)
        assertEquals(1L, fixture.host.finished.count)
        assertEquals(1, fixture.host.stopCount.get())
    }

    @Test
    fun manualModeDeadlineDiscardsCaptureWhileTargetLaunchIsBlocked() = Fixture().use { fixture ->
        val release = CountDownLatch(1)
        fixture.host.onLaunch = { await(release) }
        try {
            fixture.start()
            await(fixture.host.launchCalled)
            RuntimeEvents.recordStructured("io.github.kwensiu.dpis.test.capture", "test", "event", "I", "before deadline")
            assertTrue(RuntimeEvents.snapshotForTest().any { "before deadline" in it })
            assertTrue(fixture.coordinator.scheduleFinishAfterDelay(1))
            await(fixture.host.unavailable)

            assertFalse(fixture.coordinator.isRunning())
            RuntimeEvents.recordStructured("io.github.kwensiu.dpis.test.capture", "test", "event", "I", "after deadline")
            assertTrue(RuntimeEvents.snapshotForTest().isEmpty())
            assertEquals(1, fixture.host.stopCount.get())
        } finally {
            release.countDown()
        }
        fixture.probes.submit {}.get(5, TimeUnit.SECONDS)
        val drained = CountDownLatch(1)
        fixture.handler.post { drained.countDown() }
        await(drained)
        assertEquals(1L, fixture.host.finished.count)
        assertEquals(1L, fixture.host.launchAccepted.count)
        assertEquals(1, fixture.host.stopCount.get())
    }

    @Test
    fun manualModeDeadlinePackagesAnAlreadyLaunchedTarget() = Fixture().use { fixture ->
        fixture.start()
        await(fixture.host.launchAccepted)
        assertTrue(fixture.coordinator.scheduleFinishAfterDelay(1))
        await(fixture.host.finished)

        assertNotNull(fixture.host.result)
        assertEquals(1, fixture.host.autoFinishNotices.get())
        assertEquals(1, fixture.host.stopCount.get())
    }

    private class Fixture : AutoCloseable {
        private val callbackThread = HandlerThread("diagnostic-test-callback").apply { start() }
        val handler = Handler(callbackThread.looper)
        val probes = Executors.newSingleThreadExecutor()
        val scheduler = ScheduledThreadPoolExecutor(1)
        val host = CountingHost()
        val coordinator = Coordinator(
            host,
            handler,
            probes,
            scheduler,
            SummaryBuilder(),
            probeRoot = { RootAccessProbe.Result.available("test") },
            runtimeShellRunner = { ShellResult(1, "") },
        )

        fun start() {
            assertTrue(coordinator.start(
                Coordinator.Request(
                    packageName = "io.github.kwensiu.dpis.test.capture",
                    label = "Test capture",
                    versionName = null,
                    scopeKnown = true,
                    inScope = true,
                    dpisEnabled = true,
                    previewFromGlobalPrefill = false,
                    viewportTargetSpec = null,
                    viewportApplyMode = null,
                    fontScalePercent = null,
                    fontApplyMode = null,
                    typefaceId = null,
                    fontHookDomainsRaw = null,
                    wechatDpi = null,
                ),
                perfettoDurationMs = 0,
                startMode = DiagnosticStartMode.CURRENT_PROCESS,
                finishMode = DiagnosticFinishMode.MANUAL,
            ))
        }

        override fun close() {
            coordinator.shutdown()
            callbackThread.quitSafely()
            callbackThread.join(5_000)
        }
    }

    private class CountingHost : Coordinator.Host {
        val launchCalled = CountDownLatch(1)
        val launchAccepted = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val unavailable = CountDownLatch(1)
        val stopCount = AtomicInteger()
        val autoFinishNotices = AtomicInteger()
        var stopCountWhenPackaging = 0
        var launchSucceeds = true
        var failPackaging = false
        var onStarted: () -> Unit = {}
        var onLaunch: () -> Unit = {}
        var result: Coordinator.Result? = null

        override fun restartTargetAppForDiagnostic(packageName: String?): Boolean =
            launchTargetAppForDiagnostic(packageName)

        override fun launchTargetAppForDiagnostic(packageName: String?): Boolean {
            launchCalled.countDown()
            onLaunch()
            return launchSucceeds
        }

        override fun dpisPackageName(): String = "io.github.kwensiu.dpis"
        override fun rootAccess(): RootAccessProbe.Result {
            stopCountWhenPackaging = stopCount.get()
            check(!failPackaging) { "Packaging input unavailable" }
            return RootAccessProbe.Result.available("test")
        }

        override fun systemHooksEnabled(): Boolean = false
        override fun currentTimeMillis(): Long = System.currentTimeMillis()
        override fun onFeedbackDiagnosticStarted() = onStarted()
        override fun onTargetAppLaunchSucceeded() = launchAccepted.countDown()
        override fun onFeedbackDiagnosticUnavailable() = unavailable.countDown()
        override fun onFeedbackDiagnosticRootRequired() = error("Unexpected root request")

        override fun showFeedbackDiagnosticAutoFinishedToastInBackground(): Throwable? {
            autoFinishNotices.incrementAndGet()
            return null
        }

        override fun onFeedbackDiagnosticFinished(result: Coordinator.Result?) {
            this.result = result
            finished.countDown()
        }

        override fun startFeedbackDiagnosticForegroundService(durationMs: Long) =
            Coordinator.Host.ForegroundServiceStartResult.Requested

        override fun stopFeedbackDiagnosticForegroundService() {
            stopCount.incrementAndGet()
            stopped.countDown()
        }
    }

    private companion object {
        fun await(latch: CountDownLatch) {
            assertTrue("Expected diagnostic callback", latch.await(5, TimeUnit.SECONDS))
        }
    }
}
