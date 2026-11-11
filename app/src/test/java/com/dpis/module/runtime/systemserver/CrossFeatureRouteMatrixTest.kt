package com.dpis.module.runtime.systemserver

import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.HookDomainOverride
import com.dpis.module.runtime.systemserver.selection.ConfigSelection
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CrossFeatureRouteMatrixTest {
    /** Viewport and font routes keep independent system-server ownership in every supported combination. */
    @Test
    fun viewportAndFontModesKeepIndependentRouteOwnership() {
        for (case in routeCases()) {
            val config = configFor(case)
            val systemViewport = ConfigSelection.hasSystemServerViewportOverride(config)
            val systemFont = ConfigSelection.hasSystemServerFontOverride(config)
            val selected = ConfigSelection.selectConfigForSystemServerEntry(null, config)

            assertEquals("case=" + case.label, case.systemViewport, systemViewport)
            assertEquals("case=" + case.label, case.systemFont, systemFont)
            if (case.systemViewport || case.systemFont) {
                assertNotNull("case=" + case.label + " needs a system route", selected)
            } else {
                assertNull("case=" + case.label + " must stay in app routes", selected)
            }
        }
    }

    /** A system-owned viewport must not promote a compat-only font, and a system font must not promote compat viewport. */
    @Test
    fun mixedSystemAndCompatModesDoNotPromoteTheOtherFeature() {
        val systemViewportCompatFont = configFor(
            RouteCase(
                label = "system-viewport+compat-font",
                viewportMode = ViewportApplyMode.SYSTEM,
                fontMode = FontApplyMode.FIELD_REWRITE,
                systemViewport = true,
                systemFont = false,
            ),
        )
        assertEquals(
            true,
            ConfigSelection.hasSystemServerViewportOverride(systemViewportCompatFont),
        )
        assertEquals(
            false,
            ConfigSelection.hasSystemServerFontOverride(systemViewportCompatFont),
        )

        val compatViewportSystemFont = configFor(
            RouteCase(
                label = "compat-viewport+system-font",
                viewportMode = ViewportApplyMode.COMPAT,
                fontMode = FontApplyMode.SYSTEM_EMULATION,
                systemViewport = false,
                systemFont = true,
            ),
        )
        assertEquals(
            false,
            ConfigSelection.hasSystemServerViewportOverride(compatViewportSystemFont),
        )
        assertEquals(
            true,
            ConfigSelection.hasSystemServerFontOverride(compatViewportSystemFont),
        )
    }

    private fun routeCases(): List<RouteCase> = listOf(
        RouteCase("off+off", ViewportApplyMode.OFF, FontApplyMode.OFF, false, false),
        RouteCase("off+system-font", ViewportApplyMode.OFF, FontApplyMode.SYSTEM_EMULATION, false, true),
        RouteCase("off+compat-font", ViewportApplyMode.OFF, FontApplyMode.FIELD_REWRITE, false, false),
        RouteCase("system-viewport+off", ViewportApplyMode.SYSTEM, FontApplyMode.OFF, true, false),
        RouteCase("system+system", ViewportApplyMode.SYSTEM, FontApplyMode.SYSTEM_EMULATION, true, true),
        RouteCase("system+compat", ViewportApplyMode.SYSTEM, FontApplyMode.FIELD_REWRITE, true, false),
        RouteCase("compat-viewport+off", ViewportApplyMode.COMPAT, FontApplyMode.OFF, false, false),
        RouteCase("compat+system-font", ViewportApplyMode.COMPAT, FontApplyMode.SYSTEM_EMULATION, false, true),
        RouteCase("compat+compat", ViewportApplyMode.COMPAT, FontApplyMode.FIELD_REWRITE, false, false),
        RouteCase("auto-viewport+off", ViewportApplyMode.AUTO, FontApplyMode.OFF, true, false),
        RouteCase("auto+system-font", ViewportApplyMode.AUTO, FontApplyMode.SYSTEM_EMULATION, true, true),
        RouteCase("auto+compat", ViewportApplyMode.AUTO, FontApplyMode.FIELD_REWRITE, true, false),
    )

    private fun configFor(case: RouteCase): PerAppDisplayConfig = PerAppDisplayConfig(
        "com.example.route." + case.label.replace('+', '_'),
        if (case.viewportMode == ViewportApplyMode.OFF) {
            ViewportTargetSpec.off()
        } else {
            ViewportTargetSpec.relativeScale(150_000)
        },
        case.viewportMode,
        if (case.fontMode == FontApplyMode.OFF) 0 else 120,
        case.fontMode,
        true,
        HookDomainOverride.automatic(),
    )

    private data class RouteCase(
        val label: String,
        val viewportMode: String,
        val fontMode: String,
        val systemViewport: Boolean,
        val systemFont: Boolean,
    )
}
