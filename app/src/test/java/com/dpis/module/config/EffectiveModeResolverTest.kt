package com.dpis.module.config

import com.dpis.module.fonts.runtime.FontApplyMode
import com.dpis.module.viewport.EffectiveModeResolver
import com.dpis.module.viewport.ViewportApplyMode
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
