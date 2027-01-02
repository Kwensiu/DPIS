package io.github.kwensiu.dpis.diagnostics.device

import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.root.RootAppProcessLauncher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class RuntimeTransportTest {
    @Before
    fun setUp() {
        RuntimeTransport.cancel { RootAppProcessLauncher.ShellResult(0, "") }
        RuntimeTransport.setEventFileOwnerUidForTest(12000)
        RuntimeTransport.resetWriteStatsForTest()
    }

    @After
    fun tearDown() {
        RuntimeTransport.cancel { RootAppProcessLauncher.ShellResult(0, "") }
        RuntimeTransport.setEventFileOwnerUidForTest(null)
        RuntimeTransport.resetWriteStatsForTest()
    }

    @Test
    fun defaultClosedTransportReportsUnavailable() {
        RuntimeTransport.record(
            "runtime",
            "dpis_log",
            "com.example.app",
            "target app matched: package=com.example.app",
        )

        val status = RuntimeTransport.statusForTest()

        assertFalse(status.available)
        assertTrue(status.message.contains("not started"))
    }

    @Test
    fun startUsesWriterUidForLocalEventFile() {
        RuntimeTransport.setEventFileOwnerUidForTest(12000)
        val commands = ArrayList<String>()
        val shell = RuntimeTransport.ShellRunner { command ->
            commands.add(command)
            RootAppProcessLauncher.ShellResult(0, "")
        }
        try {
            val status = RuntimeTransport.start("com.example.target", shell)

            assertTrue(status.available)
            assertEquals(1, commands.size)
            assertTrue(commands[0].contains("chown 12000 "))
            assertFalse(commands[0].contains("com.example.target"))
            assertFalse(commands[0].contains("awk"))
            assertTrue(commands[0].contains(": > '"))
        } finally {
            RuntimeTransport.cancel { RootAppProcessLauncher.ShellResult(0, "") }
        }
    }

    @Test
    fun queuedCancellationDetachesImmediatelyAndCleansOnlyTheOldSession() {
        val shell = FakeShell("")
        val old = RuntimeTransport.start("com.example.old", shell::run)
        val cleanup = ArrayDeque<Runnable>()
        shell.commands.clear()
        RuntimeTransport.cancel(old, shell::run) { cleanup.addLast(it) }
        assertFalse(RuntimeTransport.statusForTest().available)
        assertTrue(shell.commands.isEmpty())

        val replacement = RuntimeTransport.start("com.example.new", shell::run)
        shell.commands.clear()
        cleanup.removeFirst().run()
        assertTrue(shell.commands.single().contains(old.path))
        assertFalse(shell.commands.single().contains(replacement.path))
        assertEquals(replacement.path, RuntimeTransport.statusForTest().path)
    }

    @Test
    fun aNewCaptureKeepsItsFileAndAdvertisementsDuringCancellationCleanup() {
        assertReplacementSurvivesCleanup(snapshot = false)
    }

    @Test
    fun aNewCaptureKeepsItsFileAndAdvertisementsDuringSnapshotCleanup() {
        assertReplacementSurvivesCleanup(snapshot = true)
    }

    private fun assertReplacementSurvivesCleanup(snapshot: Boolean) {
        val ownershipChecked = CountDownLatch(1)
        val releaseCleanup = CountDownLatch(1)
        val publishing = CountDownLatch(1)
        val started = CountDownLatch(1)
        val marker = AtomicReference("")
        val property = AtomicReference("")
        val eventFiles = ConcurrentHashMap.newKeySet<String>()
        val shell = RuntimeTransport.ShellRunner { command ->
            if (command.startsWith("mkdir ")) {
                val path = command.substringAfter("printf %s '").substringBefore("'")
                eventFiles.add(path)
                marker.set(path)
                property.set(command.substringBeforeLast("'").substringAfterLast("'"))
                if (ownershipChecked.count == 0L) publishing.countDown()
            } else if ("rm -f " in command) {
                eventFiles.remove(command.substringAfter("rm -f '").substringBefore("'"))
                val ownsMarker = "= '${marker.get()}'" in command
                val ownsProperty = "= '${property.get()}'" in command
                ownershipChecked.countDown()
                check(releaseCleanup.await(5, TimeUnit.SECONDS))
                assertTrue("cleanup must check both session identifiers", ownsMarker && ownsProperty)
                marker.set("")
                property.set("")
            }
            RootAppProcessLauncher.ShellResult(0, "")
        }
        val workers = Executors.newFixedThreadPool(2)
        try {
            val old = RuntimeTransport.start("com.example.old", shell)
            val cleanup = if (snapshot) {
                workers.submit { assertTrue(RuntimeTransport.stopSnapshot(old, shell).available) }
            } else {
                val queued = ArrayDeque<Runnable>()
                RuntimeTransport.cancel(old, shell) { queued.addLast(it) }
                workers.submit(queued.removeFirst())
            }
            assertTrue(ownershipChecked.await(5, TimeUnit.SECONDS))
            assertFalse(RuntimeTransport.statusForTest().available)
            assertFalse(old.path in eventFiles)
            val next = workers.submit<RuntimeTransport.Status> {
                started.countDown()
                RuntimeTransport.start("com.example.new", shell)
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertFalse(publishing.await(150, TimeUnit.MILLISECONDS))
            releaseCleanup.countDown()
            cleanup.get(5, TimeUnit.SECONDS)
            val replacement = next.get(5, TimeUnit.SECONDS)
            assertTrue(replacement.available)
            assertEquals(setOf(replacement.path), eventFiles)
            assertEquals(replacement.path, RuntimeTransport.statusForTest().path)
            assertEquals(replacement.path, marker.get())
            assertEquals(RuntimeTransport.activeCorrelationId(), property.get())
        } finally {
            releaseCleanup.countDown()
            workers.shutdown()
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun lateCancellationCannotDetachAReplacementSession() {
        val shell = FakeShell("")
        val old = RuntimeTransport.start("com.example.old", shell::run)
        val replacement = RuntimeTransport.start("com.example.new", shell::run)
        RuntimeTransport.cancel(old, shell::run) { error("Unexpected replacement cleanup") }
        assertEquals(replacement.path, RuntimeTransport.statusForTest().path)
    }

    @Test
    fun lateSnapshotCannotReadOrRemoveAReplacementSession() {
        val shell = FakeShell("")
        val old = RuntimeTransport.start("com.example.old", shell::run)
        val replacement = RuntimeTransport.start("com.example.new", shell::run)
        shell.commands.clear()

        val stale = RuntimeTransport.stopSnapshot(old, shell::run)

        assertFalse(stale.available)
        assertTrue(shell.commands.isEmpty())
        assertEquals(replacement.path, RuntimeTransport.statusForTest().path)
        assertTrue(RuntimeTransport.stopSnapshot(replacement, shell::run).available)
    }

    @Test
    fun invalidStartDoesNotDiscardAnActiveSession() {
        val shell = FakeShell("")
        val started = RuntimeTransport.start("com.example.app", shell::run)
        assertTrue(started.available)
        val activeId = RuntimeTransport.activeCorrelationId()

        val rejected = RuntimeTransport.start(" ", shell::run)

        assertFalse(rejected.available)
        assertTrue(RuntimeTransport.statusForTest().available)
        assertEquals(activeId, RuntimeTransport.activeCorrelationId())
        RuntimeTransport.cancel(shell::run)
    }

    @Test
    fun startRejectsMissingTargetPackageBeforeShellSetup() {
        val shellCalls = AtomicInteger()
        listOf<String?>(null, " ").forEach { packageName ->
            val status = RuntimeTransport.start(packageName) {
                shellCalls.incrementAndGet()
                RootAppProcessLauncher.ShellResult(0, "")
            }

            assertFalse(status.available)
            assertTrue(status.message.contains("target package is missing"))
        }
        assertEquals(0, shellCalls.get())
    }

    @Test
    fun startFailureReturnsUnavailableStatus() {
        val status = RuntimeTransport.start("com.example.app") {
            RootAppProcessLauncher.ShellResult(1, "permission denied")
        }

        assertFalse(status.available)
        assertTrue(status.message.contains("permission denied"))
    }

    @Test
    fun enabledTransportCommandsCreateMarkerAndReadEvents() {
        val shell = FakeShell(
            "{\"timestampMillis\":1700000000100," +
                    "\"displayTime\":\"11-14 22:13:20.100\", " +
                    "\"source\":\"runtime-transport\", " +
                    "\"category\":\"runtime\", " +
                    "\"route\":\"font\", " +
                    "\"routeName\":\"textview_sp_rewrite\", " +
                    "\"stage\":\"dpis_log\", " +
                    "\"package\":\"com.example.app\", " +
                    "\"message\":\"target app matched: package=com.example.app\"}\n",
        )

        val status = RuntimeTransport.start("com.example.app", shell::run)
        val snapshot = RuntimeTransport.stopSnapshot(status, shell::run)

        assertTrue(status.available)
        assertTrue(shell.commands[0].contains("chown 12000"))
        assertTrue(shell.commands[0].contains("chmod 600"))
        assertTrue(shell.commands[0].contains("active-session"))
        assertTrue(snapshot.available)
        assertTrue(snapshot.events[0].orEmpty().contains("source=runtime-transport"))
        assertTrue(snapshot.events[0].orEmpty().contains("route=font"))
        assertTrue(snapshot.events[0].orEmpty().contains("routeName=textview_sp_rewrite"))
        assertTrue(snapshot.events[0].orEmpty().contains("stage=dpis_log"))
        assertTrue(snapshot.fileBytes > 0L)
        assertTrue(snapshot.fileLines >= 1L)
        assertTrue(snapshot.parsedEventCount == 1)
        assertFalse(snapshot.exportTruncated)
    }

    @Test
    fun activeSessionDiscoveryReportsLocalSession() {
        val shell = FakeShell("")
        RuntimeTransport.start("com.example.app", shell::run)

        assertTrue(RuntimeTransport.activeSessionDiscoveryDetail().contains("source=local-session"))
        assertTrue(RuntimeTransport.activeCorrelationId().matches("[0-9a-fA-F-]{36}".toRegex()))
    }

    @Test
    fun stopSnapshotFlushesAcceptedWritesBeforeReadingAndDeletingFile() {
        val eventPath = Files.createTempFile("dpis-runtime-stop-", ".jsonl")
        RuntimeTransport.installLocalSessionForTest(eventPath.toString())
        val shell = RuntimeTransport.ShellRunner { command ->
            if (command.startsWith("wc -c")) {
                val content = Files.readString(eventPath, StandardCharsets.UTF_8)
                RootAppProcessLauncher.ShellResult(
                    0,
                    "${content.toByteArray(StandardCharsets.UTF_8).size} $eventPath\n" +
                        "${content.lineSequence().count { it.isNotEmpty() }} $eventPath\n",
                )
            } else if (command.startsWith("cat ")) {
                val content = Files.readString(eventPath, StandardCharsets.UTF_8)
                Files.deleteIfExists(eventPath)
                RootAppProcessLauncher.ShellResult(0, content)
            } else {
                RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        RuntimeTransport.record(
            "runtime",
            "probe",
            "com.example.app",
            "accepted before stop",
        )
        val snapshot = RuntimeTransport.stopSnapshot(RuntimeTransport.statusForTest(), shell)

        assertTrue(snapshot.available)
        assertTrue(snapshot.events.single().orEmpty().contains("accepted before stop"))
        assertFalse(Files.exists(eventPath))
    }

    @Test
    fun legacyTransportEventsRemainReadableWhenOptionalCorrelationFieldsAreAbsent() {
        val shell = FakeShell(
            "{\"timestampMillis\":1700000000100,\"displayTime\":\"11-14 22:13:20.100\", " +
                    "\"source\":\"runtime-transport\",\"category\":\"runtime\", " +
                    "\"route\":\"font\",\"stage\":\"event\", " +
                    "\"package\":\"com.example.app\",\"message\":\"legacy\"}\n",
        )
        RuntimeTransport.start("com.example.app", shell::run)

        val snapshot = RuntimeTransport.peekSnapshot(shell::run)

        assertTrue(snapshot.available)
        assertTrue(snapshot.events.single().orEmpty().contains("message=legacy"))
        assertFalse(snapshot.events.single().orEmpty().contains("sessionId="))
    }

    @Test
    fun transportStateDiagnosticBudgetResetsForNewCapture() {
        val bridgeLines = ArrayList<String>()
        RuntimeBridgeEvents.setBridgeSink { bridgeLines.add(it) }
        val shell = RuntimeTransport.ShellRunner { RootAppProcessLauncher.ShellResult(0, "") }
        try {
            assertTrue(RuntimeTransport.start("com.example.app", shell).available)
            repeat(16) { index ->
                RuntimeTransport.emitTransportStateForTest(
                    "event-$index",
                    "write-failure",
                    "error=$index",
                )
            }
            assertEquals(16, bridgeLines.size)
            RuntimeTransport.emitTransportStateForTest("overflow-event", "write-failure", "")
            assertEquals(16, bridgeLines.size)

            assertTrue(RuntimeTransport.start("com.example.app", shell).available)
            RuntimeTransport.emitTransportStateForTest("new-session-event", "write-success", "")

            assertEquals(17, bridgeLines.size)
            assertTrue(bridgeLines.last().contains("eventPath=new-session-event"))
        } finally {
            RuntimeBridgeEvents.setBridgeSink(null)
        }
    }

    @Test
    fun remoteAdvertisementPrefersPropertyIdentityAndNeverQueuesEventWrites() {
        val sessionId = "11111111-1111-1111-1111-111111111111"
        val markerSessionId = "33333333-3333-3333-3333-333333333333"
        RuntimeTransport.installRemoteAdvertisementForTest(
            readMarkerPath = {
                "/data/local/tmp/dpis-feedback-diagnostic/$markerSessionId-runtime-events.jsonl"
            },
            readPropertySessionId = { sessionId },
            nowNanos = { 1_000L },
        )

        assertTrue(RuntimeTransport.activeSessionDiscoveryDetail().contains("available=true"))
        assertTrue(RuntimeTransport.activeSessionDiscoveryDetail().contains("available=true"))
        assertTrue(RuntimeTransport.isCaptureActive)
        assertEquals(sessionId, RuntimeTransport.activeCorrelationId())
        assertTrue(RuntimeTransport.activeSessionDiscoveryDetail().contains("propertyVisible=true"))
        assertTrue(RuntimeTransport.activeSessionDiscoveryDetail().contains("markerVisible=true"))

        RuntimeTransport.record("runtime", "probe", "com.example.app", "must stay in bridge")
        RuntimeTransport.flushForTest()

        assertEquals(0L, RuntimeTransport.writeStats().enqueueCount)
    }

    @Test
    fun markerAdvertisementProvidesCaptureIdentityWhenPropertyIsUnavailable() {
        val sessionId = "22222222-2222-2222-2222-222222222222"
        RuntimeTransport.installRemoteAdvertisementForTest(
            readMarkerPath = { "/data/local/tmp/dpis-feedback-diagnostic/$sessionId-runtime-events.jsonl" },
            readPropertySessionId = { "" },
            nowNanos = { 1_000L },
        )

        assertTrue(RuntimeTransport.isCaptureActive)
        assertEquals(sessionId, RuntimeTransport.activeCorrelationId())
        assertTrue(RuntimeTransport.activeSessionDiscoveryDetail().contains("markerVisible=true"))
    }




    @Test
    fun remoteAdvertisementRefreshesWhenMonotonicClockMovesBackwards() {
        val sessionId = "44444444-4444-4444-4444-444444444444"
        var markerPath = "/data/local/tmp/dpis-feedback-diagnostic/$sessionId-runtime-events.jsonl"
        var nowNanos = 10_000L
        RuntimeTransport.installRemoteAdvertisementForTest(
            readMarkerPath = { markerPath },
            readPropertySessionId = { "" },
            nowNanos = { nowNanos },
        )

        assertTrue(RuntimeTransport.isCaptureActive)
        markerPath = ""
        nowNanos = 9_000L

        assertFalse(RuntimeTransport.isCaptureActive)
    }

    @Test
    fun concurrentRemoteDiscoveryWaitsForCompleteAdvertisementRefresh() {
        val sessionId = "55555555-5555-5555-5555-555555555555"
        val readStarted = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val secondAttemptedDiscovery = CountDownLatch(1)
        val discoveryAttempts = AtomicInteger()
        val firstDone = CountDownLatch(1)
        val secondDone = CountDownLatch(1)
        val markerReads = AtomicInteger()
        val propertyReads = AtomicInteger()
        val firstResult = AtomicReference<Boolean>()
        val secondResult = AtomicReference<Boolean>()
        RuntimeTransport.installRemoteAdvertisementForTest(
            readMarkerPath = {
                markerReads.incrementAndGet()
                readStarted.countDown()
                check(releaseRead.await(5, TimeUnit.SECONDS))
                "/data/local/tmp/dpis-feedback-diagnostic/$sessionId-runtime-events.jsonl"
            },
            readPropertySessionId = {
                propertyReads.incrementAndGet()
                ""
            },
            nowNanos = { 1_000L },
            beforeRemoteRefreshLock = {
                if (discoveryAttempts.incrementAndGet() == 2) {
                    secondAttemptedDiscovery.countDown()
                }
            },
        )

        val first = Thread {
            try {
                firstResult.set(RuntimeTransport.isCaptureActive)
            } finally {
                firstDone.countDown()
            }
        }
        val second = Thread {
            try {
                secondResult.set(RuntimeTransport.isCaptureActive)
            } finally {
                secondDone.countDown()
            }
        }
        first.start()
        try {
            assertTrue(readStarted.await(2, TimeUnit.SECONDS))
            second.start()
            // The first refresh owns the in-flight state while its reader is blocked.
            // This latch is signalled only after the second caller has entered
            // discovery and reached the refresh boundary, so releasing the reader
            // cannot let the old implementation skip the concurrent-refresh schedule.
            assertTrue(secondAttemptedDiscovery.await(2, TimeUnit.SECONDS))
        } finally {
            releaseRead.countDown()
        }

        assertTrue(firstDone.await(2, TimeUnit.SECONDS))
        assertTrue(secondDone.await(2, TimeUnit.SECONDS))
        assertTrue(firstResult.get() == true)
        assertTrue(secondResult.get() == true)
        assertEquals(1, markerReads.get())
        assertEquals(1, propertyReads.get())
    }

    @Test
    fun concurrentRemoteDiscoveryReturnsAfterBoundedWaitWhenRefreshStalls() {
        val sessionId = "77777777-7777-7777-7777-777777777777"
        val readStarted = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val secondAttemptedDiscovery = CountDownLatch(1)
        val firstDone = CountDownLatch(1)
        val secondDone = CountDownLatch(1)
        val attempts = AtomicInteger()
        val firstResult = AtomicReference<Boolean>()
        val secondResult = AtomicReference<Boolean>()
        RuntimeTransport.installRemoteAdvertisementForTest(
            readMarkerPath = {
                readStarted.countDown()
                check(releaseRead.await(5, TimeUnit.SECONDS))
                "/data/local/tmp/dpis-feedback-diagnostic/$sessionId-runtime-events.jsonl"
            },
            readPropertySessionId = { "" },
            nowNanos = { 1_000L },
            beforeRemoteRefreshLock = {
                if (attempts.incrementAndGet() == 2) secondAttemptedDiscovery.countDown()
            },
        )
        val first = Thread {
            try {
                firstResult.set(RuntimeTransport.isCaptureActive)
            } finally {
                firstDone.countDown()
            }
        }
        val second = Thread {
            try {
                secondResult.set(RuntimeTransport.isCaptureActive)
            } finally {
                secondDone.countDown()
            }
        }
        first.start()
        try {
            assertTrue(readStarted.await(2, TimeUnit.SECONDS))
            second.start()
            assertTrue(secondAttemptedDiscovery.await(2, TimeUnit.SECONDS))
            assertTrue(secondDone.await(2, TimeUnit.SECONDS))
            assertEquals(false, secondResult.get())
        } finally {
            releaseRead.countDown()
        }
        assertTrue(firstDone.await(2, TimeUnit.SECONDS))
        assertTrue(firstResult.get() == true)
    }

    @Test
    fun blockedRemoteReaderDoesNotHoldRemoteStateLock() {
        val eventPath = Files.createTempFile("dpis-runtime-lock-free-", ".jsonl")
        val sessionId = "66666666-6666-6666-6666-666666666666"
        val readStarted = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val readDone = CountDownLatch(1)
        val resetDone = CountDownLatch(1)
        RuntimeTransport.installRemoteAdvertisementForTest(
            readMarkerPath = {
                readStarted.countDown()
                check(releaseRead.await(5, TimeUnit.SECONDS))
                "/data/local/tmp/dpis-feedback-diagnostic/$sessionId-runtime-events.jsonl"
            },
            readPropertySessionId = { "" },
            nowNanos = { 1_000L },
        )
        val reader = Thread {
            try {
                RuntimeTransport.isCaptureActive
            } finally {
                readDone.countDown()
            }
        }
        val resetter = Thread {
            try {
                RuntimeTransport.installLocalSessionForTest(eventPath.toString())
            } finally {
                resetDone.countDown()
            }
        }
        reader.start()
        try {
            assertTrue(readStarted.await(2, TimeUnit.SECONDS))
            resetter.start()
            assertTrue("state reset blocked by remote reader", resetDone.await(2, TimeUnit.SECONDS))
        } finally {
            releaseRead.countDown()
            readDone.await(2, TimeUnit.SECONDS)
            resetDone.await(2, TimeUnit.SECONDS)
            RuntimeTransport.cancel { RootAppProcessLauncher.ShellResult(0, "") }
            Files.deleteIfExists(eventPath)
        }
    }

    @Test
    fun sessionSwitchWritesOnlyToTheCurrentEventFile() {
        val firstPath = Files.createTempFile("dpis-runtime-first-", ".jsonl")
        val secondPath = Files.createTempFile("dpis-runtime-second-", ".jsonl")
        try {
            RuntimeTransport.installLocalSessionForTest(firstPath.toString())
            RuntimeTransport.record(
                "runtime",
                "probe",
                "com.example.app",
                "first session",
            )

            RuntimeTransport.installLocalSessionForTest(secondPath.toString())
            RuntimeTransport.record(
                "runtime",
                "probe",
                "com.example.app",
                "second session",
            )
            RuntimeTransport.flushForTest()

            val firstContent = Files.readString(firstPath, StandardCharsets.UTF_8)
            val secondContent = Files.readString(secondPath, StandardCharsets.UTF_8)
            assertTrue(firstContent.contains("first session"))
            assertFalse(firstContent.contains("second session"))
            assertTrue(secondContent.contains("second session"))
            assertFalse(secondContent.contains("first session"))
        } finally {
            Files.deleteIfExists(firstPath)
            Files.deleteIfExists(secondPath)
        }
    }


    @Test
    fun appendRejectedAfterCloseRetainsFailureAccounting() {
        val eventPath = Files.createTempFile("dpis-runtime-close-race-", ".jsonl")
        val appendStarted = CountDownLatch(1)
        val allowAppend = CountDownLatch(1)
        val bridgeLines = ArrayList<String>()
        RuntimeBridgeEvents.setBridgeSink { bridgeLines.add(it) }
        RuntimeTransport.setAppendAttemptHookForTest {
            appendStarted.countDown()
            allowAppend.await()
        }
        try {
            RuntimeTransport.installLocalSessionForTest(eventPath.toString())
            RuntimeTransport.record("runtime", "probe", "com.example.app", "close race")
            assertTrue(appendStarted.await(2L, TimeUnit.SECONDS))
            RuntimeTransport.cancel { RootAppProcessLauncher.ShellResult(0, "") }
            allowAppend.countDown()
            RuntimeTransport.flushForTest()

            assertEquals(1L, RuntimeTransport.writeStats().writeFailure)
            assertTrue(bridgeLines.any { it.contains("state=write-failure") })
        } finally {
            RuntimeTransport.setAppendAttemptHookForTest(null)
            allowAppend.countDown()
            RuntimeBridgeEvents.setBridgeSink(null)
            Files.deleteIfExists(eventPath)
        }
    }

    @Test
    fun stopSnapshotCloseGatePreventsConcurrentRecordFromRecreatingFile() {
        val eventPath = Files.createTempFile("dpis-runtime-close-", ".jsonl")
        val cleanupEntered = CountDownLatch(1)
        val allowCleanup = CountDownLatch(1)
        try {
            RuntimeTransport.installLocalSessionForTest(eventPath.toString())
            val owner = RuntimeTransport.statusForTest()
            val snapshotThread = Thread {
                RuntimeTransport.stopSnapshot(owner) { command ->
                    if (command.contains("; rm -f")) {
                        cleanupEntered.countDown()
                        allowCleanup.await(2L, TimeUnit.SECONDS)
                        Files.deleteIfExists(eventPath)
                    }
                    RootAppProcessLauncher.ShellResult(
                        0,
                        if (command.startsWith("wc -c")) {
                            "0 ${eventPath}\n0 ${eventPath}\n"
                        } else {
                            ""
                        },
                    )
                }
            }
            snapshotThread.start()

            assertTrue(cleanupEntered.await(2L, TimeUnit.SECONDS))
            RuntimeTransport.record(
                "runtime",
                "probe",
                "com.example.app",
                "must not recreate after close",
            )
            RuntimeTransport.flushForTest()
            allowCleanup.countDown()
            snapshotThread.join(2_000L)

            assertFalse(snapshotThread.isAlive)
            assertFalse(Files.exists(eventPath))
        } finally {
            allowCleanup.countDown()
            Files.deleteIfExists(eventPath)
        }
    }

    @Test
    fun stopSnapshotReportsExportLimitWhenFileMetricsExceedLimit() {
        val event = "{\"timestampMillis\":1700000000100,\"message\":\"kept\"}\n"
        val shell = RuntimeTransport.ShellRunner { command ->
            when {
                command.startsWith("wc -c") -> RootAppProcessLauncher.ShellResult(
                    0,
                    "262145 /data/local/tmp/event\n1 /data/local/tmp/event\n",
                )
                command.startsWith("cat ") -> RootAppProcessLauncher.ShellResult(0, event)
                else -> RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        val owner = RuntimeTransport.start("com.example.app", shell)
        val snapshot = RuntimeTransport.stopSnapshot(owner, shell)

        assertTrue(snapshot.available)
        assertTrue(snapshot.exportTruncated)
        assertEquals(256L * 1024L, snapshot.exportLimitBytes)
        assertEquals(1, snapshot.parsedEventCount)
    }

    private class FakeShell(private val readOutput: String) {
        val commands = ArrayList<String>()

        fun run(command: String): RootAppProcessLauncher.ShellResult {
            commands += command
            return if (command.startsWith("cat ")) {
                RootAppProcessLauncher.ShellResult(0, readOutput)
            } else if (command.startsWith("wc -c ")) {
                RootAppProcessLauncher.ShellResult(0, "${readOutput.toByteArray().size} /data/local/tmp/event\n1 /data/local/tmp/event\n")
            } else {
                RootAppProcessLauncher.ShellResult(0, "")
            }
        }
    }
}
