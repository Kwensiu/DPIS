package io.github.kwensiu.dpis.ui.editor

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.kwensiu.dpis.ui.editor.editorSecondaryControlWidth

class EditorControlsLayoutTest {
    @Test
    fun sheetOnlyConsumesSpaceAlreadyOutsideItsCenteredSurface() = with(Density(2f)) {
        val fullWidth = editorSheetMargins(1200, 640.dp)
        assertEquals(0.dp, fullWidth.calculateLeftPadding(LayoutDirection.Ltr))
        assertEquals(0.dp, fullWidth.calculateRightPadding(LayoutDirection.Ltr))

        val centered = editorSheetMargins(1321, 640.dp)
        assertEquals(10.dp, centered.calculateLeftPadding(LayoutDirection.Ltr))
        assertEquals(10.5.dp, centered.calculateRightPadding(LayoutDirection.Ltr))
        assertEquals(10.5.dp, centered.calculateLeftPadding(LayoutDirection.Rtl))
        assertEquals(10.dp, centered.calculateRightPadding(LayoutDirection.Rtl))
    }

    @Test
    fun secondaryControlShrinksWithAvailableWidth() {
        assertEquals(140.8f, editorSecondaryControlWidth(360.dp, 8.dp, false).value, 0.01f)
        assertEquals(116.8f, editorSecondaryControlWidth(300.dp, 8.dp, false).value, 0.01f)
    }

    @Test
    fun secondaryControlNeverExceedsInputWidth() {
        val modeWidth = editorSecondaryControlWidth(250.dp, 8.dp, false)
        assertTrue(modeWidth <= (250.dp - 8.dp) / 2)
    }

    @Test
    fun landscapeSecondaryControlUsesAnEvenSplitBeforeTheCap() {
        assertEquals(146.dp, editorSecondaryControlWidth(300.dp, 8.dp, true))
        assertEquals(180.dp, editorSecondaryControlWidth(500.dp, 8.dp, true))
    }
}
