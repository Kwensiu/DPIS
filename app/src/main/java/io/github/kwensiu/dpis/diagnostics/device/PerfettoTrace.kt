package io.github.kwensiu.dpis.diagnostics.device

import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.transport.SecureProcessLauncher
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Root-backed Perfetto lifecycle for one feedback diagnostic session.
 * 
 * 
 * The trace is deliberately owned by the diagnostic coordinator rather than
 * by the target app process. Runtime evidence remains target-process-owned;
 * Perfetto provides the system-wide timeline used for later correlation.
 */
internal class PerfettoTrace private constructor(shellRunner: ShellRunner) {
    internal fun interface ShellRunner {
        fun run(command: String): ShellResult

        fun run(command: String, timeoutMs: Long): ShellResult = run(command)
    }

    private val tracePath: String
    private val pidPath: String
    private val errorPath: String
    private val configPath: String
    private val shellRunner: ShellRunner
    private var started = false
    @Volatile
    internal var lastProbe: LivenessProbe? = null

    internal enum class Liveness {
        ALIVE,
        FINISHED,
        UNKNOWN,
    }

    internal data class LivenessProbe(
        val state: Liveness,
        val shellExitCode: Int,
        val elapsedMs: Long,
        val output: String,
    )

    init {
        val id = UUID.randomUUID().toString()
        tracePath = DIRECTORY + "/" + id + ".pftrace"
        pidPath = tracePath + ".pid"
        errorPath = tracePath + ".error"
        configPath = tracePath + ".config"
        this.shellRunner = shellRunner
    }

    fun stop(): StopResult {
        if (!started) {
            return StopResult.unavailable("Perfetto trace was not started")
        }
        started = false
        val result = shellRunner.run(
            ("if [ -s " + quote(pidPath) + " ]; then kill -INT $(cat "
                    + quote(pidPath) + ") 2>/dev/null || true; fi"
                    + "; i=0; while [ \$i -lt 30 ] && [ -s " + quote(pidPath)
                    + " ] && kill -0 $(cat " + quote(pidPath)
                    + ") 2>/dev/null; do i=$((i+1)); sleep 0.1; done"
                    + "; if [ -s " + quote(tracePath) + " ]; then"
                    + " size=$(wc -c < " + quote(tracePath) + ")"
                    + "; if [ \"\$size\" -le " + TRACE_MAX_FILE_BYTES + " ]; then"
                    + " printf 'available:size=%s' \"\$size\";"
                    + " else printf 'available:size=%s,truncated=true' " + TRACE_MAX_FILE_BYTES + "; fi"
                    + "; else printf 'unavailable:error='; cat " + quote(errorPath)
                    + " 2>/dev/null; exit 2; fi"
                    + "; exit $?")
        )
        if (result.code() != 0 || result.output().isBlank()) {
            return StopResult.unavailable(
                "Perfetto trace stop failed: " + compact(result.output())
            )
        }
        val output = result.output().trim { it <= ' ' }
        if (!output.startsWith("available:size=")) {
            return StopResult.unavailable("Perfetto trace unavailable: " + compact(output))
        }
        val sizeText = output.substring("available:size=".length).split(",".toRegex(), limit = 2)
            .toTypedArray()[0]
        try {
            val size = sizeText.trim { it <= ' ' }.toLong()
            val truncated = output.contains("truncated=true")
            return StopResult.ready(
                size, truncated,
                if (truncated)
                    "trace exceeded device-side size limit"
                else
                    "trace ready for diagnostic export"
            )
        } catch (exception: NumberFormatException) {
            return StopResult.unavailable("Perfetto trace size was invalid")
        }
    }

    /**
     * Checks the traced client without sending it a signal. The pid file is
     * created for this trace instance before launch, so a dead recorded pid
     * means the --background-wait client has finished its duration or exited.
     * Missing or unreadable state remains UNKNOWN and must not finish a session.
     */
    fun liveness(): Liveness {
        val startedAt = monotonicTimeMs()
        if (!started) {
            lastProbe = LivenessProbe(Liveness.UNKNOWN, -1, 0L, "not-started")
            return Liveness.UNKNOWN
        }
        val result = shellRunner.run(
            "if [ -s ${quote(pidPath)} ] && kill -0 \$(cat ${quote(pidPath)}) 2>/dev/null; " +
                "then printf alive; else if [ -s ${quote(pidPath)} ]; " +
                "then printf finished; else printf unknown; fi; fi",
            LIVENESS_COMMAND_TIMEOUT_MS,
        )
        val output = result.output().trim().replace(Regex("\\s+"), " ").take(LIVENESS_OUTPUT_LIMIT)
        val state = if (result.code() != 0) {
            Liveness.UNKNOWN
        } else when (output) {
            "alive" -> Liveness.ALIVE
            "finished" -> Liveness.FINISHED
            else -> Liveness.UNKNOWN
        }
        lastProbe = LivenessProbe(
            state,
            result.code(),
            monotonicTimeMs() - startedAt,
            output,
        )
        return state
    }

    fun discard() {
        if (!started) {
            return
        }
        started = false
        shellRunner.run(
            ("if [ -s " + quote(pidPath) + " ]; then kill -TERM $(cat "
                    + quote(pidPath) + ") 2>/dev/null || true; fi"
                    + "; rm -f " + quote(tracePath) + " " + quote(pidPath)
                    + " " + quote(errorPath) + " " + quote(configPath))
        )
    }

    /**
     * Transfers the completed trace into the app process, then removes root-owned temporary
     * files. The trace only exists on-device until its diagnostic ZIP is assembled.
     */
    fun consumeStoppedTrace(stoppedTrace: StopResult?, destination: File? = null): StopResult {
        if (stoppedTrace == null || !stoppedTrace.available) {
            return if (stoppedTrace != null)
                stoppedTrace
            else
                StopResult.unavailable("Perfetto trace was not stopped")
        }
        if (stoppedTrace.truncated) {
            discardCompletedTrace()
            return StopResult.unavailable(
                stoppedTrace.sizeBytes, true,
                "trace_export_status=failed_size_limit; trace exceeded device-side size limit and was not exported"
            )
        }
        if (destination == null) {
            discardCompletedTrace()
            return StopResult.unavailable(
                stoppedTrace.sizeBytes,
                false,
                "Perfetto trace export destination unavailable",
            )
        }
        destination.parentFile?.mkdirs()
        FileOutputStream(destination).use { }
        var exported = false
        try {
            if (Thread.currentThread().isInterrupted) {
                return StopResult.unavailable("cancelled")
            }
            val result = shellRunner.run(
                "dd if=${quote(tracePath)} of=${quote(destination.absolutePath)} " +
                    "bs=8M conv=notrunc 2>/dev/null",
                TRACE_TRANSFER_COMMAND_TIMEOUT_MS,
            )
            if (result.code() != 0 || destination.length() != stoppedTrace.sizeBytes) {
                return StopResult.unavailable(
                    "Perfetto trace export failed: " + compact(result.output()) +
                        " (copied=${destination.length()}, expected=${stoppedTrace.sizeBytes})",
                )
            }
            exported = true
            return StopResult.ready(
                stoppedTrace.sizeBytes, false, ByteArray(0), destination.absolutePath,
                "trace exported with diagnostic package"
            )
        } catch (exception: IllegalArgumentException) {
            return StopResult.unavailable("Perfetto trace export was invalid")
        } finally {
            if (destination != null && !exported) {
                destination.delete()
            }
            shellRunner.run(removeTraceFilesCommand())
        }
    }

    private fun removeTraceFilesCommand(): String {
        return "rm -f " + quote(tracePath) + " " + quote(pidPath) + " " +
                quote(errorPath) + " " + quote(configPath)
    }

    private fun discardCompletedTrace() {
        shellRunner.run(
            ("rm -f " + quote(tracePath) + " " + quote(pidPath)
                    + " " + quote(errorPath) + " " + quote(configPath))
        )
    }

    internal class StartResult private constructor(
        @JvmField val available: Boolean,
        @JvmField val note: String?,
        @JvmField val trace: PerfettoTrace?
    ) {
        companion object {
            fun ready(trace: PerfettoTrace?): StartResult {
                return StartResult(true, "", trace)
            }

            fun unavailable(note: String?): StartResult {
                return StartResult(false, note, null)
            }
        }
    }

    internal class StopResult private constructor(
        @JvmField val available: Boolean,
        sizeBytes: Long,
        @JvmField val truncated: Boolean,
        traceBytes: ByteArray?,
        traceFilePath: String?,
        note: String?
    ) {
        @JvmField
        val sizeBytes: Long
        @JvmField
        val traceBytes: ByteArray?
        @JvmField
        val traceFilePath: String?

        @JvmField
        val note: String

        init {
            this.sizeBytes = max(0L, sizeBytes)
            this.traceBytes = if (traceBytes != null) traceBytes.clone() else ByteArray(0)
            this.traceFilePath = traceFilePath
            this.note = if (note != null) note else ""
        }

        companion object {
            fun ready(sizeBytes: Long, truncated: Boolean, note: String?): StopResult {
                return ready(sizeBytes, truncated, ByteArray(0), null, note)
            }

            fun ready(
                sizeBytes: Long,
                truncated: Boolean,
                traceBytes: ByteArray?,
                traceFilePath: String?,
                note: String?
            ): StopResult {
                return StopResult(true, sizeBytes, truncated, traceBytes, traceFilePath, note)
            }

            @JvmStatic
            fun unavailable(note: String?): StopResult {
                return unavailable(0L, false, note)
            }

            fun unavailable(sizeBytes: Long, truncated: Boolean, note: String?): StopResult {
                return StopResult(false, sizeBytes, truncated, ByteArray(0), null, note)
            }
        }
    }

    companion object {
        private const val DIRECTORY = "/data/local/tmp/dpis-feedback-diagnostic"
        const val MAX_CAPTURE_DURATION_MS = 86_400_000L
        // Keep the default capture at 40s while leaving headroom for the
        // expanded diagnostic categories and ftrace events.
        const val SAFE_CAPTURE_DURATION_MS = 40_000L
        private const val TRACE_BUFFER_KB = 512L * 1024L
        private const val TRACE_MAX_FILE_BYTES = 512L * 1024L * 1024L

        // A single bounded root copy avoids many large shell/IPC round trips.
        private const val TRACE_TRANSFER_COMMAND_TIMEOUT_MS = 30_000L
        private const val GENERAL_COMMAND_TIMEOUT_MS = 120_000L
        private const val LIVENESS_COMMAND_TIMEOUT_MS = 3_000L
        private const val READER_JOIN_TIMEOUT_MS = 500L
        private const val LIVENESS_OUTPUT_LIMIT = 120

        private fun monotonicTimeMs(): Long = System.nanoTime() / 1_000_000L

        @JvmStatic
        @JvmOverloads
        fun start(
            shellRunner: ShellRunner? = null,
            durationMs: Long = SAFE_CAPTURE_DURATION_MS,
        ): StartResult {
            val trace =
                PerfettoTrace(
                    if (shellRunner != null)
                        shellRunner
                    else object : ShellRunner {
                        override fun run(command: String): ShellResult {
                            return runSuCommand(command, GENERAL_COMMAND_TIMEOUT_MS)
                        }

                        override fun run(command: String, timeoutMs: Long): ShellResult {
                            return runSuCommand(command, timeoutMs)
                        }
                    })
            val result = trace.shellRunner.run(
                ("mkdir -p " + quote(DIRECTORY)
                        + " && rm -f " + quote(trace.tracePath)
                        + " " + quote(trace.pidPath)
                        + " " + quote(trace.errorPath)
                        + " " + quote(trace.configPath)
                        + " && printf %s " + quote(config(durationMs))
                        + " > " + quote(trace.configPath)
                        // The perfetto client writes -o. write_into_file is owned by
                        // traced and exits immediately when that daemon cannot create
                        // the output under /data/local/tmp.
                        + " && /system/bin/perfetto --background-wait --txt -c "
                        + quote(trace.configPath)
                        + " -o " + quote(trace.tracePath)
                        + " > " + quote(trace.pidPath)
                        + " 2>" + quote(trace.errorPath))
            )
            if (result.code() != 0) {
                return StartResult.unavailable(compact(result.output()))
            }
            val readiness = trace.shellRunner.run(
                ("if [ -s " + quote(trace.pidPath) + " ]"
                        + " && kill -0 $(cat " + quote(trace.pidPath) + ") 2>/dev/null; then"
                        + " exit 0; else cat " + quote(trace.errorPath)
                        + " 2>/dev/null; exit 2; fi")
            )
            if (readiness.code() != 0) {
                trace.discard()
                return StartResult.unavailable(
                    "Perfetto trace did not stay running: " + compact(readiness.output())
                )
            }
            trace.started = true
            return StartResult.ready(trace)
        }

        internal fun configForTest(durationMs: Long): String = config(durationMs)

        private fun config(durationMs: Long): String {
            val boundedDurationMs = durationMs.coerceIn(1_000L, MAX_CAPTURE_DURATION_MS)
            return ("buffers { size_kb: " + TRACE_BUFFER_KB + " fill_policy: DISCARD }\n"
                    + "duration_ms: " + boundedDurationMs + "\n"
                    + "data_sources { config { name: \"linux.ftrace\" "
                    + "ftrace_config { "
                    + "ftrace_events: \"sched/sched_switch\" "
                    + "ftrace_events: \"sched/sched_wakeup\" "
                    + "ftrace_events: \"sched/sched_waking\" "
                    + "ftrace_events: \"sched/sched_blocked_reason\" "
                    + "ftrace_events: \"sched/sched_process_exit\" "
                    + "ftrace_events: \"sched/sched_process_free\" "
                    + "ftrace_events: \"task/task_newtask\" "
                    + "ftrace_events: \"task/task_rename\" "
                    + "ftrace_events: \"power/cpu_frequency\" "
                    + "ftrace_events: \"power/cpu_idle\" "
                    + "ftrace_events: \"binder/binder_transaction\" "
                    + "ftrace_events: \"binder/binder_transaction_received\" "
                    + "ftrace_events: \"binder/binder_return\" "
                    + "atrace_categories: \"gfx\" "
                    + "atrace_categories: \"input\" "
                    + "atrace_categories: \"app\" "
                    + "atrace_categories: \"view\" "
                    + "atrace_categories: \"wm\" "
                    + "atrace_categories: \"res\" "
                    + "atrace_categories: \"dalvik\" "
                    + "atrace_categories: \"art\" "
                    // Trace.beginSection from app code lands under `sched`. Without this
                    // category every DPIS-authored slice (DensityWriteTrace, the
                    // ResourcesRead sections) is silently dropped from the capture.
                    + "atrace_categories: \"sched\" "
                    + "} } }\n"
                    // Keep the first diagnostic profile focused on scheduler and frame evidence.
                    // If those signals cannot explain a reproduced stall, restore the omitted
                    // view, binder, or process-stats sources based on that concrete evidence.
                    + "data_sources { config { name: \"android.surfaceflinger.frametimeline\" } }\n")
        }

        private fun runSuCommand(command: String?, timeoutMs: Long): ShellResult {
            val process = try {
                SecureProcessLauncher.start("su", "-c", command)
            } catch (exception: Exception) {
                return ShellResult(-1, exception.message)
            }
            val outputBytes = ByteArrayOutputStream()
            val reader = Thread {
                try {
                    process.inputStream.use { input ->
                        val buffer = ByteArray(4096)
                        var read: Int
                        while ((input.read(buffer).also { read = it }) != -1) {
                            synchronized(outputBytes) { outputBytes.write(buffer, 0, read) }
                        }
                    }
                } catch (_: Exception) {
                    // Process termination closes the stream; the exit result is still useful.
                }
            }.apply {
                isDaemon = true
                start()
            }
            return try {
                if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    reader.join(READER_JOIN_TIMEOUT_MS)
                    ShellResult(-1, "su command timed out after ${timeoutMs}ms")
                } else {
                    reader.join(READER_JOIN_TIMEOUT_MS)
                    val output = synchronized(outputBytes) {
                        outputBytes.toString(StandardCharsets.UTF_8.name())
                    }
                    ShellResult(process.exitValue(), output)
                }
            } catch (exception: InterruptedException) {
                process.destroyForcibly()
                Thread.currentThread().interrupt()
                ShellResult(-1, "interrupted")
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }

        private fun quote(value: String): String {
            return "'" + value.replace("'", "'\\''") + "'"
        }

        private fun compact(value: String?): String {
            return if (value == null || value.isBlank()) "unknown" else value.trim { it <= ' ' }
        }
    }
}
