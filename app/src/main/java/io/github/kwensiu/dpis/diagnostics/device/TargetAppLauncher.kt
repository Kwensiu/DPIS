package io.github.kwensiu.dpis.diagnostics.device

import android.content.Context
import io.github.kwensiu.dpis.root.RootAppProcessLauncher

class TargetAppLauncher(context: Context) {
    private val rootLauncher = RootAppProcessLauncher(context)

    fun restartForDiagnostic(packageName: String?): Boolean =
        packageName != null && rootLauncher.restart(packageName).code() == 0

    fun launchForDiagnostic(packageName: String?): Boolean =
        packageName != null && rootLauncher.start(packageName).code() == 0
}
