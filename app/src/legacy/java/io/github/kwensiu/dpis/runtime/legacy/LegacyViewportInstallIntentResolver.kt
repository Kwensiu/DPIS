package io.github.kwensiu.dpis.runtime.legacy

import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.runtime.installation.ViewportInstallIntent
import io.github.kwensiu.dpis.runtime.probe.DebugPackageOverride

internal object LegacyViewportInstallIntentResolver {
    private const val DISABLE_READ = "debug.dpis.viewport.disable_resources_read_package"

    fun resolve(
        plan: HookExecutionPlan,
        packageName: String?,
        isDebugPropertyPackageMatch: (String, String?) -> Boolean = DebugPackageOverride::matches,
    ): ViewportInstallIntent {
        val viewport = plan.viewportEnabled
        val resources = plan.resourcesHooksEnabled
        val writes = plan.resourcesWriteHooksEnabled
        val manager = viewport && resources && writes
        val managerFontOnly = !viewport && resources && writes
        val implEnabled = writes || plan.resourcesImplHookEnabled
        val impl = viewport && resources && implEnabled
        val implFontOnly = !viewport && resources && implEnabled
        val readDisabledByDebug = isDebugPropertyPackageMatch(DISABLE_READ, packageName)
        val read = resources && plan.resourcesReadHooksEnabled && !readDisabledByDebug
        val readFont = read &&
            (plan.resourcesReadPolicy.configurationFontOverrideEnabled ||
                plan.resourcesReadPolicy.metricsTargetFontOverrideEnabled)
        val readFontOnly = readFont && !viewport
        val readViewport = read && viewport && plan.resourcesReadPolicy.viewportHandlingEnabled
        val readDisplayViewport = readViewport && plan.resourcesReadPolicy.displayViewportHandlingEnabled
        val readFontSkipReason = when {
            !resources -> "resources-hooks-disabled"
            !plan.resourcesReadHooksEnabled -> "resources-read-disabled"
            readDisabledByDebug -> "debug-disabled"
            else -> "font-read-policy-disabled"
        }
        val readFontOnlySkipReason = when {
            viewport -> "viewport-enabled"
            else -> readFontSkipReason
        }
        val readViewportSkipReason = when {
            !viewport -> "viewport-disabled"
            !resources -> "resources-hooks-disabled"
            !plan.resourcesReadHooksEnabled -> "resources-read-disabled"
            readDisabledByDebug -> "debug-disabled"
            else -> "viewport-read-policy-disabled"
        }
        return ViewportInstallIntent(
            linkedMapOf(
                "resourcesManager" to route(manager, "legacy-resources-write-viewport-route", when {
                    !viewport -> "font-only-resources-route"
                    !resources -> "resources-hooks-disabled"
                    else -> "resources-write-hooks-disabled"
                }),
                "resourcesManagerFontOnly" to route(managerFontOnly, "legacy-font-only-resources-write-route", when {
                    viewport -> "viewport-enabled"
                    !resources -> "resources-hooks-disabled"
                    else -> "resources-write-hooks-disabled"
                }),
                "resourcesImpl" to route(impl, "legacy-resources-impl-viewport-route", when {
                    !viewport -> "font-only-resources-route"
                    !resources -> "resources-hooks-disabled"
                    else -> "resources-impl-disabled"
                }),
                "resourcesImplFontOnly" to route(implFontOnly, "legacy-font-only-resources-impl-route", when {
                    viewport -> "viewport-enabled"
                    !resources -> "resources-hooks-disabled"
                    else -> "resources-impl-disabled"
                }),
                "resourcesRead" to route(readViewport, "legacy-resources-read-viewport-route", when {
                    !viewport -> "font-only-resources-route"
                    !resources -> "resources-hooks-disabled"
                    !plan.resourcesReadHooksEnabled -> "resources-read-disabled"
                    readDisabledByDebug -> "debug-disabled"
                    else -> "viewport-read-policy-disabled"
                }),
                "resourcesReadFont" to route(readFont, "legacy-resources-read-font-route", readFontSkipReason),
                "resourcesReadFontOnly" to route(readFontOnly, "legacy-font-only-resources-read-route", readFontOnlySkipReason),
                "resourcesReadViewport" to route(readViewport, "viewport-read-policy", readViewportSkipReason),
                "resourcesReadDisplayViewport" to route(
                    readDisplayViewport,
                    "display-viewport-read-policy",
                    if (readViewport) "display-viewport-read-policy-disabled" else readViewportSkipReason,
                ),
                "display" to route(
                    viewport && plan.resolvedViewportMode != "system",
                    "legacy-compat-display-route",
                    if (!viewport) "viewport-disabled" else "system-mode",
                ),
                "windowMetrics" to route(
                    viewport && plan.resolvedViewportMode != "system",
                    "legacy-compat-window-metrics-route",
                    if (!viewport) "viewport-disabled" else "system-mode",
                ),
                "compatDisplayDensity" to route(
                    viewport && plan.resolvedViewportMode != "system",
                    "legacy-compat-display-density-route",
                    if (!viewport) "viewport-disabled" else "system-mode",
                ),
                "qqManagerMetricsSupplement" to ViewportInstallIntent.Route(false, "modern-only-route"),
            ),
        )
    }

    private fun route(selected: Boolean, selectedReason: String, skippedReason: String) =
        ViewportInstallIntent.Route(selected, if (selected) selectedReason else skippedReason)
}
