package com.dpis.module.runtime.planning

import com.dpis.module.config.ConfigSnapshot
import com.dpis.module.config.ModulePackagePlan
import com.dpis.module.hooks.HookExecutionPlan

object RuntimeInstallPlanner {
    enum class SkipReason {
        UNCONFIGURED,
        DPIS_DISABLED,
    }

    data class AppProcessInstallPlan(
        val packagePlan: ModulePackagePlan,
        val skipReason: SkipReason? = null,
        val secondaryViewportSuppressed: Boolean = false,
        val suppressedViewportMode: String? = null,
        val packagePlanBeforeSecondarySuppression: ModulePackagePlan = packagePlan,
    )

    fun appProcessPlan(
        snapshot: ConfigSnapshot,
        packagePlan: ModulePackagePlan,
        ownerUserId: Int,
        processName: String? = null,
        effectiveExecutionPlan: HookExecutionPlan,
    ): AppProcessInstallPlan {
        var plan = packagePlan
        val planBeforeSecondarySuppression = plan
        if (!snapshot.isConfigured(plan.packageName, ownerUserId)) {
            return AppProcessInstallPlan(plan, SkipReason.UNCONFIGURED)
        }
        if (!plan.targetDpisEnabled) {
            return AppProcessInstallPlan(
                plan,
                SkipReason.DPIS_DISABLED,
                packagePlanBeforeSecondarySuppression = planBeforeSecondarySuppression,
            )
        }
        val suppressViewport = !processName.isNullOrBlank() &&
                !plan.packageName.isNullOrBlank() &&
                processName != plan.packageName &&
                !processName.startsWith(plan.packageName + ":") &&
                effectiveExecutionPlan.viewportEnabled
        val suppressedMode = plan.targetViewportMode.takeIf { suppressViewport }
        if (suppressViewport) plan = plan.withoutViewportRoute()
        return AppProcessInstallPlan(
            plan,
            secondaryViewportSuppressed = suppressViewport,
            suppressedViewportMode = suppressedMode,
            packagePlanBeforeSecondarySuppression = planBeforeSecondarySuppression,
        )
    }
}
