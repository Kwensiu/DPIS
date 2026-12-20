package io.github.kwensiu.dpis.process

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.root.RootAppProcessLauncher
import io.github.kwensiu.dpis.root.RootRestartCommands
import io.github.kwensiu.dpis.root.SystemUiRestart

internal class ScopeStop(private val context: Context) {
    data class Result(
        val total: Int,
        val stopped: Int,
        val failed: Int,
        val error: String? = null,
        val requiresRoot: Boolean = false,
        val noEligibleTargets: Boolean = false,
    )

    internal class ScopeSelection(
        private val packages: Set<String>,
        val error: String? = null,
    ) {
        fun candidates(modulePackageName: String): Sequence<String> = packages.asSequence()
            .filterNot { it == modulePackageName || isSystemFramework(it) }
            .sortedBy { it == SystemUiRestart.PACKAGE_NAME }
    }

    private val root = RootRestartCommands(context)
    private val userId = RootRestartCommands.userId(Process.myUid())
    private val foregroundGuard = RootRestartCommands.foregroundUserGuard(userId)

    fun stop(): Result {
        val selection = readCurrentScope()
        if (selection.error != null) {
            return Result(
                total = 0,
                stopped = 0,
                failed = 0,
                error = selection.error,
            )
        }
        val targets = selection.candidates(context.packageName)
            .mapNotNull(::resolveTarget)
            .toList()
        if (targets.isEmpty()) {
            return Result(total = 0, stopped = 0, failed = 0, noEligibleTargets = true)
        }

        val systemUi = targets.lastOrNull { it == SystemUiRestart.PACKAGE_NAME }
        val systemUiPreparation = systemUi?.let { SystemUiRestart(context).prepareScopeStop() }
        val steps = targets.mapIndexed { index, packageName ->
            if (packageName == SystemUiRestart.PACKAGE_NAME) {
                BatchStep(
                    index = index,
                    timeoutSeconds = SYSTEM_UI_TIMEOUT_SECONDS,
                    body = systemUiPreparation?.let(::buildSystemUiStepBody),
                    preFailure = systemUiPreparation?.error != null,
                )
            } else {
                BatchStep(
                    index = index,
                    timeoutSeconds = TARGET_TIMEOUT_SECONDS,
                    body = buildOrdinaryStepBody(packageName),
                )
            }
        }
        val runnableSteps = steps.filter { it.body != null && !it.preFailure }
        val rootResult = if (runnableSteps.isEmpty()) {
            RootRestartCommands.Result("", null)
        } else {
            root.run(
                buildBatchCommand(runnableSteps),
                timeoutSeconds = batchTimeoutSeconds(runnableSteps),
            )
        }
        return aggregateBatchResult(targets.size, steps, rootResult)
    }

    private fun readCurrentScope(): ScopeSelection {
        if (BuildConfig.DPIS_BUILD_VARIANT != "modern") {
            return ScopeSelection(emptySet(), context.getString(R.string.stop_scope_notification_operation_failed))
        }
        val unavailableMessage = context.getString(R.string.stop_scope_notification_operation_failed)
        val service = DpisApplication.xposedService
            ?: return ScopeSelection(emptySet(), unavailableMessage)
        return readScope({ service.scope }, unavailableMessage)
    }

    private fun buildOrdinaryStepBody(packageName: String): String = """
        $foregroundGuard
        ${RootAppProcessLauncher.buildForceStopCommand(packageName, userId)}
    """.trimIndent()

    private fun buildSystemUiStepBody(preparation: SystemUiRestart.ScopeStopPreparation): String = """
        ${RootRestartCommands.foregroundUserGuard(0)}
        set -- ${checkNotNull(preparation.uid)} signal
        ${checkNotNull(preparation.script)}
    """.trimIndent()

    private fun buildBatchCommand(steps: List<BatchStep>): String {
        val stepDefinitions = steps.joinToString("\n\n") { step ->
            val code = """
                trap 'kill -KILL 0' TERM INT
                (
                    ${checkNotNull(step.body)}
                ) &
                step_pid=${'$'}!
                wait "${'$'}step_pid"
                step_status=${'$'}?
                exit "${'$'}step_status"
            """.trimIndent()
            "step_${step.index}=${shellQuote(code)}"
        }
        val calls = steps.joinToString("\n") { step ->
            "run_timed ${step.index} ${step.timeoutSeconds} \"${'$'}step_${step.index}\""
        }
        return """
            $stepDefinitions

            run_timed() {
                step_index=${'$'}1
                timeout_seconds=${'$'}2
                step_command=${'$'}3
                step_output=${'$'}(timeout "${'$'}timeout_seconds" setsid sh -c "${'$'}step_command" 2>&1)
                step_status=${'$'}?
                case "${'$'}step_output" in *Error*|*Exception*) step_status=1 ;; esac
                printf '%s %s %s\n' $BATCH_RESULT_PREFIX "${'$'}step_index" "${'$'}step_status"
                return 0
            }

            $calls
        """.trimIndent()
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    private fun batchTimeoutSeconds(steps: List<BatchStep>): Long =
        steps.sumOf { it.timeoutSeconds } +
            steps.size * BATCH_PER_STEP_MARGIN_SECONDS + BATCH_FIXED_MARGIN_SECONDS

    private fun aggregateBatchResult(
        total: Int,
        steps: List<BatchStep>,
        rootResult: RootRestartCommands.Result,
    ): Result = aggregateBatchResult(
        total = total,
        preFailed = steps.filter { it.preFailure }.mapTo(mutableSetOf()) { it.index },
        statuses = parseBatchStatuses(rootResult.output),
        error = rootResult.error,
        requiresRoot = rootResult.requiresRoot,
    )

    private data class BatchStep(
        val index: Int,
        val timeoutSeconds: Long,
        val body: String?,
        val preFailure: Boolean = false,
    )

    @Suppress("DEPRECATION")
    private fun resolveTarget(packageName: String): String? {
        val info = try {
            context.packageManager.getApplicationInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        if (!info.enabled || RootRestartCommands.userId(info.uid) != userId) return null
        return packageName
    }

    companion object {
        private const val TARGET_TIMEOUT_SECONDS = 20L
        private const val SYSTEM_UI_TIMEOUT_SECONDS = 25L
        private const val BATCH_PER_STEP_MARGIN_SECONDS = 2L
        private const val BATCH_FIXED_MARGIN_SECONDS = 5L
        private const val BATCH_RESULT_PREFIX = "DPIS_SCOPE_STOP_RESULT"

        internal fun readScope(
            loadScope: () -> List<String>,
            unavailableMessage: String,
        ): ScopeSelection = try {
            ScopeSelection(loadScope().filter(packageNamePattern::matches).toSet())
        } catch (_: RuntimeException) {
            ScopeSelection(emptySet(), unavailableMessage)
        }

        internal fun parseBatchStatuses(output: String): Map<Int, String> =
            output.lineSequence().mapNotNull { line ->
                val fields = line.trim().split(' ')
                if (fields.size == 3 && fields[0] == BATCH_RESULT_PREFIX) {
                    fields[1].toIntOrNull()?.let { it to fields[2] }
                } else {
                    null
                }
            }.toMap()

        internal fun aggregateBatchResult(
            total: Int,
            preFailed: Set<Int>,
            statuses: Map<Int, String>,
            requiresRoot: Boolean,
            error: String? = null,
        ): Result {
            var stopped = 0
            var failed = 0
            for (index in 0 until total) {
                if (index in preFailed || statuses[index] != "0") {
                    failed++
                } else {
                    stopped++
                }
            }
            return Result(total, stopped, failed, error = error, requiresRoot = requiresRoot)
        }

        private val packageNamePattern = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
        private fun isSystemFramework(packageName: String) = packageName == "android"
    }
}
