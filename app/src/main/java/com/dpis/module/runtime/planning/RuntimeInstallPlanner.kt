package com.dpis.module.runtime.planning

import com.dpis.module.config.ConfigSnapshot
import com.dpis.module.config.ModulePackagePlan

object RuntimeInstallPlanner {
    enum class SkipReason {
        UNCONFIGURED,
        DPIS_DISABLED,
        NO_SAFE_SECONDARY_ROUTE,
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
        requestedPackageName: String?,
        ownerUserId: Int? = null,
        processName: String? = null,
    ): AppProcessInstallPlan {
        var plan = ModulePackagePlan.resolve(snapshot, requestedPackageName)
        val planBeforeSecondarySuppression = plan
        if (ownerUserId == null) {
            if (!snapshot.isConfigured(plan.packageName)) {
                return AppProcessInstallPlan(plan, SkipReason.UNCONFIGURED)
            }
        } else if (!snapshot.isConfigured(plan.packageName, ownerUserId)) {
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
                plan.viewportEnabled
        val suppressedMode = plan.targetViewportMode.takeIf { suppressViewport }
        if (suppressViewport) {
            plan = plan.withoutViewportRoute()
            if (!plan.hasSecondaryProcessSafeRoute()) {
                return AppProcessInstallPlan(
                    plan,
                    SkipReason.NO_SAFE_SECONDARY_ROUTE,
                    true,
                    suppressedMode,
                    planBeforeSecondarySuppression,
                )
            }
        }
        return AppProcessInstallPlan(
            plan,
            secondaryViewportSuppressed = suppressViewport,
            suppressedViewportMode = suppressedMode,
            packagePlanBeforeSecondarySuppression = planBeforeSecondarySuppression,
        )
    }
}
