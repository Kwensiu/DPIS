package io.github.kwensiu.dpis.settings.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageRowAnchorTest {
    private val anchor = LanguageRowAnchor()

    @Test
    fun languageChangeCorrectsReflowOnceAfterScaffoldAppliesInsets() {
        val chinese = anchor.Page()
        chinese.top = 950
        chinese.saveForRecreation(2088)

        val english = anchor.Page()
        assertTrue(english.beginRestore())
        english.top = 1082
        assertNull(english.correction(2136))
        english.top = 1202
        assertEquals(252, english.correction(2088))
        english.top = 900
        assertEquals(0, english.correction(2088))

        english.saveForRecreation(2088)
        val restored = anchor.Page()
        assertTrue(restored.beginRestore())
        restored.top = 648
        assertEquals(-252, restored.correction(2088))
        assertFalse(anchor.Page().beginRestore())
    }

    @Test
    fun missingScrollStateRestoresFromTheTopWithoutRetryingAtTheScrollBoundary() {
        val page = anchor.Page()
        page.top = 400
        page.saveForRecreation(2088)

        val restored = anchor.Page()
        assertTrue(restored.beginRestore())
        restored.top = 2994
        assertEquals(2594, restored.correction(2088))
        restored.top = 414
        assertEquals(0, restored.correction(2088))
    }

    @Test
    fun resizedWindowUsesTheNewViewportAfterOneDeferredDraw() {
        val page = anchor.Page()
        page.top = 600
        page.saveForRecreation(2088)

        val resized = anchor.Page()
        assertTrue(resized.beginRestore())
        resized.top = 800
        assertNull(resized.correction(1080))
        assertEquals(200, resized.correction(1080))
        assertEquals(0, resized.correction(1080))
    }

    @Test
    fun missingMeasurementReleasesDrawingAndIgnoresLateRowPlacement() {
        val page = anchor.Page()
        page.top = 600
        page.saveForRecreation(1080)

        val unmeasured = anchor.Page()
        assertTrue(unmeasured.beginRestore())
        assertNull(unmeasured.correction(1080))
        assertEquals(0, unmeasured.correction(1080))
        unmeasured.top = 800
        assertEquals(0, unmeasured.correction(1080))
    }

    @Test
    fun ordinaryRecreationAndUnmeasuredSelectionsLeaveScrollingAlone() {
        anchor.Page().top = 600
        val page = anchor.Page()
        assertFalse(page.beginRestore())
        page.saveForRecreation(2088)
        assertFalse(anchor.Page().beginRestore())
    }
}
