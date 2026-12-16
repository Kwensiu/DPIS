package com.dpis.module.process

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import com.dpis.module.BuildConfig
import com.dpis.module.DpisApplication
import com.dpis.module.R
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
    )
    private data class StopFailure(
        val requiresRoot: Boolean = false,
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
        targets.forEachIndexed { index, target ->
            val failure = stopOne(target, beforeTargetStop)
            if (failure == null) {
                stopped++
            } else {
                failed++
                requiresRoot = requiresRoot || failure.requiresRoot
            }
            onProgress(stopped, index + 1, targets.size)
        }
        return Result(
            total = targets.size,
            stopped = stopped,
            failed = failed,
            requiresRoot = requiresRoot,
        )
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

    private fun stopOne(
        target: Target,
        beforeTargetStop: (String) -> String?,
    ): StopFailure? {
        if (!targetStillEligible(target, resolveTarget(target.packageName))) return StopFailure()

        return ScopeStopPolicy.stopAfterSync(
            sync = { beforeTargetStop(target.packageName) },
            onSyncFailure = { StopFailure() },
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
        internal fun readScope(
            loadScope: () -> List<String>,
            unavailableMessage: String,
        ): ScopeSelection = try {
            ScopeSelection(loadScope().filter(packageNamePattern::matches).toSet())
        } catch (_: RuntimeException) {
            ScopeSelection(emptySet(), unavailableMessage)
        }

        private val packageNamePattern = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
        private fun isSystemFramework(packageName: String) = packageName == "android"

        internal fun targetStillEligible(
            target: Target,
            current: Target?,
        ): Boolean = !isSystemFramework(target.packageName) && current == target
    }
}
