package io.github.kwensiu.dpis.runtime

import android.os.Process

object ProcessScopedInstallGate {
    @JvmStatic
    fun currentPid(): Int = Process.myPid()

    @JvmStatic
    fun isInstalledForCurrentProcess(installedPid: Int): Boolean =
        isInstalledForProcess(installedPid, currentPid())

    internal fun isInstalledForProcess(installedPid: Int, currentPid: Int): Boolean =
        installedPid == currentPid
}
