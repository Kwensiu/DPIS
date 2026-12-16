package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.config.PackageIdentity
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec

/** In-process debug contract for per-package viewport config diagnostics. */
internal object DiagnosticViewportConfigAutomation {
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

    fun read(
        debugBuild: Boolean,
        packageName: String?,
        config: ConfigAccess,
    ): Result {
        if (!debugBuild) return Result("rejected")
        val target = packageName?.trim()?.takeIf(PACKAGE_NAME::matches)
            ?: return Result("invalid_package")
        return readBack(config, target)
    }

    fun set(
        debugBuild: Boolean,
        packageName: String?,
        scalePercent: Int?,
        config: ConfigAccess,
    ): Result {
        if (!debugBuild) return Result("rejected")
        val target = packageName?.trim()?.takeIf(PACKAGE_NAME::matches)
            ?: return Result("invalid_package")
        val percent = scalePercent?.takeIf {
            it in ViewportTargetSpec.MIN_SCALE_PERCENT..ViewportTargetSpec.MAX_SCALE_PERCENT
        } ?: return Result("invalid_scale", target)
        if (!config.setViewportScale(target, percent * 1_000)) {
            return Result("save_failed", target)
        }
        return readBack(config, target)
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

internal class DiagnosticViewportConfigStoreAccess(
    private val store: DpisConfigStore,
    private val syncViewportProperties: (String, DpisConfigStore) -> Unit,
) : DiagnosticViewportConfigAutomation.ConfigAccess {
    override fun setViewportScale(packageName: String, scaleMilliPercent: Int): Boolean {
        val saved = store.setTargetViewportSpec(
            packageName,
            ViewportTargetSpec.relativeScale(scaleMilliPercent),
        )
        if (saved) syncViewportProperties(packageName, store)
        return saved
    }

    override fun readViewportConfig(
        packageName: String,
    ): DiagnosticViewportConfigAutomation.ViewportConfigSnapshot {
        val identity = store.packageIdentity(packageName)
        val value = store.readPackageConfig(identity)
        return DiagnosticViewportConfigAutomation.ViewportConfigSnapshot(
            packageIdentity = identity,
            viewportWidthDp = store.getTargetViewportWidthDp(packageName),
            scaleMilliPercent = store.getTargetViewportScaleMilliPercent(packageName),
            scaleExplicit = store.hasTargetViewportScale(packageName),
            storedMode = value.viewportApplyMode(),
            effectiveMode = DiagnosticHookPlanResolver.resolve(store, packageName)
                ?.resolvedViewportMode,
            configuredPackageMember = packageName in store.getConfiguredPackages(),
            hasUserVisibleConfig = store.hasUserVisiblePackageConfig(identity),
        )
    }
}
