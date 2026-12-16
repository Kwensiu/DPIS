package com.dpis.module.process

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import com.dpis.module.root.LsposedScopeReader
import com.dpis.module.root.RootAppProcessLauncher
import com.dpis.module.root.RootRestartCommands
import com.dpis.module.root.SystemUiRestart

internal class ScopeStop(private val context: Context) {
    data class Installation(val apkPath: String, val nativeLibraryDir: String?, val lastUpdateTime: Long)
    data class Target(
        val packageName: String,
        val uid: Int,
        val installation: Installation,
    )
    data class Result(
        val total: Int,
        val stopped: Int,
        val failed: Int,
        val error: String? = null,
        val requiresRoot: Boolean = false,
        val noEligibleTargets: Boolean = false,
        val representativeFailureReason: String? = null,
    )
    private data class StopFailure(
        val requiresRoot: Boolean = false,
        val reason: String? = null,
    )

    internal class ScopeSelection(
        private val packages: Set<String>,
        val error: String? = null,
        val requiresRoot: Boolean = false,
    ) {
        fun candidates(modulePackageName: String): Sequence<String> = packages.asSequence()
            .filterNot { it == modulePackageName || isSystemFramework(it) }
            .sortedBy { it == SystemUiRestart.PACKAGE_NAME }
    }

    private val root = RootRestartCommands(context)
    private val userId = RootRestartCommands.userId(Process.myUid())
    private val foregroundGuard = RootRestartCommands.foregroundUserGuard(userId)

    fun stop(
        beforeTargetStop: (String) -> String? = { null },
        onStarted: (Int) -> Unit = {},
        onProgress: (stopped: Int, completed: Int, total: Int) -> Unit = { _, _, _ -> },
    ): Result {
        val selection = readCurrentScope()
        if (selection.error != null) {
            return Result(
                total = 0,
                stopped = 0,
                failed = 0,
                requiresRoot = selection.requiresRoot,
                error = selection.error,
            )
        }
        val targets = selection.candidates(context.packageName)
            .mapNotNull(::resolveTarget)
            .toList()
        if (targets.isEmpty()) {
            return Result(total = 0, stopped = 0, failed = 0, noEligibleTargets = true)
        }

        onStarted(targets.size)
        var stopped = 0
        var failed = 0
        var requiresRoot = false
        var representativeFailureReason: String? = null
        targets.forEachIndexed { index, target ->
            val failure = stopOne(target, beforeTargetStop)
            if (failure == null) {
                stopped++
            } else {
                failed++
                requiresRoot = requiresRoot || failure.requiresRoot
                representativeFailureReason = representativeFailureReason ?: failure.reason
            }
            onProgress(stopped, index + 1, targets.size)
        }
        return Result(
            total = targets.size,
            stopped = stopped,
            failed = failed,
            requiresRoot = requiresRoot,
            representativeFailureReason = representativeFailureReason,
        )
    }

    private fun readCurrentScope(): ScopeSelection {
        val codePath = RootRestartCommands.quote(context.applicationInfo.sourceDir)
        val module = RootRestartCommands.quote(context.packageName)
        val selection = root.run("""
            $foregroundGuard
            pidof lspd >/dev/null || exit 84
            [ -x /system/bin/app_process ] || exit 85
            [ -r '${LsposedScopeReader.DATABASE}' ] || exit 86
            CLASSPATH=$codePath exec /system/bin/app_process /system/bin ${LsposedScopeReader::class.java.name} $module $userId
        """.trimIndent())
        if (selection.error != null) {
            return ScopeSelection(emptySet(), selection.error, selection.requiresRoot)
        }
        val packages = selection.output.lineSequence()
            .filter { it.startsWith(LsposedScopeReader.PACKAGE_PREFIX) }
            .map { it.removePrefix(LsposedScopeReader.PACKAGE_PREFIX) }
            .filter(packageNamePattern::matches)
            .toSet()
        return ScopeSelection(packages)
    }

    private fun stopOne(
        target: Target,
        beforeTargetStop: (String) -> String?,
    ): StopFailure? {
        if (!targetStillEligible(target, resolveTarget(target.packageName))) return StopFailure()

        return ScopeStopPolicy.stopAfterSync(
            sync = { beforeTargetStop(target.packageName) },
            onSyncFailure = { error -> StopFailure(reason = error) },
            stop = {
                if (target.packageName == SystemUiRestart.PACKAGE_NAME) {
                    val result = SystemUiRestart(context).stopForScope()
                    if (result.error == null) null else StopFailure(result.requiresRoot)
                } else {
                    val stop = RootAppProcessLauncher.buildForceStopCommand(target.packageName, userId)
                    val result = root.run($$"""
                        $$foregroundGuard
                        stop_output=$($$stop 2>&1)
                        stop_status=$?
                        [ -z "$stop_output" ] || printf '%s\n' "$stop_output"
                        [ "$stop_status" = 0 ] || exit "$stop_status"
                        case "$stop_output" in *Error*|*Exception*) exit 1 ;; esac
                    """.trimIndent(), timeoutSeconds = 20)
                    if (result.error == null) null else StopFailure(result.requiresRoot)
                }
            },
        )
    }

    @Suppress("DEPRECATION")
    private fun resolveTarget(packageName: String): Target? {
        val pm = context.packageManager
        val installedPackage = try {
            pm.getPackageInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val info = installedPackage.applicationInfo ?: return null
        if (!info.enabled || RootRestartCommands.userId(info.uid) != userId) return null
        return Target(
            packageName,
            info.uid,
            Installation(info.sourceDir, info.nativeLibraryDir, installedPackage.lastUpdateTime),
        )
    }

    companion object {
        private val packageNamePattern = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
        private fun isSystemFramework(packageName: String) = packageName == "android"

        internal fun targetStillEligible(
            target: Target,
            current: Target?,
        ): Boolean = !isSystemFramework(target.packageName) && current == target
    }
}
