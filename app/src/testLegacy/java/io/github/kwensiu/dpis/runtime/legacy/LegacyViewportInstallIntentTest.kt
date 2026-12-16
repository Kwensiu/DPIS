package io.github.kwensiu.dpis.runtime.legacy

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.hookdomain.Registry
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.DebugFontOverride
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyViewportInstallIntentTest {
    @Test
    fun resolvesLegacyRoutesForSystemAndCompatModes() {
        val system = build(
            systemHooksEnabled = true,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.SYSTEM,
        )
        val systemIntent = LegacyViewportInstallIntentResolver.resolve(system, PACKAGE_NAME) { _, _ -> false }
        assertFalse(systemIntent.routes.getValue("display").selected)
        assertEquals("system-mode", systemIntent.routes.getValue("display").reason)
        assertFalse(systemIntent.routes.getValue("windowMetrics").selected)
        assertFalse(systemIntent.routes.getValue("compatDisplayDensity").selected)

        val compat = build(
            systemHooksEnabled = false,
            viewportEnabled = true,
            viewportMode = ViewportApplyMode.AUTO,
        )
        assertEquals(ViewportApplyMode.COMPAT, compat.resolvedViewportMode)
        val compatIntent = LegacyViewportInstallIntentResolver.resolve(compat, PACKAGE_NAME) { _, _ -> false }
        assertTrue(compatIntent.routes.getValue("display").selected)
        assertTrue(compatIntent.routes.getValue("windowMetrics").selected)
        assertTrue(compatIntent.routes.getValue("compatDisplayDensity").selected)
        assertFalse(compatIntent.routes.getValue("qqManagerMetricsSupplement").selected)
        assertEquals("modern-only-route", compatIntent.routes.getValue("qqManagerMetricsSupplement").reason)

        val readSuppressed = LegacyViewportInstallIntentResolver.resolve(compat, PACKAGE_NAME) { property, _ ->
            property == "debug.dpis.viewport.disable_resources_read_package"
        }
        assertFalse(readSuppressed.routes.getValue("resourcesRead").selected)
        assertEquals("debug-disabled", readSuppressed.routes.getValue("resourcesRead").reason)
    }

    @Test
    fun keepsFontOnlyResourceRoutesSeparateFromViewportWrites() {
        val fontOnly = build(
            systemHooksEnabled = false,
            viewportEnabled = false,
            viewportMode = ViewportApplyMode.OFF,
            fontEnabled = true,
            fontMode = FontApplyMode.FIELD_REWRITE,
            override = HookDomainOverride(true, setOf(Registry.ID_RESOURCES_FONT), emptySet()),
        )
        val intent = LegacyViewportInstallIntentResolver.resolve(fontOnly, PACKAGE_NAME) { _, _ -> false }
        assertFalse(intent.routes.getValue("resourcesImpl").selected)
        assertEquals("font-only-resources-route", intent.routes.getValue("resourcesImpl").reason)
        assertTrue(intent.routes.getValue("resourcesImplFontOnly").selected)

        val readSuppressed = LegacyViewportInstallIntentResolver.resolve(fontOnly, PACKAGE_NAME) { property, _ ->
            property == "debug.dpis.viewport.disable_resources_read_package"
        }
        assertFalse(readSuppressed.routes.getValue("resourcesReadFontOnly").selected)
        assertEquals("debug-disabled", readSuppressed.routes.getValue("resourcesReadFontOnly").reason)
    }

    private fun build(
        systemHooksEnabled: Boolean,
        viewportEnabled: Boolean,
        viewportMode: String,
        fontEnabled: Boolean = false,
        fontMode: String = FontApplyMode.OFF,
        override: HookDomainOverride = HookDomainOverride.automatic(),
    ): HookExecutionPlan {
        val store = DpisConfigStore(FakePrefs())
        store.setSystemServerSafeModeEnabled(false)
        store.setSystemServerHooksEnabled(systemHooksEnabled)
        store.setGlobalLogEnabled(false)
        return HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
                policy = HookRuntimePolicy.fromStore(store),
                packageName = PACKAGE_NAME,
                viewportConfigured = viewportEnabled,
                viewportMode = viewportMode,
                fontScaleActive = fontEnabled,
                fontMode = fontMode,
                flutterSettingsFontEnabled = false,
                hyperOsNativeFlutterEnabled = false,
                hookDomainOverride = override,
                debugOverride = DebugFontOverride.none(),
            ),
        )
    }

    private companion object {
        const val PACKAGE_NAME = "com.example.app"
    }
}
