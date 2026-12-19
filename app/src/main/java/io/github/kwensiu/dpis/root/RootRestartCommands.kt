package io.github.kwensiu.dpis.root

import android.content.Context
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.runtime.transport.SecureProcessLauncher
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal class RootRestartCommands(private val context: Context) {
    data class Result(val output: String, val error: String?, val requiresRoot: Boolean = false)

    fun checkReboot(): Result = run("command -v setprop >/dev/null || exit 79")
    // A successful property write acknowledges the request. The device may go down before su exits.
    fun requestReboot(): Result = run("setprop sys.powerctl reboot")

    fun run(command: String, timeoutSeconds: Long = 12): Result {
        val process = try {
            SecureProcessLauncher.startMerged(
                "su", "-c", "[ \"\$(id -u)\" = 0 ] || exit $NO_ROOT\n$command",
            )
        } catch (e: IOException) {
            return Result("", reason(e))
        }
        val output = ByteArrayOutputStream()
        val outputLock = Any()
        var readFailed = false
        val reader = thread(isDaemon = true, name = "dpis-restart-output") {
            try {
                process.inputStream.use { stream ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        synchronized(outputLock) {
                            val remaining = MAX_OUTPUT_BYTES - output.size()
                            if (count > remaining) readFailed = true
                            if (remaining > 0) output.write(buffer, 0, minOf(count, remaining))
                        }
                    }
                }
            } catch (_: IOException) {
                readFailed = true
            }
        }
        return try {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                reader.join(1000)
                val text = synchronized(outputLock) {
                    output.toString(Charsets.UTF_8.name()).trim()
                }
                return Result(text, context.getString(R.string.restart_command_timeout))
            }
            reader.join(1000)
            val complete = !reader.isAlive && !readFailed
            val text = if (complete) output.toString(Charsets.UTF_8.name()).trim() else ""
            val exit = process.exitValue()
            val explanation = when (exit) {
                NO_ROOT -> R.string.restart_requires_root
                78 -> R.string.restart_user_changed
                79 -> R.string.restart_device_command_missing
                80 -> R.string.restart_system_ui_process_missing
                81 -> R.string.restart_system_ui_process_ambiguous
                82 -> R.string.restart_system_ui_process_changed
                83 -> R.string.restart_system_ui_rebuild_unconfirmed
                else -> null
            }
            val error = when {
                explanation != null -> context.getString(explanation)
                exit != 0 -> text.ifBlank { context.getString(R.string.restart_command_exit, exit) }
                !complete -> context.getString(R.string.restart_command_output_unavailable)
                else -> null
            }
            Result(text, error, requiresRoot = isNoRootExit(exit))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Result("", reason(e))
        } finally {
            process.destroyForcibly()
        }
    }

    private fun reason(error: Exception): String = error.localizedMessage ?: error.javaClass.simpleName

    companion object {
        private const val NO_ROOT = 77
        private const val MAX_OUTPUT_BYTES = 256 * 1024
        private const val USER_ID_RANGE = 100_000

        fun userId(uid: Int): Int = uid / USER_ID_RANGE
        fun appId(uid: Int): Int = uid % USER_ID_RANGE

        fun foregroundUserGuard(userId: Int): String = """
            active_user=${'$'}(am get-current-user) || exit ${'$'}?
            [ "${'$'}active_user" = '$userId' ] || exit 78
        """.trimIndent()

        internal fun isNoRootExit(exitCode: Int): Boolean = exitCode == NO_ROOT
    }
}
