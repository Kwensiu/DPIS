package com.dpis.module.diagnostics

import com.dpis.module.config.PackageIdentity
import com.dpis.module.viewport.ViewportTargetSpec

/** Narrow debug automation contract for repeatable per-package viewport scale checks. */
internal object DiagnosticViewportConfigAutomation {
    const val ACTION = "com.dpis.module.action.AUTOMATION_VIEWPORT_CONFIG"
    const val TOKEN = "dpis-debug-automation"
    const val EXTRA_TOKEN = "automationToken"
    const val EXTRA_OPERATION = "operation"
    const val EXTRA_PACKAGE = "packageName"
    const val EXTRA_SCALE_PERCENT = "scalePercent"

    const val OP_SET = "set"
    const val OP_GET = "get"

    data class ViewportConfigSnapshot(
        val packageIdentity: PackageIdentity,
        val viewportWidthDp: Int?,
        val scaleMilliPercent: Int?,
        val scaleExplicit: Boolean,
        val storedMode: String,
        val effectiveMode: String?,
        val configuredPackageMember: Boolean,
        val hasUserVisibleConfig: Boolean,
    )

    interface ConfigAccess {
        fun setViewportScale(packageName: String, scaleMilliPercent: Int): Boolean
        fun readViewportConfig(packageName: String): ViewportConfigSnapshot
    }

    data class Result(
        val status: String,
        val packageName: String? = null,
        val scalePercent: Int? = null,
        val storedMode: String? = null,
        val effectiveMode: String? = null,
        val scaleMilliPercent: Int? = null,
        val scaleExplicit: Boolean? = null,
        val viewportWidthDp: Int? = null,
        val packageIdentity: PackageIdentity? = null,
        val configuredPackageMember: Boolean? = null,
        val hasUserVisibleConfig: Boolean? = null,
    )


    fun execute(
        debugBuild: Boolean,
        action: String?,
        token: String?,
        operation: String?,
        packageName: String?,
        scalePercent: Int?,
        config: ConfigAccess,
    ): Result {
        if (!debugBuild || action != ACTION || token != TOKEN) return Result("rejected")
        val target = packageName?.trim()?.takeIf(PACKAGE_NAME::matches)
            ?: return Result("invalid_package")
        return when (operation) {
            OP_SET -> {
                val percent = scalePercent?.takeIf {
                    it in ViewportTargetSpec.MIN_SCALE_PERCENT..ViewportTargetSpec.MAX_SCALE_PERCENT
                } ?: return Result("invalid_scale", target)
                if (!config.setViewportScale(target, percent * 1_000)) {
                    return Result("save_failed", target)
                }
                readBack(config, target)
            }

            OP_GET -> readBack(config, target)
            else -> Result("invalid_operation", target)
        }
    }

    private fun readBack(config: ConfigAccess, packageName: String): Result {
        val snapshot = config.readViewportConfig(packageName)
        return Result(
            status = "ok",
            packageName = packageName,
            scalePercent = snapshot.scaleMilliPercent
                ?.takeIf { it % 1_000 == 0 }
                ?.div(1_000),
            storedMode = snapshot.storedMode,
            effectiveMode = snapshot.effectiveMode,
            scaleMilliPercent = snapshot.scaleMilliPercent,
            scaleExplicit = snapshot.scaleExplicit,
            viewportWidthDp = snapshot.viewportWidthDp,
            packageIdentity = snapshot.packageIdentity,
            configuredPackageMember = snapshot.configuredPackageMember,
            hasUserVisibleConfig = snapshot.hasUserVisibleConfig,
        )
    }


    private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
}
