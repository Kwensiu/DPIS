package io.github.kwensiu.dpis.config

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RuntimePropertyConfigPreferencesTest {
    @Test
    fun legacyCompatFontPropertyDefaultsToSystemEmulationWithoutMode() {
        assertEquals(
            FontApplyMode.SYSTEM_EMULATION,
            RuntimePropertyConfigPreferences.resolveRuntimeFontModeForTest(
                200, FontApplyMode.OFF, null,
            ),
        )
    }

    @Test
    fun forceFontPropertyDefaultsToFieldRewriteWithoutMode() {
        assertEquals(
            FontApplyMode.FIELD_REWRITE,
            RuntimePropertyConfigPreferences.resolveRuntimeFontModeForTest(
                200, FontApplyMode.OFF, 200,
            ),
        )
    }

    @Test
    fun explicitCompatFontModeOverridesPropertyOrigin() {
        assertEquals(
            FontApplyMode.SYSTEM_EMULATION,
            RuntimePropertyConfigPreferences.resolveRuntimeFontModeForTest(
                200, FontApplyMode.SYSTEM_EMULATION, 200,
            ),
        )
        assertEquals(
            FontApplyMode.FIELD_REWRITE,
            RuntimePropertyConfigPreferences.resolveRuntimeFontModeForTest(
                200, FontApplyMode.FIELD_REWRITE, null,
            ),
        )
    }

    @Test
    fun legacyMainProcessTreatsAutoAsCompatOnlyForAbsoluteViewportTargets() {
        val route = RuntimePropertyConfigPreferences.AutoViewportRuntimeRoute.ANY_ENABLED_TARGET

        assertEquals(
            ViewportApplyMode.AUTO,
            RuntimePropertyConfigPreferences.resolveRuntimeViewportModeForTest(
                ViewportApplyMode.AUTO, ViewportTargetSpec.relativeScale(150000), route,
            ),
        )
        assertEquals(
            ViewportApplyMode.COMPAT,
            RuntimePropertyConfigPreferences.resolveRuntimeViewportModeForTest(
                ViewportApplyMode.AUTO, ViewportTargetSpec.absoluteDp(500), route,
            ),
        )
        assertEquals(
            ViewportApplyMode.AUTO,
            RuntimePropertyConfigPreferences.resolveRuntimeViewportModeForTest(
                ViewportApplyMode.AUTO, ViewportTargetSpec.off(), route,
            ),
        )
    }

    @Test
    fun modernRuntimeMirrorKeepsAutoRelativeScaleForSystemOwnedRoute() {
        assertEquals(
            ViewportApplyMode.AUTO,
            RuntimePropertyConfigPreferences.resolveRuntimeViewportModeForTest(
                ViewportApplyMode.AUTO,
                ViewportTargetSpec.relativeScale(150000),
                RuntimePropertyConfigPreferences.AutoViewportRuntimeRoute.ANY_ENABLED_TARGET,
            ),
        )
    }

    @Test
    fun emptyRuntimeMirrorDoesNotMarkPackageConfiguredFromGlobalFlagsOnly() {
        val runtimePreferences = RuntimePropertyConfigPreferences(
            "com.example.alwaysrunning",
            RuntimePropertyConfigPreferences.AutoViewportRuntimeRoute.ANY_ENABLED_TARGET,
            0,
        )
        val store = DpisConfigStore(runtimePreferences, 0)

        assertFalse(
            ConfigSnapshotLoader.fromStore(store).isConfigured("com.example.alwaysrunning"),
        )
    }
}
