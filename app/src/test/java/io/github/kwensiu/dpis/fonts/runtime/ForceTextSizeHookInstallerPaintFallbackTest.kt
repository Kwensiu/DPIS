package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.fonts.diagnostics.ProvenanceTracker
import io.github.kwensiu.dpis.runtime.font.ForceTextSizeHookInstaller
import org.junit.Assert.assertEquals
import org.junit.Test

class ForceTextSizeHookInstallerPaintFallbackTest {
    @Test
    fun paintFallbackDoesNotRewriteRawPixelsAtIdentityFactor() {
        val decision =
            ForceTextSizeHookInstaller.resolvePaintFallbackDecisionForTest(
                Any(),
                26f,
                18f,
                1.0f,
                false,
            )

        assertEquals(ForceTextSizeHookInstaller.PaintFallbackAction.OBSERVE, decision.action)
        assertEquals(26f, decision.adjustedPx, 0f)
    }

    @Test
    fun paintFallbackDecisionWritesUnknownPaintWhenIndependent() {
        val decision = ForceTextSizeHookInstaller.resolvePaintFallbackDecisionForTest(
            Any(), 18f, 18f, 2.0f, false,
        )

        assertEquals(ForceTextSizeHookInstaller.PaintFallbackAction.WRITE, decision.action)
        assertEquals(36f, decision.adjustedPx, 0.0001f)
    }

    @Test
    fun paintFallbackDecisionOnlyObservesWhenStrongerDomainOwnsWrite() {
        val decision = ForceTextSizeHookInstaller.resolvePaintFallbackDecisionForTest(
            Any(), 18f, 18f, 2.0f, true,
        )

        assertEquals(ForceTextSizeHookInstaller.PaintFallbackAction.OBSERVE, decision.action)
        assertEquals(18f, decision.adjustedPx, 0.0001f)
    }

    @Test
    fun paintFallbackDecisionKeepsKnownAppliedPaint() {
        val paint = Any()
        val first = ForceTextSizeHookInstaller.resolvePaintFallbackDecisionForTest(
            paint, 18f, 18f, 2.0f, false,
        )
        ProvenanceTracker.recordApplied(paint, first.adjustedPx, 2.0f)

        val second = ForceTextSizeHookInstaller.resolvePaintFallbackDecisionForTest(
            paint, 36f, 36f, 2.0f, false,
        )

        assertEquals(ForceTextSizeHookInstaller.PaintFallbackAction.KEEP, second.action)
        assertEquals(36f, second.adjustedPx, 0.0001f)
    }
}
