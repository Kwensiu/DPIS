package io.github.kwensiu.dpis.root

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import io.github.kwensiu.dpis.R

internal class SystemUiRestart(private val context: Context) {
    internal data class ScopeStopPreparation(
        val uid: Int?,
        val script: String?,
        val error: String?,
    )

    private val root = RootRestartCommands(context)

    fun checkAvailability(): String? {
        val info = systemUiInfo() ?: return context.getString(R.string.restart_system_ui_process_unsupported)
        return execute(info.uid, "check").error
    }

    fun restart(): String? {
        val info = systemUiInfo() ?: return context.getString(R.string.restart_system_ui_process_unsupported)
        val result = execute(info.uid, "restart")
        return result.error ?: if (result.output.lineSequence().any { it == "DPIS_SYSTEM_UI_REBUILT" }) {
            null
        } else {
            context.getString(R.string.restart_system_ui_rebuild_unconfirmed)
        }
    }

    internal fun prepareScopeStop(): ScopeStopPreparation {
        val info = systemUiInfo() ?: return ScopeStopPreparation(
            uid = null,
            script = null,
            error = context.getString(R.string.restart_system_ui_process_unsupported),
        )
        val script = context.resources.openRawResource(R.raw.restart_system_ui)
            .bufferedReader().use { it.readText() }
        return ScopeStopPreparation(info.uid, script, null)
    }

    @Suppress("DEPRECATION")
    private fun systemUiInfo(): ApplicationInfo? = try {
        context.packageManager.getApplicationInfo(PACKAGE_NAME, 0).takeIf { info ->
            // Android starts the persistent SystemUI service as the system user.
            RootRestartCommands.userId(Process.myUid()) == 0 &&
                RootRestartCommands.userId(info.uid) == 0 && info.uid > 0 && info.enabled &&
                info.processName == PACKAGE_NAME &&
                info.flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
                context.packageManager.checkSignatures("android", PACKAGE_NAME) == PackageManager.SIGNATURE_MATCH &&
                info.flags and ApplicationInfo.FLAG_PERSISTENT != 0
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun execute(uid: Int, mode: String): RootRestartCommands.Result {
        val script = context.resources.openRawResource(R.raw.restart_system_ui).bufferedReader().use { it.readText() }
        return root.run("${RootRestartCommands.foregroundUserGuard(0)}\nset -- $uid $mode\n$script", timeoutSeconds = 25)
    }

    companion object {
        const val PACKAGE_NAME = "com.android.systemui"
    }
}
