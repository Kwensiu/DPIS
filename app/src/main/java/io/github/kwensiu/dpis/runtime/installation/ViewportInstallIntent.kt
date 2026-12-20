package io.github.kwensiu.dpis.runtime.installation

import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.runtime.probe.DebugPackageOverride
import io.github.kwensiu.dpis.viewport.policy.QqCompatReadRoutePolicy

/** Flavor-resolved viewport routes selected for one app-process install attempt. */
data class ViewportInstallIntent(
    val routes: Map<String, Route>,
) {
    data class Route(
        val selected: Boolean,
        val reason: String? = null,
    ) {
        init {
            require(selected || !reason.isNullOrBlank())
        }

        fun encode(): String = if (selected) "selected" else "skipped:${requireNotNull(reason)}"
    }

    fun encode(): String = routes.toSortedMap().entries.joinToString(",") { (name, route) ->
        "$name=${route.encode()}"
    }

    companion object {
        private const val DISABLE_RM = "debug.dpis.viewport.disable_resources_manager_package"
        private const val DISABLE_IMPL = "debug.dpis.viewport.disable_resources_impl_package"
        private const val DISABLE_READ = "debug.dpis.viewport.disable_resources_read_package"
        private const val DISABLE_DISPLAY_READ = "debug.dpis.viewport.disable_display_read_package"
        private const val DISABLE_DISPLAY = "debug.dpis.viewport.disable_display_supplement_package"

        fun modern(
            plan: HookExecutionPlan,
            packageName: String?,
            isDebugPropertyPackageMatch: (String, String?) -> Boolean = DebugPackageOverride::matches,
        ): ViewportInstallIntent {
            val viewport = plan.viewportEnabled
            val resources = plan.resourcesHooksEnabled
            val writes = plan.resourcesWriteHooksEnabled
            val manager = viewport && resources && writes && !isDebugPropertyPackageMatch(DISABLE_RM, packageName)
            val impl = viewport && resources && (writes || plan.resourcesImplHookEnabled) &&
                    !isDebugPropertyPackageMatch(DISABLE_IMPL, packageName)
            val readHooksEnabled = resources && plan.resourcesReadHooksEnabled &&
                    !isDebugPropertyPackageMatch(DISABLE_READ, packageName)
            val readFont = readHooksEnabled &&
                    (plan.resourcesReadPolicy.configurationFontOverrideEnabled ||
                            plan.resourcesReadPolicy.metricsTargetFontOverrideEnabled)
            val readFontOnly = readFont && !viewport
            val readViewport = viewport && readHooksEnabled &&
                    plan.resourcesReadPolicy.viewportHandlingEnabled
            val readDisplayViewport = readViewport &&
                    plan.resourcesReadPolicy.displayViewportHandlingEnabled &&
                    !isDebugPropertyPackageMatch(DISABLE_DISPLAY_READ, packageName)
            val system = viewport && plan.resolvedViewportMode == "system" &&
                    !isDebugPropertyPackageMatch(DISABLE_DISPLAY, packageName)
            val compatDensity = viewport &&
                    (plan.resolvedViewportMode == "compat" ||
                            (plan.viewportCompatFallbackEnabled && !system))
            val qqMetrics = QqCompatReadRoutePolicy.shouldIsolateManagerMetrics(
                packageName,
                viewportEnabled = viewport,
                resourcesHooksEnabled = resources,
            )
            return ViewportInstallIntent(
                linkedMapOf(
                    "resourcesManager" to route(manager, "resources-write-viewport-route", when {
                        !viewport -> "font-only-resources-route"
                        !resources -> "resources-hooks-disabled"
                        !writes -> "resources-write-hooks-disabled"
                        else -> "debug-disabled"
                    }),
                    "resourcesManagerFontOnly" to route(!viewport && resources && writes && !isDebugPropertyPackageMatch(DISABLE_RM, packageName), "font-only-resources-write-route", "viewport-enabled-or-resource-write-disabled"),
                    "resourcesImpl" to route(impl, "resources-impl-viewport-route", when {
                        !viewport -> "font-only-resources-route"
                        !resources -> "resources-hooks-disabled"
                        !(writes || plan.resourcesImplHookEnabled) -> "resources-impl-disabled"
                        else -> "debug-disabled"
                    }),
                    "resourcesImplFontOnly" to route(!viewport && resources && (writes || plan.resourcesImplHookEnabled) && !isDebugPropertyPackageMatch(DISABLE_IMPL, packageName), "font-only-resources-impl-route", "viewport-enabled-or-resource-impl-disabled"),
                    "resourcesRead" to route(readViewport, "resources-read-viewport-route", when {
                        !viewport -> "font-only-resources-route"
                        !resources -> "resources-hooks-disabled"
                        !plan.resourcesReadHooksEnabled -> "resources-read-disabled"
                        else -> "viewport-read-policy-disabled-or-debug-disabled"
                    }),
                    "resourcesReadFont" to route(readFont, "resources-read-font-route", "font-read-policy-disabled"),
                    "resourcesReadFontOnly" to route(readFontOnly, "font-only-resources-read-route", "viewport-enabled-or-font-read-disabled"),
                    "resourcesReadViewport" to route(readViewport, "viewport-read-policy", "viewport-read-policy-disabled"),
                    "resourcesReadDisplayViewport" to route(readDisplayViewport, "display-viewport-read-policy", "debug-disabled-or-parent-route-disabled"),
                    "display" to route(system, "system-viewport-route", when {
                        !viewport -> "viewport-disabled"
                        plan.resolvedViewportMode != "system" -> "not-system-mode"
                        else -> "debug-disabled"
                    }),
                    "windowMetrics" to route(system, "system-viewport-route", when {
                        !viewport -> "viewport-disabled"
                        plan.resolvedViewportMode != "system" -> "not-system-mode"
                        else -> "debug-disabled"
                    }),
                    "compatDisplayDensity" to route(compatDensity, "compat-density-route", when {
                        !viewport -> "viewport-disabled"
                        system -> "system-route-selected"
                        plan.resolvedViewportMode == "system" -> "compat-fallback-disabled"
                        else -> "not-compat-mode"
                    }),
                    "qqManagerMetricsSupplement" to route(qqMetrics, "qq-compat-manager-metrics-owner", "qq-manager-metrics-isolation-not-required"),
                ),
            )
        }


        private fun route(selected: Boolean, selectedReason: String, skippedReason: String) =
            Route(selected, if (selected) selectedReason else skippedReason)
    }
}

