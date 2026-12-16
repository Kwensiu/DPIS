package io.github.kwensiu.dpis.hooks

import io.github.kwensiu.dpis.runtime.installpolicy.AppProcessInstallPolicy
import io.github.kwensiu.dpis.config.ConfigSnapshot
import io.github.kwensiu.dpis.config.ModulePackagePlan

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
        effectiveViewportEnabled: Boolean,
    ): AppProcessInstallPlan {
        val decision = AppProcessInstallPolicy.decide(
            packageConfigured = snapshot.isConfigured(packagePlan.packageName, ownerUserId),
            dpisEnabled = packagePlan.targetDpisEnabled,
            packageName = packagePlan.packageName,
            processName = processName,
            effectiveViewportEnabled = effectiveViewportEnabled,
            viewportMode = packagePlan.targetViewportMode,
        )
        val adaptedPackagePlan = if (decision.secondaryViewportSuppressed) {
            packagePlan.withoutViewportRoute()
        } else {
            packagePlan
        }
        return AppProcessInstallPlan(
            packagePlan = adaptedPackagePlan,
            skipReason = when (decision.skipReason) {
                null -> null
                AppProcessInstallPolicy.SkipReason.UNCONFIGURED -> SkipReason.UNCONFIGURED
                AppProcessInstallPolicy.SkipReason.DPIS_DISABLED -> SkipReason.DPIS_DISABLED
            },
            secondaryViewportSuppressed = decision.secondaryViewportSuppressed,
            suppressedViewportMode = decision.suppressedViewportMode,
            packagePlanBeforeSecondarySuppression = packagePlan,
        )
    }
}
