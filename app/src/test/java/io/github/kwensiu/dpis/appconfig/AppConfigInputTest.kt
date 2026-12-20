package io.github.kwensiu.dpis.appconfig

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigInputTest {
    @Test
    fun parsePositiveIntOrNull_validInput() {
        assertEquals(300, AppConfigInput.parsePositiveIntOrNull("300"))
        assertEquals(1, AppConfigInput.parsePositiveIntOrNull("1"))
    }

    @Test
    fun parsePositiveIntOrNull_invalidInput() {
        assertNull(AppConfigInput.parsePositiveIntOrNull(null))
        assertNull(AppConfigInput.parsePositiveIntOrNull(""))
        assertNull(AppConfigInput.parsePositiveIntOrNull("  "))
        assertNull(AppConfigInput.parsePositiveIntOrNull("0"))
        assertNull(AppConfigInput.parsePositiveIntOrNull("-1"))
        assertNull(AppConfigInput.parsePositiveIntOrNull("abc"))
    }

    @Test
    fun parseFontScalePercentOrNull_validRange() {
        assertEquals(50, AppConfigInput.parseFontScalePercentOrNull("50"))
        assertEquals(100, AppConfigInput.parseFontScalePercentOrNull("100"))
        assertEquals(300, AppConfigInput.parseFontScalePercentOrNull("300"))
    }

    @Test
    fun parseFontScalePercentOrNull_outOfRange() {
        assertNull(AppConfigInput.parseFontScalePercentOrNull("49"))
        assertNull(AppConfigInput.parseFontScalePercentOrNull("301"))
        assertNull(AppConfigInput.parseFontScalePercentOrNull("0"))
        assertNull(AppConfigInput.parseFontScalePercentOrNull(""))
    }

    @Test
    fun parseViewportTargetSpec_absoluteDp() {
        val spec = AppConfigInput.parseViewportTargetSpec("400", ViewportTargetType.ABSOLUTE_DP)
        assertTrue(spec.isAbsoluteDp())
        assertEquals(400, spec.absoluteWidthDp())
    }

    @Test
    fun parseViewportTargetSpec_relativeScale() {
        val spec = AppConfigInput.parseViewportTargetSpec("75", ViewportTargetType.RELATIVE_SCALE)
        assertTrue(spec.isRelativeScale())
        assertEquals(75000, spec.scaleMilliPercent())
    }

    @Test
    fun parseViewportTargetSpec_relativeScaleOutOfRange() {
        assertFalse(AppConfigInput.parseViewportTargetSpec("29", ViewportTargetType.RELATIVE_SCALE).isEnabled())
        assertFalse(AppConfigInput.parseViewportTargetSpec("301", ViewportTargetType.RELATIVE_SCALE).isEnabled())
    }

    @Test
    fun parseViewportTargetSpec_emptyReturnsOff() {
        assertFalse(AppConfigInput.parseViewportTargetSpec("", ViewportTargetType.ABSOLUTE_DP).isEnabled())
        assertFalse(AppConfigInput.parseViewportTargetSpec(null, ViewportTargetType.RELATIVE_SCALE).isEnabled())
    }

    @Test
    fun formatViewportInput_roundTrips() {
        assertEquals("400", AppConfigInput.formatViewportInput(ViewportTargetSpec.absoluteDp(400)))
        assertEquals("75", AppConfigInput.formatViewportInput(ViewportTargetSpec.relativeScale(75000)))
        assertEquals("", AppConfigInput.formatViewportInput(ViewportTargetSpec.off()))
    }

    @Test
    fun isViewportInputValid_emptyIsValid() {
        assertTrue(AppConfigInput.isViewportInputValid("", ViewportTargetType.ABSOLUTE_DP))
        assertTrue(AppConfigInput.isViewportInputValid(null, ViewportTargetType.RELATIVE_SCALE))
    }

    @Test
    fun isViewportInputValid_relativeScaleBounds() {
        assertTrue(AppConfigInput.isViewportInputValid("30", ViewportTargetType.RELATIVE_SCALE))
        assertTrue(AppConfigInput.isViewportInputValid("300", ViewportTargetType.RELATIVE_SCALE))
        assertFalse(AppConfigInput.isViewportInputValid("29", ViewportTargetType.RELATIVE_SCALE))
        assertFalse(AppConfigInput.isViewportInputValid("301", ViewportTargetType.RELATIVE_SCALE))
    }

    @Test
    fun isFontScaleInputValid_emptyIsValid() {
        assertTrue(AppConfigInput.isFontScaleInputValid(""))
        assertTrue(AppConfigInput.isFontScaleInputValid(null))
    }

    @Test
    fun isFontScaleInputValid_outOfRange() {
        assertFalse(AppConfigInput.isFontScaleInputValid("49"))
        assertFalse(AppConfigInput.isFontScaleInputValid("301"))
    }

    @Test
    fun initialViewportTargetType_absoluteDp() {
        assertEquals(
            ViewportTargetType.ABSOLUTE_DP,
            AppConfigInput.initialViewportTargetType(ViewportTargetSpec.absoluteDp(400)),
        )
    }

    @Test
    fun initialViewportTargetType_relativeScaleDefault() {
        assertEquals(
            ViewportTargetType.RELATIVE_SCALE,
            AppConfigInput.initialViewportTargetType(ViewportTargetSpec.relativeScale(75000)),
        )
        assertEquals(ViewportTargetType.RELATIVE_SCALE, AppConfigInput.initialViewportTargetType(null))
    }

    @Test
    fun initialFontMode_defaultsToSystemEmulation() {
        assertEquals(FontApplyMode.SYSTEM_EMULATION, AppConfigInput.initialFontMode(null))
        assertEquals(FontApplyMode.SYSTEM_EMULATION, AppConfigInput.initialFontMode(FontApplyMode.OFF))
    }

    @Test
    fun initialFontMode_preservesEnabled() {
        assertEquals(FontApplyMode.FIELD_REWRITE, AppConfigInput.initialFontMode(FontApplyMode.FIELD_REWRITE))
        assertEquals(FontApplyMode.SYSTEM_EMULATION, AppConfigInput.initialFontMode(FontApplyMode.SYSTEM_EMULATION))
    }
}
