package com.dpis.module.viewport.platform.resources

import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.fonts.hookdomain.FontHookDomainRegistry
import com.dpis.module.hooks.HookDomainOverride
import com.dpis.module.hooks.HookExecutionPlan
import com.dpis.module.hooks.HookExecutionPlanner
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.runtime.font.DebugFontOverride
import com.dpis.module.runtime.resources.ResourcesReadHookPolicy
import com.dpis.module.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourcesHookPlanInstallerTest {
    @Test
    fun debugPropertiesGateOnlyTheirResourceRoute() {
        val plan = viewportPlan()
        assertTrue(plan.resourcesHooksEnabled)
        assertTrue(plan.resourcesWriteHooksEnabled)
        assertTrue(plan.resourcesImplHookEnabled)
        assertTrue(plan.resourcesReadHooksEnabled)

        val cases = listOf(
            DebugGateCase(PROP_DISABLE_RESOURCES_MANAGER, listOf("impl", "read")),
            DebugGateCase(PROP_DISABLE_RESOURCES_IMPL, listOf("manager", "read")),
            DebugGateCase(PROP_DISABLE_RESOURCES_READ, listOf("manager", "impl")),
            DebugGateCase(PROP_DISABLE_DISPLAY_READ, listOf("manager", "impl", "read")),
        )
        val expectedProperties = listOf(
            PROP_DISABLE_RESOURCES_MANAGER,
            PROP_DISABLE_RESOURCES_IMPL,
            PROP_DISABLE_RESOURCES_READ,
            PROP_DISABLE_DISPLAY_READ,
        )

        cases.forEach { case ->
            val installedRoutes = mutableListOf<String>()
            val checkedProperties = mutableListOf<String>()
            val readPolicies = mutableListOf<ResourcesReadHookPolicy>()
            val managerViewportFlags = mutableListOf<Boolean>()
            val implViewportFlags = mutableListOf<Boolean>()

            ResourcesHookPlanInstaller.dispatch(
                plan = plan,
                packageName = PACKAGE_NAME,
                viewportHandlingEnabled = true,
                isDebugPropertyPackageMatch = { propertyName, packageName ->
                    assertEquals(PACKAGE_NAME, packageName)
                    checkedProperties += propertyName
                    propertyName == case.disabledProperty
                },
                installResourcesManager = { enabled ->
                    installedRoutes += "manager"
                    managerViewportFlags += enabled
                },
                installResourcesImpl = { enabled ->
                    installedRoutes += "impl"
                    implViewportFlags += enabled
                },
                installResourcesRead = { readPolicy ->
                    installedRoutes += "read"
                    readPolicies += readPolicy
                },
                log = {},
            )

            assertEquals(case.expectedRoutes, installedRoutes)
            val expectedChecks = if (case.disabledProperty == PROP_DISABLE_RESOURCES_READ) {
                expectedProperties.take(3)
            } else {
                expectedProperties
            }
            assertEquals(expectedChecks, checkedProperties)
            assertEquals(
                if ("manager" in case.expectedRoutes) listOf(true) else emptyList<Boolean>(),
                managerViewportFlags,
            )
            assertEquals(
                if ("impl" in case.expectedRoutes) listOf(true) else emptyList<Boolean>(),
                implViewportFlags,
            )

            val shouldInstallRead = "read" in case.expectedRoutes
            assertEquals(shouldInstallRead, readPolicies.size == 1)
            if (shouldInstallRead) {
                val readPolicy = readPolicies.single()
                assertEquals(
                    plan.resourcesReadPolicy.viewportHandlingEnabled,
                    readPolicy.viewportHandlingEnabled,
                )
                assertEquals(
                    plan.resourcesReadPolicy.configurationFontOverrideEnabled,
                    readPolicy.configurationFontOverrideEnabled,
                )
                assertEquals(
                    plan.resourcesReadPolicy.metricsTargetFontOverrideEnabled,
                    readPolicy.metricsTargetFontOverrideEnabled,
                )
                assertEquals(
                    case.disabledProperty != PROP_DISABLE_DISPLAY_READ,
                    readPolicy.displayViewportHandlingEnabled,
                )
            }
        }
    }

    @Test
    fun fontOnlyResourcesPlanKeepsImplAndReadRoutesWithoutViewportHandling() {
        val plan = buildPlan(
            viewportConfigured = false,
            viewportMode = ViewportApplyMode.OFF,
            fontScaleActive = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            hookDomainOverride = HookDomainOverride(
                true,
                setOf(FontHookDomainRegistry.ID_RESOURCES_FONT),
                emptySet(),
            ),
        )
        assertTrue(plan.resourcesHooksEnabled)
        assertFalse(plan.resourcesWriteHooksEnabled)
        assertTrue(plan.resourcesImplHookEnabled)
        assertTrue(plan.resourcesReadHooksEnabled)

        val installedRoutes = mutableListOf<String>()
        val checkedProperties = mutableListOf<String>()
        val implViewportFlags = mutableListOf<Boolean>()
        val readPolicies = mutableListOf<ResourcesReadHookPolicy>()

        ResourcesHookPlanInstaller.dispatch(
            plan = plan,
            packageName = PACKAGE_NAME,
            viewportHandlingEnabled = plan.viewportEnabled,
            isDebugPropertyPackageMatch = { propertyName, _ ->
                checkedProperties += propertyName
                false
            },
            installResourcesManager = { installedRoutes += "manager" },
            installResourcesImpl = { enabled ->
                installedRoutes += "impl"
                implViewportFlags += enabled
            },
            installResourcesRead = { readPolicy ->
                installedRoutes += "read"
                readPolicies += readPolicy
            },
            log = {},
        )

        assertEquals(listOf("impl", "read"), installedRoutes)
        assertEquals(
            listOf(PROP_DISABLE_RESOURCES_IMPL, PROP_DISABLE_RESOURCES_READ, PROP_DISABLE_DISPLAY_READ),
            checkedProperties,
        )
        assertEquals(listOf(false), implViewportFlags)
        val readPolicy = readPolicies.single()
        assertFalse(readPolicy.viewportHandlingEnabled)
        assertTrue(readPolicy.configurationFontOverrideEnabled)
        assertEquals(
            plan.resourcesReadPolicy.metricsTargetFontOverrideEnabled,
            readPolicy.metricsTargetFontOverrideEnabled,
        )
        assertTrue(readPolicy.displayViewportHandlingEnabled)
    }

    @Test
    fun planWithoutResourceHooksDoesNotQueryOrDispatchResourceRoutes() {
        val plan = buildPlan(
            viewportConfigured = false,
            viewportMode = ViewportApplyMode.OFF,
            fontScaleActive = false,
            fontMode = FontApplyMode.OFF,
        )
        assertFalse(plan.resourcesHooksEnabled)

        val installedRoutes = mutableListOf<String>()
        var debugPropertyChecks = 0
        ResourcesHookPlanInstaller.dispatch(
            plan = plan,
            packageName = PACKAGE_NAME,
            viewportHandlingEnabled = false,
            isDebugPropertyPackageMatch = { _, _ ->
                debugPropertyChecks++
                false
            },
            installResourcesManager = { installedRoutes += "manager" },
            installResourcesImpl = { installedRoutes += "impl" },
            installResourcesRead = { installedRoutes += "read" },
            log = {},
        )

        assertTrue(installedRoutes.isEmpty())
        assertEquals(0, debugPropertyChecks)
    }

    private fun viewportPlan(): HookExecutionPlan = buildPlan(
        viewportConfigured = true,
        viewportMode = ViewportApplyMode.COMPAT,
        fontScaleActive = false,
        fontMode = FontApplyMode.OFF,
    )

    private fun buildPlan(
        viewportConfigured: Boolean,
        viewportMode: String?,
        fontScaleActive: Boolean,
        fontMode: String?,
        hookDomainOverride: HookDomainOverride = HookDomainOverride.automatic(),
    ): HookExecutionPlan = HookExecutionPlanner.buildPlan(
        HookExecutionPlanner.BuildRequest(
            policy = HookRuntimePolicy.fromEffectiveSystemHookState(
                store = null,
                systemServerHooksEffectiveEnabled = false,
            ),
            packageName = PACKAGE_NAME,
            viewportConfigured = viewportConfigured,
            viewportMode = viewportMode,
            fontScaleActive = fontScaleActive,
            fontMode = fontMode,
            flutterSettingsFontEnabled = false,
            hyperOsNativeFlutterEnabled = false,
            hookDomainOverride = hookDomainOverride,
            debugOverride = DebugFontOverride.none(),
        ),
    )

    private data class DebugGateCase(
        val disabledProperty: String,
        val expectedRoutes: List<String>,
    )

    private companion object {
        const val PACKAGE_NAME = "com.example.resource-route"
        const val PROP_DISABLE_RESOURCES_MANAGER =
            "debug.dpis.viewport.disable_resources_manager_package"
        const val PROP_DISABLE_RESOURCES_IMPL =
            "debug.dpis.viewport.disable_resources_impl_package"
        const val PROP_DISABLE_RESOURCES_READ =
            "debug.dpis.viewport.disable_resources_read_package"
        const val PROP_DISABLE_DISPLAY_READ = "debug.dpis.viewport.disable_display_read_package"
    }
}
