package io.github.kwensiu.dpis.config

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.EffectiveModeResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Test

class EffectiveModeResolverTest {
    @Test
    fun viewportEmulationTurnsOffWhenSystemHooksDisabled() {
        val mode = EffectiveModeResolver.resolveViewportMode(ViewportApplyMode.SYSTEM_EMULATION, false)

        assertEquals(ViewportApplyMode.OFF, mode)
    }

    @Test
    fun viewportAutoPrefersSystemWhenSystemHooksEnabled() {
        val mode = EffectiveModeResolver.resolveViewportMode(ViewportApplyMode.AUTO, true)

        assertEquals(ViewportApplyMode.SYSTEM, mode)
    }

    @Test
    fun viewportAutoFallsBackToCompatWhenSystemHooksDisabled() {
        val mode = EffectiveModeResolver.resolveViewportMode(ViewportApplyMode.AUTO, false)

        assertEquals(ViewportApplyMode.COMPAT, mode)
    }

    @Test
    fun fontEmulationTurnsOffWhenSystemHooksDisabled() {
        val mode = EffectiveModeResolver.resolveFontMode(FontApplyMode.SYSTEM_EMULATION, false)

        assertEquals(FontApplyMode.OFF, mode)
    }

    @Test
    fun replaceModesRemainUnchanged() {
        val viewportMode = EffectiveModeResolver.resolveViewportMode(ViewportApplyMode.FIELD_REWRITE, false)
        val fontMode = EffectiveModeResolver.resolveFontMode(FontApplyMode.FIELD_REWRITE, false)

        assertEquals(ViewportApplyMode.FIELD_REWRITE, viewportMode)
        assertEquals(FontApplyMode.FIELD_REWRITE, fontMode)
    }
}
