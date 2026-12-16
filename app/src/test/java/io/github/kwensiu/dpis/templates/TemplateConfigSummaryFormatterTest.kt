package io.github.kwensiu.dpis.templates

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateConfigSummaryFormatterTest {
    @Test
    fun formatsConfiguredTemplateSummary() {
        val formatter = newFormatter { id ->
            TemplateConfigSummaryFormatter.TypefaceStatus.resolved(id, "Demo Font")
        }
        val value = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.relativeScale(112500),
            ViewportApplyMode.AUTO,
            120,
            FontApplyMode.FIELD_REWRITE,
            "font_demo",
            "resources_font",
        )

        val result = formatter.format(value)

        assertEquals("Interface 112.5% · Font 120% · Compat · Demo Font · Custom hook chain", result.summary())
        assertEquals(3, result.summaryParts.size)
        assertEquals("Interface 112.5%", result.summaryParts[0])
        assertEquals("Font 120% · Compat · Demo Font", result.summaryParts[1])
        assertEquals("Custom hook chain", result.summaryParts[2])
        assertFalse(result.typefaceStatus.missing)
    }

    @Test
    fun surfacesMissingTypefaceWithoutDroppingOtherSummaryParts() {
        val formatter = newFormatter { id -> TemplateConfigSummaryFormatter.TypefaceStatus.missing(id) }
        val value = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.absoluteDp(411),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            "font_missing",
            null,
        )

        val result = formatter.format(value)

        assertEquals("Interface 411dp · Compat", result.summary())
        assertEquals(1, result.summaryParts.size)
        assertEquals("Interface 411dp · Compat", result.summaryParts[0])
        assertTrue(result.typefaceStatus.missing)
        assertEquals("font_missing", result.typefaceStatus.typefaceId)
    }

    @Test
    fun modeOnlyValuesShowNoValueSummaryParts() {
        val value = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.off(),
            ViewportTargetType.ABSOLUTE_DP,
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.FIELD_REWRITE,
            null,
            null,
        )

        val result = newFormatter { null }.format(value)

        assertEquals("Interface No value · Width · Compat · Font No value · Compat", result.summary())
        assertEquals(2, result.summaryParts.size)
    }

    @Test
    fun viewportApplyModeOnlyShowsConfiguredStrategy() {
        val value = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.off(),
            ViewportTargetType.OFF,
            ViewportApplyMode.SYSTEM,
            null,
            FontApplyMode.OFF,
            null,
            null,
        )

        val result = newFormatter { null }.format(value)

        assertEquals("Interface No value · System", result.summary())
        assertEquals(1, result.summaryParts.size)
    }

    @Test
    fun autoViewportApplyModeDoesNotShowAsCustomSummary() {
        val value = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.relativeScale(100000),
            ViewportApplyMode.AUTO,
            null,
            FontApplyMode.OFF,
            null,
            null,
        )

        val result = newFormatter { null }.format(value)

        assertEquals("Interface 100%", result.summary())
        assertEquals(1, result.summaryParts.size)
    }

    @Test
    fun emptyTemplateUsesEmptySummary() {
        val result = newFormatter { null }.format(TemplateConfigValue.EMPTY)

        assertEquals("No custom values.", result.summary())
        assertTrue(result.summaryParts.isEmpty())
        assertFalse(result.typefaceStatus.missing)
    }

    @Test
    fun customSemanticsDropsDefaultModesBeforeSummary() {
        val rawValue = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.off(),
            ViewportTargetType.RELATIVE_SCALE,
            ViewportApplyMode.AUTO,
            null,
            FontApplyMode.SYSTEM_EMULATION,
            null,
            null,
        )

        val customValue = TemplateCustomSemantics.customValue(rawValue)
        val result = newFormatter { null }.format(rawValue)

        assertFalse(customValue.hasAnyValue())
        assertEquals("No custom values.", result.summary())
        assertTrue(result.summaryParts.isEmpty())
    }

    @Test
    fun missingTypefaceOnlyDoesNotCreateConfiguredSummaryPart() {
        val value = TemplateConfigValueAdapters.fromViewportTargetSpec(
            ViewportTargetSpec.off(),
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            "font_missing",
            null,
        )

        val result = newFormatter { id -> TemplateConfigSummaryFormatter.TypefaceStatus.missing(id) }
            .format(value)

        assertEquals("No custom values.", result.summary())
        assertTrue(result.summaryParts.isEmpty())
        assertTrue(result.typefaceStatus.missing)
        assertEquals("font_missing", result.typefaceStatus.typefaceId)
    }

    private fun newFormatter(resolver: TemplateConfigSummaryFormatter.TypefaceResolver) =
        TemplateConfigSummaryFormatter(TestText(), resolver)

    private class TestText : TemplateConfigSummaryFormatter.Text {
        override fun emptySummary() = "No custom values."
        override fun viewportSummary(detail: String?) = "Interface $detail"
        override fun viewportTargetTypeScale() = "Scale"
        override fun viewportTargetTypeWidth() = "Width"
        override fun fontSummary(detail: String?) = "Font $detail"
        override fun noValue() = "No value"
        override fun typeface(displayName: String?) = "Font style: $displayName"
        override fun hookDomains() = "Custom hook chain"
        override fun modeAuto() = "Auto"
        override fun modeSystem() = "System"
        override fun modeCompat() = "Compat"
    }
}
