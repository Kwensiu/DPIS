package io.github.kwensiu.dpis.diagnostics.device

import io.github.kwensiu.dpis.root.RootAppProcessLauncher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class PerfettoTraceTest {
    @Test
    fun recordsTheWholeSessionThroughOneFileWriter() {
        val commands = ArrayList<String>()
        val result = PerfettoTrace.start(PerfettoTrace.ShellRunner { command ->
            commands += command
            RootAppProcessLauncher.ShellResult(0, "")
        })

        assertTrue(result.available)
        assertNotNull(result.trace)
        assertTrue(commands.size >= 2)

        val launch = commands[0]
        assertTrue(launch.contains("/system/bin/perfetto --background-wait --txt"))
        assertTrue(launch.contains(" -o '"))
        assertTrue(launch.contains(" > '"))
        assertFalse(launch.contains("nohup"))
        assertFalse(launch.contains("--size"))
        assertFalse(launch.contains("write_into_file"))
        assertFalse(launch.contains("output_path"))
        assertTrue(launch.contains("fill_policy: DISCARD"))
        assertTrue(launch.contains("duration_ms: 40000"))
        assertTrue(launch.contains("size_kb: 524288"))
        assertTrue(launch.contains("atrace_categories: \"view\""))
        assertFalse(launch.contains("atrace_categories: \"binder_driver\""))
        assertFalse(launch.contains("linux.process_stats"))
        assertTrue(launch.contains("android.surfaceflinger.frametimeline"))
        assertTrue(launch.contains("task/task_newtask"))
        assertTrue(launch.contains("task/task_rename"))
    }

    @Test
    fun usesTheSelectedDiagnosisDuration() {
        val commands = ArrayList<String>()
        val result = PerfettoTrace.start(
            shellRunner = PerfettoTrace.ShellRunner { command ->
                commands += command
                RootAppProcessLauncher.ShellResult(0, "")
            },
            durationMs = 15_000L,
        )

        assertTrue(result.available)
        assertTrue(commands[0].contains("duration_ms: 15000"))
    }

    @Test
    fun reportsPerfettoLivenessWithoutStoppingTheTrace() {
        val started = startedWith { command ->
            when {
                command.contains("printf alive") -> RootAppProcessLauncher.ShellResult(0, "alive")
                else -> RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        val trace = started.trace!!
        assertEquals(PerfettoTrace.Liveness.ALIVE, trace.liveness())
        assertTrue(trace.liveness() == PerfettoTrace.Liveness.ALIVE)
    }

    @Test
    fun reportsFinishedWhenPerfettoPidHasExited() {
        val started = startedWith { command ->
            when {
                command.contains("printf alive") -> RootAppProcessLauncher.ShellResult(0, "finished")
                else -> RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        assertEquals(PerfettoTrace.Liveness.FINISHED, started.trace!!.liveness())
    }

    @Test
    fun doesNotTreatMissingPidStateAsFinished() {
        val started = startedWith { command ->
            when {
                command.contains("printf alive") -> RootAppProcessLauncher.ShellResult(0, "unknown")
                else -> RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        assertEquals(PerfettoTrace.Liveness.UNKNOWN, started.trace!!.liveness())
    }

    @Test
    fun rejectsCompletedTraceWithoutFileDestination() {
        val commands = ArrayList<String>()
        val started = PerfettoTrace.start(PerfettoTrace.ShellRunner { command ->
            commands += command
            when {
                command.contains("available:size") -> RootAppProcessLauncher.ShellResult(
                    0,
                    "available:size=3"
                )

                command.contains("| base64") -> RootAppProcessLauncher.ShellResult(0, "YWJj")
                else -> RootAppProcessLauncher.ShellResult(0, "")
            }
        })

        val trace = started.trace!!
        val stopped = trace.stop()
        val exported = trace.consumeStoppedTrace(stopped)

        assertTrue(stopped.available)
        assertFalse(exported.available)
        assertTrue(exported.note.contains("destination unavailable"))
        assertFalse(commands.any { it.contains("| base64") })
    }

    @Test
    fun rejectsLargeCompletedTraceWithoutAllocatingAnInMemoryBuffer() {
        val started = startedWith { command ->
            if (command.contains("available:size")) {
                RootAppProcessLauncher.ShellResult(0, "available:size=241744571")
            } else {
                RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        val exported = started.trace!!.consumeStoppedTrace(
            PerfettoTrace.StopResult.ready(241_744_571L, false, "trace ready"),
        )

        assertFalse(exported.available)
        assertTrue(exported.note.contains("destination unavailable"))
    }

    @Test
    fun exportsTraceIntoDestinationFileWithoutRetainingTraceBytes() {
        val destination = File.createTempFile("dpis-perfetto", ".pftrace")
        val started = PerfettoTrace.start(PerfettoTrace.ShellRunner { command ->
            when {
                command.contains("available:size") -> RootAppProcessLauncher.ShellResult(
                    0,
                    "available:size=3"
                )

                command.contains(" of=") -> {
                    destination.writeText("abc")
                    RootAppProcessLauncher.ShellResult(0, "")
                }
                else -> RootAppProcessLauncher.ShellResult(0, "")
            }
        })

        val trace = started.trace!!
        val exported = trace.consumeStoppedTrace(trace.stop(), destination)

        assertTrue(exported.available)
        assertEquals(destination.absolutePath, exported.traceFilePath)
        assertEquals(0, exported.traceBytes?.size ?: 0)
        assertEquals("abc", destination.readText())
        destination.delete()
    }

    @Test
    fun reportsUnavailableWhenPerfettoLaunchOrReadinessFails() {
        val launchFailure = PerfettoTrace.start(PerfettoTrace.ShellRunner {
            RootAppProcessLauncher.ShellResult(1, "permission denied")
        })
        val readinessFailure = PerfettoTrace.start(object : PerfettoTrace.ShellRunner {
            private var calls = 0

            override fun run(command: String): RootAppProcessLauncher.ShellResult {
                calls++
                return RootAppProcessLauncher.ShellResult(
                    if (calls == 2) 2 else 0,
                    if (calls == 2) "process exited" else "",
                )
            }
        })

        assertFalse(launchFailure.available)
        assertTrue(launchFailure.note.orEmpty().contains("permission denied"))
        assertFalse(readinessFailure.available)
        assertTrue(readinessFailure.note.orEmpty().contains("did not stay running"))
    }

    @Test
    fun stopRejectsMissingOrInvalidTraceSize() {
        val started = startedWith {
            if (it.contains("available:size")) {
                RootAppProcessLauncher.ShellResult(0, "available:size=not-a-number")
            } else {
                RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        val trace = started.trace!!
        val stopped = trace.stop()

        assertFalse(stopped.available)
        assertTrue(stopped.note.contains("size was invalid"))
        assertFalse(trace.stop().available)
    }

    @Test
    fun truncatedTraceIsDiscardedWithoutExportingBytes() {
        val commands = ArrayList<String>()
        val started = startedWith { command ->
            commands += command
            if (command.contains("available:size")) {
                RootAppProcessLauncher.ShellResult(0, "available:size=16777216,truncated=true")
            } else {
                RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        val trace = started.trace!!
        val exported = trace.consumeStoppedTrace(trace.stop())

        assertFalse(exported.available)
        assertTrue(exported.truncated)
        assertEquals(0, exported.traceBytes?.size ?: 0)
        assertTrue(exported.note.contains("failed_size_limit"))
        assertFalse(commands.any { it.startsWith("base64 ") })
    }

    @Test
    fun anUnopenableDestinationStillReleasesTheStoppedTraceAndPreservesTheDirectory() {
        val destination = Files.createTempDirectory("dpis-trace-occupied").toFile()
        try {
            val commands = mutableListOf<String>()
            val trace = checkNotNull(startedWith { command ->
                commands += command
                val output = if ("available:size" in command) "available:size=3" else ""
                RootAppProcessLauncher.ShellResult(0, output)
            }.trace)
            val stopped = trace.stop()
            assertTrue(stopped.available)
            commands.clear()

            assertThrows(IOException::class.java) { trace.consumeStoppedTrace(stopped, destination) }

            assertTrue(destination.isDirectory)
            assertTrue(commands.single().startsWith("rm -f "))
        } finally {
            destination.delete()
        }
    }

    @Test
    fun exportRejectsFailedOrMismatchedRootCopy() {
        val failedDestination = File.createTempFile("dpis-invalid", ".pftrace")
        val mismatchDestination = File.createTempFile("dpis-mismatch", ".pftrace")
        val failed = startedWith { command ->
            when {
                command.contains("available:size") -> RootAppProcessLauncher.ShellResult(
                    0,
                    "available:size=3"
                )

                command.contains(" of=") -> RootAppProcessLauncher.ShellResult(1, "permission denied")
                else -> RootAppProcessLauncher.ShellResult(0, "")
            }
        }
        val mismatch = startedWith { command ->
            when {
                command.contains("available:size") -> RootAppProcessLauncher.ShellResult(
                    0,
                    "available:size=4"
                )

                command.contains(" of=") -> {
                    mismatchDestination.writeText("abc")
                    RootAppProcessLauncher.ShellResult(0, "")
                }
                else -> RootAppProcessLauncher.ShellResult(0, "")
            }
        }

        val failedTrace = failed.trace!!
        val mismatchTrace = mismatch.trace!!
        try {
            assertTrue(
                failedTrace.consumeStoppedTrace(failedTrace.stop(), failedDestination)
                    .note.contains("permission denied")
            )
            assertTrue(
                mismatchTrace.consumeStoppedTrace(mismatchTrace.stop(), mismatchDestination)
                    .note.contains("copied=3")
            )
            assertFalse(failedDestination.exists())
            assertFalse(mismatchDestination.exists())
        } finally {
            failedDestination.delete()
            mismatchDestination.delete()
        }
    }

    private fun startedWith(runner: PerfettoTrace.ShellRunner): PerfettoTrace.StartResult {
        val started = PerfettoTrace.start(runner)
        assertTrue(started.available)
        return started
    }

    /**
     * Pins the `sched` atrace category.
     *
     * `Trace.beginSection` from app code is filed under `sched`. A config without that
     * category still captures `gfx` slices such as `Choreographer`, so a capture looks
     * healthy while every DPIS-authored slice is silently missing. That is exactly what the
     * 2026-11-10 QQ captures showed: 585571 slices, 3019 of them `Choreographer`, and zero
     * `DPIS.*`.
     */
    @Test
    fun configRequestsSchedCategorySoAppTraceSectionsAreCaptured() {
        val config = PerfettoTrace.configForTest(30_000L)

        assertTrue(
            "missing sched category; Trace.beginSection output will be dropped",
            config.contains("atrace_categories: \"sched\""),
        )
    }
}
