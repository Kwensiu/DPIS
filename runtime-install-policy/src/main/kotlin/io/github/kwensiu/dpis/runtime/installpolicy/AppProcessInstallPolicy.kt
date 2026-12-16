package io.github.kwensiu.dpis.runtime.installpolicy

object AppProcessInstallPolicy {
    enum class SkipReason {
        UNCONFIGURED,
        DPIS_DISABLED,
    }

    data class Decision(
        val skipReason: SkipReason? = null,
        val secondaryViewportSuppressed: Boolean = false,
        val suppressedViewportMode: String? = null,
    )

    fun decide(
        packageConfigured: Boolean,
        dpisEnabled: Boolean,
        packageName: String?,
        processName: String?,
        effectiveViewportEnabled: Boolean,
        viewportMode: String?,
    ): Decision {
        if (!packageConfigured) {
            return Decision(skipReason = SkipReason.UNCONFIGURED)
        }
        if (!dpisEnabled) {
            return Decision(skipReason = SkipReason.DPIS_DISABLED)
        }
        val secondaryViewportSuppressed = !processName.isNullOrBlank() &&
                !packageName.isNullOrBlank() &&
                processName != packageName &&
                !processName.startsWith(packageName + ":") &&
                effectiveViewportEnabled
        return Decision(
            secondaryViewportSuppressed = secondaryViewportSuppressed,
            suppressedViewportMode = viewportMode.takeIf { secondaryViewportSuppressed },
        )
    }
}
