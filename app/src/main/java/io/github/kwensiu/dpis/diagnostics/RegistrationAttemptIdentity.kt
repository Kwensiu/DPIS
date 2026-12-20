package io.github.kwensiu.dpis.diagnostics

class RegistrationAttemptIdentity internal constructor(
    val packageName: String,
    val ownerUserId: Int,
    val processName: String,
    val source: String,
    val attemptId: String,
    val correlationId: String,
    val route: String = "viewport_install_intent",
)

internal fun isTargetAppProcess(packageName: String?, processName: String): Boolean {
    val targetPackage = packageName?.trim().orEmpty()
    val targetProcess = processName.trim()
    if (targetPackage.isEmpty() || targetProcess.isEmpty()) return false
    if (targetProcess == "android" || targetProcess == "system" ||
        targetProcess.startsWith("zygote") || targetProcess.startsWith("system_server")
    ) {
        return false
    }
    return targetProcess == targetPackage || targetProcess.startsWith("$targetPackage:")
}
