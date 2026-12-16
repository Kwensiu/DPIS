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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RuntimeTransportTest {
    @Before
    fun setUp() {
        RuntimeTransport.cancel { RootAppProcessLauncher.ShellResult(0, "") }
        RuntimeTransport.resetWriteStatsForTest()
    }

    @After
    fun tearDown() {
        RuntimeTransport.cancel { RootAppProcessLauncher.ShellResult(0, "") }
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
        val snapshot = RuntimeTransport.stopSnapshot(shell::run)

        assertTrue(status.available)
        assertTrue(shell.commands[0].contains("chmod 666"))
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
        val snapshot = RuntimeTransport.stopSnapshot(shell)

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
    fun keepsConnectedSessionWhenDiscoverySourcesTemporarilyDisappear() {
        val eventPath = Files.createTempFile("dpis-runtime-", ".jsonl")
        try {
            RuntimeTransport.installRemoteSessionForTest(eventPath.toString())

            RuntimeTransport.record(
                "runtime",
                "probe",
                "com.example.app",
                "probe survived discovery gap",
            )
            RuntimeTransport.flushForTest()

            val content = Files.readString(eventPath, StandardCharsets.UTF_8)
            assertTrue(content.contains("probe survived discovery gap"))
            val stats = RuntimeTransport.writeStats()
            assertTrue(stats.enqueueCount > 0L)
            assertTrue(stats.writeAttempt > 0L)
            assertTrue(stats.writeSuccess > 0L)
            assertEquals(0L, stats.writeFailure)
        } finally {
            Files.deleteIfExists(eventPath)
        }
    }

    @Test
    fun stopsWritingWhenConnectedEventFileIsDeleted() {
        val eventPath = Files.createTempFile("dpis-runtime-", ".jsonl")
        try {
            RuntimeTransport.installRemoteSessionForTest(eventPath.toString())
            Files.delete(eventPath)

            RuntimeTransport.record(
                "runtime",
                "probe",
                "com.example.app",
                "must not recreate deleted event file",
            )
            RuntimeTransport.flushForTest()

            assertFalse(Files.exists(eventPath))
            assertFalse(RuntimeTransport.isCaptureActive)
        } finally {
            Files.deleteIfExists(eventPath)
        }
    }

    @Test
    fun dropsRecordWhenEventPathIsNotWritable() {
        // A directory is a deterministic non-file path on every test host.
        // Discovery must reject it before enqueueing, so the writer cannot
        // recreate or mutate an invalid transport destination.
        val eventPath = Files.createTempDirectory("dpis-runtime-failure-")
        try {
            RuntimeTransport.installRemoteSessionForTest(eventPath.toString())
            RuntimeTransport.record(
                "runtime",
                "probe",
                "com.example.app",
                "write must be observable",
            )
            RuntimeTransport.flushForTest()

            val stats = RuntimeTransport.writeStats()
            assertEquals(0L, stats.enqueueCount)
            assertEquals(0L, stats.writeAttempt)
            assertEquals(0L, stats.writeFailure)
            assertEquals(0L, stats.writeSuccess)
        } finally {
            Files.deleteIfExists(eventPath)
        }
    }

    @Test
    fun sessionSwitchWritesOnlyToTheCurrentEventFile() {
        val firstPath = Files.createTempFile("dpis-runtime-first-", ".jsonl")
        val secondPath = Files.createTempFile("dpis-runtime-second-", ".jsonl")
        try {
            RuntimeTransport.installRemoteSessionForTest(firstPath.toString())
            RuntimeTransport.record(
                "runtime",
                "probe",
                "com.example.app",
                "first session",
            )

            RuntimeTransport.installRemoteSessionForTest(secondPath.toString())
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
    fun successfulWriteDiagnosticRetainsSessionAcrossCaptureSwitch() {
        val firstPath = Files.createTempFile("dpis-runtime-first-", ".jsonl")
        val secondPath = Files.createTempFile("dpis-runtime-second-", ".jsonl")
        val firstSessionId = "11111111-1111-1111-1111-111111111111"
        val secondSessionId = "22222222-2222-2222-2222-222222222222"
        val appendFinished = CountDownLatch(1)
        val allowDiagnostic = CountDownLatch(1)
        val bridgeLines = ArrayList<String>()
        RuntimeBridgeEvents.setBridgeSink { bridgeLines.add(it) }
        RuntimeTransport.setAppendSuccessHookForTest {
            appendFinished.countDown()
            var interrupted = false
            while (allowDiagnostic.count != 0L) {
                try {
                    allowDiagnostic.await()
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
            if (interrupted) Thread.currentThread().interrupt()
        }
        try {
            RuntimeTransport.installRemoteSessionForTest(
                firstPath.toString(),
                checkedAtMillis = System.currentTimeMillis(),
                sessionId = firstSessionId,
            )
            RuntimeTransport.record("runtime", "probe", "com.example.app", "first session")

            assertTrue(appendFinished.await(2L, TimeUnit.SECONDS))
            RuntimeTransport.installRemoteSessionForTest(
                secondPath.toString(),
                checkedAtMillis = System.currentTimeMillis(),
                sessionId = secondSessionId,
            )
            allowDiagnostic.countDown()
            RuntimeTransport.flushForTest()

            val success = bridgeLines.single { it.contains("state=write-success") }
            assertTrue(success.contains("eventPath=${firstPath.toString().replace(',', ';')}"))
            assertTrue("success=$success", success.contains("sessionId=$firstSessionId"))
            assertTrue(success.contains("correlationId=$firstSessionId"))
            assertFalse(success.contains(secondSessionId))
        } finally {
            RuntimeTransport.setAppendSuccessHookForTest(null)
            allowDiagnostic.countDown()
            RuntimeBridgeEvents.setBridgeSink(null)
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
            val snapshotThread = Thread {
                RuntimeTransport.stopSnapshot { command ->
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

        RuntimeTransport.start("com.example.app", shell)
        val snapshot = RuntimeTransport.stopSnapshot(shell)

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
