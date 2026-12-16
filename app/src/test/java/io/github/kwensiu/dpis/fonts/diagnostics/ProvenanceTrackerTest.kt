package io.github.kwensiu.dpis.fonts.diagnostics

import io.github.kwensiu.dpis.fonts.runtime.MutationScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvenanceTrackerTest {
    @Test
    fun recordsBaseAndLastAppliedForPaintLikeObject() {
        val paint = Any()
        val adjusted = ProvenanceTracker.resolveScaled(paint, 18f, 2.0f)
        ProvenanceTracker.recordApplied(paint, adjusted, 2.0f)

        val entry = checkNotNull(ProvenanceTracker.snapshotForTest(paint))
        assertEquals(18f, entry.basePx, 0.0001f)
        assertEquals(36f, checkNotNull(entry.lastAppliedPx), 0.0001f)
        assertEquals(2.0f, checkNotNull(entry.factorAtApply), 0.0001f)
        assertTrue(ProvenanceTracker.isKnownApplied(paint, 36f, 2.0f))
    }

    @Test
    fun unknownPaintWriteScalesWithoutTextViewProvenance() {
        val paint = Any()
        val adjusted = ProvenanceTracker.resolveScaled(paint, 18f, 2.0f)

        val entry = checkNotNull(ProvenanceTracker.snapshotForTest(paint))
        assertEquals(36f, adjusted, 0.0001f)
        assertEquals(18f, entry.basePx, 0.0001f)
        assertFalse(ProvenanceTracker.isKnownApplied(paint, 36f, 2.0f))
    }

    @Test
    fun invalidatesKnownAppliedWhenFactorChanges() {
        val paint = Any()
        val adjusted = ProvenanceTracker.resolveScaled(paint, 18f, 2.0f)
        ProvenanceTracker.recordApplied(paint, adjusted, 2.0f)

        assertFalse(ProvenanceTracker.isKnownApplied(paint, 36f, 1.5f))
    }

    @Test
    fun invalidatesKnownAppliedWhenCurrentSizeDriftedExternally() {
        val paint = Any()
        val adjusted = ProvenanceTracker.resolveScaled(paint, 18f, 2.0f)
        ProvenanceTracker.recordApplied(paint, adjusted, 2.0f)
        ProvenanceTracker.invalidateIfDrifted(paint, 20f)

        val entry = checkNotNull(ProvenanceTracker.snapshotForTest(paint))
        assertNull(entry.lastAppliedPx)
        assertNull(entry.factorAtApply)
        assertFalse(ProvenanceTracker.isKnownApplied(paint, 36f, 2.0f))
    }

    @Test
    fun doesNotTrustBaseTimesFactorCoincidenceAsAppliedProof() {
        val paint = Any()
        ProvenanceTracker.resolveScaled(paint, 18f, 2.0f)

        assertFalse(ProvenanceTracker.isKnownApplied(paint, 36f, 2.0f))
    }

    @Test
    fun keepsCurrentPaintTargetWhenUpstreamRepeatsBaseSize() {
        val paint = Any()
        val adjusted = ProvenanceTracker.resolveScaled(paint, 18f, 0.93f)
        ProvenanceTracker.recordApplied(paint, adjusted, 0.93f)
        val decision = MutationScheduler.decide(18f, 16.74f, adjusted, 0.93f, false, null, false)

        assertEquals(MutationScheduler.Action.KEEP_CURRENT, decision.action())
    }

    @Test
    fun differentPaintDoesNotInheritAnotherPaintsAppliedTarget() {
        val textViewPaint = Any()
        val otherPaint = Any()
        ProvenanceTracker.recordApplied(textViewPaint, 28.2f, 0.94f)

        assertTrue(ProvenanceTracker.isKnownApplied(textViewPaint, 28.2f, 0.94f))
        assertFalse(ProvenanceTracker.isKnownApplied(otherPaint, 28.2f, 0.94f))
    }

    @Test
    fun driftedCurrentSizeClearsAppliedMark() {
        val paint = Any()
        ProvenanceTracker.recordApplied(paint, 28.2f, 0.94f)
        ProvenanceTracker.invalidateIfDrifted(paint, 30f)

        assertFalse(ProvenanceTracker.isKnownApplied(paint, 28.2f, 0.94f))
    }

    @Test
    fun scaledValueAfterDriftIsTreatedAsAlreadyScaledSafetyNet() {
        val paint = Any()
        val adjusted = ProvenanceTracker.resolveScaled(paint, 18f, 2.0f)
        ProvenanceTracker.recordApplied(paint, adjusted, 2.0f)
        ProvenanceTracker.invalidateIfDrifted(paint, 20f)

        val resolved = ProvenanceTracker.resolveScaled(paint, 36f, 2.0f)
        val entry = checkNotNull(ProvenanceTracker.snapshotForTest(paint))
        assertEquals(36f, resolved, 0.0001f)
        assertEquals(18f, entry.basePx, 0.0001f)
        assertNull(entry.lastAppliedPx)
        assertFalse(ProvenanceTracker.isKnownApplied(paint, 36f, 2.0f))
    }

    @Test
    fun reusedPaintKeepsMultipleBaseSizesFromAmplifyingEachOther() {
        val paint = Any()
        val firstAdjusted = ProvenanceTracker.resolveScaled(paint, 37f, 1.5f)
        ProvenanceTracker.recordApplied(paint, firstAdjusted, 1.5f)
        val secondAdjusted = ProvenanceTracker.resolveScaled(paint, 36f, 1.5f)
        ProvenanceTracker.recordApplied(paint, secondAdjusted, 1.5f)
        val firstAppliedAgain = ProvenanceTracker.resolveScaled(paint, 55.5f, 1.5f)

        assertEquals(55.5f, firstAdjusted, 0.0001f)
        assertEquals(54f, secondAdjusted, 0.0001f)
        assertEquals(55.5f, firstAppliedAgain, 0.0001f)
    }

    @Test
    fun doesNotTreatHigherOrderScaledSizeAsSafetyNet() {
        val paint = Any()
        val adjusted = ProvenanceTracker.resolveScaled(paint, 37f, 1.5f)
        ProvenanceTracker.recordApplied(paint, adjusted, 1.5f)
        val resolved = ProvenanceTracker.resolveScaled(paint, 83.25f, 1.5f)

        assertEquals(124.875f, resolved, 0.0001f)
    }

    @Test
    fun rebasesWhenIncomingSizeChanges() {
        val paint = Any()
        ProvenanceTracker.resolveScaled(paint, 18f, 2.0f)
        val adjusted = ProvenanceTracker.resolveScaled(paint, 22f, 2.0f)

        val entry = checkNotNull(ProvenanceTracker.snapshotForTest(paint))
        assertEquals(44f, adjusted, 0.0001f)
        assertEquals(22f, entry.basePx, 0.0001f)
    }
}
