package com.dpis.module.runtime.planning

import com.dpis.module.config.ConfigSnapshot
import com.dpis.module.config.ModulePackagePlan

object RuntimeInstallPlanner {
    enum class SkipReason {
        UNCONFIGURED,
        DPIS_DISABLED,
        NO_SAFE_SECONDARY_ROUTE,
        NO_ROUTE,
    }

    data class AppPlan(
        val packagePlan: ModulePackagePlan,
        val skipReason: SkipReason? = null,
        val secondaryViewportSuppressed: Boolean = false,
        val suppressedViewportMode: String? = null,
    )

    fun appPlan(
        snapshot: ConfigSnapshot,
        requestedPackageName: String?,
        ownerUserId: Int,
        processName: String?,
    ): AppPlan {
        var plan = ModulePackagePlan.resolve(snapshot, requestedPackageName)
        if (!snapshot.isConfigured(plan.packageName, ownerUserId)) return AppPlan(
            plan,
            SkipReason.UNCONFIGURED
        )
        if (!plan.targetDpisEnabled) return AppPlan(plan, SkipReason.DPIS_DISABLED)
        val suppressViewport = !processName.isNullOrBlank() && !plan.packageName.isNullOrBlank() &&
                processName != plan.packageName && !processName.startsWith(plan.packageName + ":") && plan.viewportEnabled
        val suppressedMode = plan.targetViewportMode.takeIf { suppressViewport }
        if (suppressViewport) {
            plan = plan.withoutViewportRoute()
            if (!plan.hasSecondaryProcessSafeRoute()) {
                return AppPlan(plan, SkipReason.NO_SAFE_SECONDARY_ROUTE, true, suppressedMode)
            }
        }
        return AppPlan(
            plan,
            if (plan.shouldInstallHooks()) null else SkipReason.NO_ROUTE,
            suppressViewport,
            suppressedMode,
        )
    }
}
