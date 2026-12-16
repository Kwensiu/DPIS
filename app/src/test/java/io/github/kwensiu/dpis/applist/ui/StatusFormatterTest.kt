package io.github.kwensiu.dpis.applist.ui

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusFormatterTest {
    private val englishLabels = StatusFormatter.Labels(
        "Injected", "Not injected", "Enabled", "Disabled", "Not enabled", "Not installed",
        "No value", "System", "Compat", "Interface", "Interface", "Font", "WeChat DPI",
        Locale.US,
    )
    private val chineseLabels = StatusFormatter.Labels(
        "已注入", "未注入", "已启用", "已禁用", "未启用", "未安装", "空数值", "系统", "兼容",
        "界面", "界面", "字体", "微信 DPI", Locale.CHINA,
    )

    @Test
    fun formatsOutOfScopeDisabledStateWithLabels() {
        assertEquals(
            "Not injected | Not enabled",
            StatusFormatter.format(englishLabels, input(false, null, null, null, FontApplyMode.OFF, null, true)),
        )
    }

    @Test
    fun formatsInScopeEnabledStateWithLabels() {
        assertEquals(
            "Injected | Interface 320dp(System) | Font[C] 115%(System)",
            StatusFormatter.format(
                englishLabels,
                input(true, 320, ViewportApplyMode.SYSTEM_EMULATION, 115, FontApplyMode.SYSTEM_EMULATION, "font_roboto", true),
            ),
        )
    }

    @Test
    fun formatsFontOnlyStateWithChineseLabels() {
        assertEquals(
            "未注入 | 未启用 | 字体[C] 110%(兼容)",
            StatusFormatter.format(
                chineseLabels,
                input(false, null, ViewportApplyMode.OFF, 110, FontApplyMode.FIELD_REWRITE, "font_noto", true),
            ),
        )
    }

    @Test
    fun formatsDpisDisabledStateWithLabels() {
        assertEquals(
            "Injected | Disabled",
            StatusFormatter.format(
                englishLabels,
                input(true, 360, ViewportApplyMode.SYSTEM_EMULATION, 120, FontApplyMode.SYSTEM_EMULATION, "font_roboto", false),
            ),
        )
    }

    @Test
    fun formatsCompactStatusWithoutStringStripping() {
        assertEquals(
            "Injected | Interface 320dp | Font[C] 115%",
            StatusFormatter.formatCompact(
                englishLabels,
                input(true, 320, ViewportApplyMode.SYSTEM_EMULATION, 115, FontApplyMode.SYSTEM_EMULATION, "font_roboto", true),
            ),
        )
    }

    @Test
    fun hidesStatusScopeSegmentWhenScopeCannotBeRead() {
        assertEquals(
            "Interface 320dp",
            StatusFormatter.formatCompact(
                englishLabels,
                input(false, false, 320, ViewportApplyMode.FIELD_REWRITE, null, FontApplyMode.OFF, null, true),
            ),
        )
    }

    @Test
    fun warnsViewportEmulationWhenSystemHooksDisabled() {
        assertTrue(StatusFormatter.shouldWarnViewportEmulation(360, ViewportApplyMode.SYSTEM_EMULATION, false, true))
    }

    @Test
    fun doesNotWarnViewportEmulationWhenSystemHooksEnabled() {
        assertFalse(StatusFormatter.shouldWarnViewportEmulation(360, ViewportApplyMode.SYSTEM_EMULATION, true, true))
    }

    @Test
    fun warnsFontEmulationWhenSystemHooksDisabled() {
        assertTrue(StatusFormatter.shouldWarnFontEmulation(120, FontApplyMode.SYSTEM_EMULATION, false, true))
    }

    @Test
    fun doesNotWarnAnyEmulationWhenDpisDisabled() {
        assertFalse(StatusFormatter.shouldWarnViewportEmulation(360, ViewportApplyMode.SYSTEM_EMULATION, false, false))
        assertFalse(StatusFormatter.shouldWarnFontEmulation(120, FontApplyMode.SYSTEM_EMULATION, false, false))
    }

    @Test
    fun warnsOnlyViewportSegmentWhenOnlyViewportEmulationFails() {
        val text = "Injected | Interface 360dp | Font[C] 120%"
        val ranges = StatusFormatter.resolveWarnSegmentRanges(text, true, false)
        assertEquals(1, ranges.size)
        assertArrayEquals(resolveExpectedRange(text, "Interface 360dp"), ranges[0])
    }

    @Test
    fun warnsOnlyFontSegmentWhenOnlyFontEmulationFails() {
        val text = "Injected | Interface 360dp | Font[C] 120%"
        val ranges = StatusFormatter.resolveWarnSegmentRanges(text, false, true)
        assertEquals(1, ranges.size)
        assertArrayEquals(resolveExpectedRange(text, "Font[C] 120%"), ranges[0])
    }

    @Test
    fun warnsBothSegmentsWhenBothEmulationsFail() {
        val text = "Injected | Interface 360dp | Font[C] 120%"
        val ranges = StatusFormatter.resolveWarnSegmentRanges(text, true, true)
        assertEquals(2, ranges.size)
        assertArrayEquals(resolveExpectedRange(text, "Interface 360dp"), ranges[0])
        assertArrayEquals(resolveExpectedRange(text, "Font[C] 120%"), ranges[1])
    }

    @Test
    fun warnsSegmentsWhenScopeSegmentIsHidden() {
        val text = "Interface 106% | Font 115%"
        val ranges = StatusFormatter.resolveWarnSegmentRanges(text, true, true)
        assertEquals(2, ranges.size)
        assertArrayEquals(resolveExpectedRange(text, "Interface 106%"), ranges[0])
        assertArrayEquals(resolveExpectedRange(text, "Font 115%"), ranges[1])
    }

    @Test
    fun warnsOnlyViewportSegmentWhenScopeAndFontSegmentsAreHidden() {
        val text = "Interface 320dp"
        val ranges = StatusFormatter.resolveWarnSegmentRanges(text, true, false)
        assertEquals(1, ranges.size)
        assertArrayEquals(resolveExpectedRange(text, "Interface 320dp"), ranges[0])
    }

    @Test
    fun returnsNoRangesWhenNoSegmentNeedsWarning() {
        val text = "Injected | Interface 360dp | Font 120%"
        val ranges = StatusFormatter.resolveWarnSegmentRanges(text, false, false)
        assertEquals(0, ranges.size)
    }

    @Test
    fun formatsRelativeScaleCompactStatus() {
        assertEquals(
            "Injected | Interface 106% | Font 115%",
            StatusFormatter.formatCompact(
                englishLabels,
                input(true, true, ViewportTargetSpec.relativeScale(106000), ViewportApplyMode.AUTO, 115, FontApplyMode.SYSTEM_EMULATION, null, true),
            ),
        )
    }

    @Test
    fun compactHidesCustomTypefaceWithoutFontScaleWhenViewportHasValue() {
        assertEquals(
            "Injected | Interface 100%",
            StatusFormatter.formatCompact(
                englishLabels,
                input(true, true, ViewportTargetSpec.relativeScale(100000), ViewportApplyMode.AUTO, null, FontApplyMode.OFF, "font_roboto", true),
            ),
        )
    }

    @Test
    fun compactInstalledConfiguredWithoutNumericValueShowsNoValue() {
        assertEquals(
            "Injected | No value",
            StatusFormatter.formatCompact(
                englishLabels,
                input(true, true, true, ViewportTargetSpec.off(), ViewportApplyMode.SYSTEM_EMULATION, null, FontApplyMode.SYSTEM_EMULATION, null, true, false, null),
            ),
        )
    }

    @Test
    fun compactUninstalledConfiguredWithoutNumericValueShowsNotInstalledNoValue() {
        assertEquals(
            "未安装 | 空数值",
            StatusFormatter.formatCompact(
                chineseLabels,
                input(false, true, false, ViewportTargetSpec.off(), ViewportApplyMode.SYSTEM_EMULATION, null, FontApplyMode.SYSTEM_EMULATION, null, true, false, null),
            ),
        )
    }

    @Test
    fun compactWechatDpiOnlyShowsAppSpecificValue() {
        assertEquals(
            "已注入 | 微信 DPI 440",
            StatusFormatter.formatCompact(
                chineseLabels,
                input(true, true, true, ViewportTargetSpec.off(), ViewportApplyMode.OFF, null, FontApplyMode.OFF, null, true, true, 440),
            ),
        )
    }

    @Test
    fun compactHidesModeOnlyFontWhenViewportHasValue() {
        assertEquals(
            "Injected | Interface 360dp",
            StatusFormatter.formatCompact(
                englishLabels,
                input(true, true, ViewportTargetSpec.absoluteDp(360), ViewportApplyMode.AUTO, null, FontApplyMode.SYSTEM_EMULATION, null, true),
            ),
        )
    }

    @Test
    fun compactHidesModeOnlyViewportWhenFontHasValue() {
        assertEquals(
            "Injected | Font 115%",
            StatusFormatter.formatCompact(
                englishLabels,
                input(true, true, null as ViewportTargetSpec?, ViewportApplyMode.SYSTEM_EMULATION, 115, FontApplyMode.SYSTEM_EMULATION, null, true),
            ),
        )
    }

    private fun resolveExpectedRange(fullText: String, segmentText: String): IntArray {
        val expectedStart = fullText.indexOf(segmentText)
        assertTrue(expectedStart >= 0)
        return intArrayOf(expectedStart, expectedStart + segmentText.length)
    }

    private fun input(
        inScope: Boolean,
        viewportWidthDp: Int?,
        viewportMode: String?,
        fontScalePercent: Int?,
        fontMode: String?,
        typefaceId: String?,
        dpisEnabled: Boolean,
    ) = StatusFormatter.StatusInput(
        inScope, viewportWidthDp, viewportMode, fontScalePercent, fontMode, typefaceId, dpisEnabled,
    )

    private fun input(
        inScope: Boolean,
        scopeKnown: Boolean,
        viewportWidthDp: Int?,
        viewportMode: String?,
        fontScalePercent: Int?,
        fontMode: String?,
        typefaceId: String?,
        dpisEnabled: Boolean,
    ) = StatusFormatter.StatusInput(
        inScope, scopeKnown, viewportWidthDp, viewportMode, fontScalePercent, fontMode, typefaceId, dpisEnabled,
    )

    private fun input(
        inScope: Boolean,
        scopeKnown: Boolean,
        viewportTargetSpec: ViewportTargetSpec?,
        viewportMode: String?,
        fontScalePercent: Int?,
        fontMode: String?,
        typefaceId: String?,
        dpisEnabled: Boolean,
    ) = StatusFormatter.StatusInput(
        inScope, scopeKnown, viewportTargetSpec, viewportMode, fontScalePercent, fontMode, typefaceId, dpisEnabled,
    )

    private fun input(
        inScope: Boolean,
        scopeKnown: Boolean,
        installed: Boolean,
        viewportTargetSpec: ViewportTargetSpec?,
        viewportMode: String?,
        fontScalePercent: Int?,
        fontMode: String?,
        typefaceId: String?,
        dpisEnabled: Boolean,
        appSpecificConfigActive: Boolean,
        wechatDpi: Int?,
    ) = StatusFormatter.StatusInput(
        inScope,
        scopeKnown,
        installed,
        viewportTargetSpec,
        viewportMode,
        fontScalePercent,
        fontMode,
        typefaceId,
        dpisEnabled,
        appSpecificConfigActive,
        wechatDpi,
    )
}
