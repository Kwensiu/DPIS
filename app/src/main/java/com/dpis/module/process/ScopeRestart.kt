package com.dpis.module.process

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import android.provider.Settings
import com.dpis.module.R
import com.dpis.module.root.LsposedScopeReader
import com.dpis.module.root.RootAppProcessLauncher
import com.dpis.module.root.RootRestartCommands
import com.dpis.module.root.SystemUiRestart

internal class ScopeRestart(private val context: Context) {
    data class Installation(val apkPath: String, val nativeLibraryDir: String?, val lastUpdateTime: Long)
    data class Target(
        val packageName: String,
        val launcherComponent: String,
        val installation: Installation,
    )
    data class Plan(val targets: List<Target>, val error: String? = null)
    data class Outcome(val target: Target, val error: String?)
    private data class ScopeSelection(val packages: Set<String>, val error: String? = null)

    private val root = RootRestartCommands(context)
    private val userId = RootRestartCommands.userId(Process.myUid())
    private val foregroundGuard = RootRestartCommands.foregroundUserGuard(userId)

    fun prepare(): Plan {
        val selection = readCurrentScope()
        if (selection.error != null) return Plan(emptyList(), selection.error)
        val protectedPackages = protectedPackages()
        val targets = selection.packages
            .asSequence()
            .filterNot(protectedPackages::contains)
            .mapNotNull(::resolveTarget)
            .toList()
        return Plan(targets)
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
        if (selection.error != null) return ScopeSelection(emptySet(), selection.error)
        val packages = selection.output.lineSequence()
            .filter { it.startsWith(LsposedScopeReader.PACKAGE_PREFIX) }
            .map { it.removePrefix(LsposedScopeReader.PACKAGE_PREFIX) }
            .filter(packageNamePattern::matches)
            .toSet()
        return ScopeSelection(packages)
    }

    fun restart(
        confirmed: List<Target>,
        onBeforeLaunch: (String) -> String?,
        prepareNativeProxy: (String) -> String?,
    ): List<Outcome> {
        return confirmed.map { target ->
            Outcome(target, restartOne(target, onBeforeLaunch, prepareNativeProxy))
        }
    }

    private fun restartOne(
        target: Target,
        onBeforeLaunch: (String) -> String?,
        prepareNativeProxy: (String) -> String?,
    ): String? {
        revalidateTarget(target)?.let { return it }
        val preparationError = try {
            prepareNativeProxy(target.packageName)
        } catch (e: RuntimeException) {
            return e.localizedMessage ?: e.javaClass.simpleName
        }
        if (preparationError != null) return preparationError
        val syncError = try {
            onBeforeLaunch(target.packageName)
        } catch (e: RuntimeException) {
            return e.localizedMessage ?: e.javaClass.simpleName
        }
        if (syncError != null) return syncError
        revalidateTarget(target)?.let { return it }

        val stop = RootAppProcessLauncher.buildForceStopCommand(target.packageName, userId)
        val start = RootAppProcessLauncher.buildStartCommand(
            userId, target.launcherComponent, waitForLaunch = true,
        )
        val result = root.run("""
            $foregroundGuard
            stop_output=${'$'}($stop 2>&1)
            stop_status=${'$'}?
            [ -z "${'$'}stop_output" ] || printf '%s\n' "${'$'}stop_output"
            [ "${'$'}stop_status" = 0 ] || exit "${'$'}stop_status"
            case "${'$'}stop_output" in *Error*|*Exception*) exit 1 ;; esac
            printf '%s\n' DPIS_SCOPE_START
            $start
        """.trimIndent(), timeoutSeconds = 20)
        val output = result.output.lineSequence()
        val reachedLaunch = output.any { it == "DPIS_SCOPE_START" }
        if (result.error == null && reachedLaunch && output.any { it.trim() == "Status: ok" }) return null
        val reason = result.error?.takeUnless { it == result.output }
            ?: output.filterNot { it == "DPIS_SCOPE_START" }.joinToString("\n").ifBlank {
                context.getString(R.string.restart_command_output_unavailable)
            }
        return if (reachedLaunch) context.getString(R.string.restart_scope_start_failed, reason)
        else context.getString(R.string.restart_scope_action_unconfirmed, reason)
    }

    private fun revalidateTarget(confirmed: Target): String? {
        val selection = readCurrentScope()
        if (selection.error != null) return selection.error
        val protected = protectedPackages()
        val current = resolveTarget(confirmed.packageName)
        return if (targetStillEligible(
                confirmed,
                selection.packages,
                protected,
                current,
            )
        ) null else context.getString(R.string.restart_scope_target_changed)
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
        if (!info.enabled || info.flags and ApplicationInfo.FLAG_PERSISTENT != 0 ||
            RootRestartCommands.userId(info.uid) != userId ||
            RootRestartCommands.appId(info.uid) < Process.FIRST_APPLICATION_UID
        ) return null
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName)
        val activity = pm.queryIntentActivities(launcher, 0).firstOrNull {
            it.activityInfo.packageName == packageName && it.activityInfo.enabled && it.activityInfo.exported
        }?.activityInfo ?: return null
        return Target(
            packageName,
            ComponentName(packageName, activity.name).flattenToShortString(),
            Installation(info.sourceDir, info.nativeLibraryDir, installedPackage.lastUpdateTime),
        )
    }

    @Suppress("DEPRECATION")
    private fun protectedPackages(): Set<String> = buildSet {
        add(context.packageName)
        add("android")
        add(SystemUiRestart.PACKAGE_NAME)
        add("com.android.settings")
        add("com.android.permissioncontroller")
        add("com.google.android.permissioncontroller")
        add("org.lsposed.manager")
        add("com.android.phone")
        add("com.android.server.telecom")
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.queryIntentActivities(home, 0).forEach { add(it.activityInfo.packageName) }
        val inputMethod = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        inputMethod?.let(ComponentName::unflattenFromString)?.let { add(it.packageName) }
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        policy?.activeAdmins?.forEach { add(it.packageName) }
    }

    companion object {
        private val packageNamePattern = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")

        internal fun targetStillEligible(
            confirmed: Target,
            currentScope: Set<String>,
            protectedPackages: Set<String>,
            current: Target?,
        ): Boolean = confirmed.packageName in currentScope &&
            confirmed.packageName !in protectedPackages &&
            current == confirmed
    }
}
