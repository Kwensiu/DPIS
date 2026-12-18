package io.github.kwensiu.dpis.hooks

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
        val packageName = packagePlan.packageName
        val skipReason = when {
            !snapshot.isConfigured(packageName, ownerUserId) -> SkipReason.UNCONFIGURED
            !packagePlan.targetDpisEnabled -> SkipReason.DPIS_DISABLED
            else -> null
        }
        val secondaryViewportSuppressed =
            skipReason == null &&
                effectiveViewportEnabled &&
                !packageName.isNullOrBlank() &&
                !processName.isNullOrBlank() &&
                processName != packageName &&
                !processName.startsWith("$packageName:")
        val adaptedPackagePlan = if (secondaryViewportSuppressed) {
            packagePlan.withoutViewportRoute()
        } else {
            packagePlan
        }
        return AppProcessInstallPlan(
            packagePlan = adaptedPackagePlan,
            skipReason = skipReason,
            secondaryViewportSuppressed = secondaryViewportSuppressed,
            suppressedViewportMode = packagePlan.targetViewportMode.takeIf { secondaryViewportSuppressed },
            packagePlanBeforeSecondarySuppression = packagePlan,
        )
    }
}
