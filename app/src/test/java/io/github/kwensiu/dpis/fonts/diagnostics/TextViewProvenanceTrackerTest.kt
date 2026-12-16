package io.github.kwensiu.dpis.fonts.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextViewProvenanceTrackerTest {
    @Test
    fun recordsResourcesHandledTextViewAsStrongProvenance() {
        val textView = Any()
        TextViewProvenanceTracker.recordResourcesHandled(textView, 36f, 2.0f)

        val entry = checkNotNull(TextViewProvenanceTracker.snapshotForTest(textView))
        assertEquals(18f, entry.basePx, 0.0001f)
        assertEquals(36f, entry.appliedPx, 0.0001f)
        assertEquals(2.0f, entry.factorAtApply, 0.0001f)
        assertEquals(TextViewProvenanceTracker.Source.RESOURCE_FONT_SCALE, entry.source)
        assertEquals(TextViewProvenanceTracker.UnitKind.SP, entry.unitKind)
        assertTrue(TextViewProvenanceTracker.hasStrongerProvenanceForCurrentPxFallback(textView, 2.0f))
    }

    @Test
    fun recordsSpRewriteAsStrongProvenance() {
        val textView = Any()
        TextViewProvenanceTracker.recordApplied(
            textView,
            18f,
            36f,
            2.0f,
            TextViewProvenanceTracker.Source.TEXTVIEW_SP_REWRITE,
            TextViewProvenanceTracker.UnitKind.SP,
        )

        val entry = checkNotNull(TextViewProvenanceTracker.snapshotForTest(textView))
        assertEquals(18f, entry.basePx, 0.0001f)
        assertEquals(36f, entry.appliedPx, 0.0001f)
        assertEquals(TextViewProvenanceTracker.Source.TEXTVIEW_SP_REWRITE, entry.source)
        assertTrue(TextViewProvenanceTracker.hasStrongerProvenanceForCurrentPxFallback(textView, 2.0f))
    }

    @Test
    fun recordsAbsoluteRewriteAsStrongProvenance() {
        val textView = Any()
        TextViewProvenanceTracker.recordApplied(
            textView,
            20f,
            30f,
            1.5f,
            TextViewProvenanceTracker.Source.TEXTVIEW_ABSOLUTE_REWRITE,
            TextViewProvenanceTracker.UnitKind.ABSOLUTE,
        )

        val entry = checkNotNull(TextViewProvenanceTracker.snapshotForTest(textView))
        assertEquals(20f, entry.basePx, 0.0001f)
        assertEquals(30f, entry.appliedPx, 0.0001f)
        assertEquals(TextViewProvenanceTracker.Source.TEXTVIEW_ABSOLUTE_REWRITE, entry.source)
        assertTrue(TextViewProvenanceTracker.hasStrongerProvenanceForCurrentPxFallback(textView, 1.5f))
    }

    @Test
    fun currentPxFallbackEntryDoesNotBlockItself() {
        val textView = Any()
        TextViewProvenanceTracker.recordApplied(
            textView,
            20f,
            30f,
            1.5f,
            TextViewProvenanceTracker.Source.TEXTVIEW_CURRENT_PX_FALLBACK,
            TextViewProvenanceTracker.UnitKind.UNKNOWN,
        )

        assertFalse(TextViewProvenanceTracker.hasStrongerProvenanceForCurrentPxFallback(textView, 1.5f))
    }

    @Test
    fun factorMismatchInvalidatesStrongerProvenanceCheck() {
        val textView = Any()
        TextViewProvenanceTracker.recordApplied(
            textView,
            18f,
            36f,
            2.0f,
            TextViewProvenanceTracker.Source.TEXTVIEW_SP_REWRITE,
            TextViewProvenanceTracker.UnitKind.SP,
        )

        assertFalse(TextViewProvenanceTracker.hasStrongerProvenanceForCurrentPxFallback(textView, 1.5f))
    }

    @Test
    fun nullAndInvalidInputsAreIgnored() {
        TextViewProvenanceTracker.recordResourcesHandled(null, 36f, 2.0f)
        TextViewProvenanceTracker.recordApplied(
            null,
            18f,
            36f,
            2.0f,
            TextViewProvenanceTracker.Source.TEXTVIEW_SP_REWRITE,
            TextViewProvenanceTracker.UnitKind.SP,
        )

        assertNull(TextViewProvenanceTracker.snapshotForTest(null))
    }
}
