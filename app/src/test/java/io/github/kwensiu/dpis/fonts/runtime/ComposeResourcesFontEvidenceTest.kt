package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration
import io.github.kwensiu.dpis.runtime.font.ComposeResourcesFontEvidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeResourcesFontEvidenceTest {
    @Test
    fun knownComposeClassNamesClassifyAsCompose() {
        assertTrue(ComposeRuntimeClassifier.isKnownComposeViewClassName("androidx.compose.ui.platform.ComposeView"))
        assertTrue(ComposeRuntimeClassifier.isKnownComposeViewClassName("androidx.compose.ui.platform.AndroidComposeView"))
    }

    @Test
    fun nonComposeClassNamesDoNotClassifyAsCompose() {
        assertFalse(ComposeRuntimeClassifier.isKnownComposeViewClassName("android.widget.TextView"))
        assertFalse(ComposeRuntimeClassifier.isKnownComposeViewClassName("android.view.ViewGroup"))
        assertFalse(ComposeRuntimeClassifier.isKnownComposeViewClassName(null))
    }

    @Test
    fun currentRootWithoutComposeIsFalseEvenWhenAnotherRootHasCompose() {
        val staleRoot = node("android.widget.FrameLayout", node("androidx.compose.ui.platform.ComposeView"))
        val currentRoot = node("android.widget.FrameLayout", node("android.widget.TextView"))

        assertTrue(ComposeRuntimeClassifier.isComposeHeavy(staleRoot))
        assertFalse(ComposeRuntimeClassifier.isComposeHeavy(currentRoot))
    }

    @Test
    fun composeClassifierStopsAtTraversalDepthLimit() {
        var current = node("androidx.compose.ui.platform.ComposeView")
        repeat(40) { current = node("android.widget.FrameLayout", current) }

        assertFalse(ComposeRuntimeClassifier.isComposeHeavy(current))
    }

    @Test
    fun composeClassifierStopsAtTraversalNodeLimit() {
        val children = MutableList(520) { node("android.widget.TextView") }
        children[519] = node("androidx.compose.ui.platform.ComposeView")

        assertFalse(ComposeRuntimeClassifier.isComposeHeavy(node("android.widget.FrameLayout", *children.toTypedArray())))
    }

    @Test
    fun resourcesHandledComposeRequiresAllEvidence() {
        val plan = Arbitration.resolveDomainPlan(true, false)

        assertTrue(ComposeResourcesFontEvidence.isResourcesHandledCompose(plan, 1.5f, 2.0f, 3.0f, 1.5f, true))
    }

    @Test
    fun summaryExposesEachSchedulingEvidencePart() {
        val summary = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.5f, 2.0f, 3.0f, 1.5f, true,
        )

        assertTrue(summary.resourcesFontDomainEnabled)
        assertTrue(summary.fontScaleMatches)
        assertTrue(summary.scaledDensityRatioMatches)
        assertTrue(summary.composeHeavyCurrentRoot)
        assertTrue(summary.resourcesHandled)
        assertEquals(1.5f, summary.scaledDensityRatio, 0.0001f)
    }

    @Test
    fun partialSummaryDoesNotBecomeResourcesHandled() {
        val summary = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.5f, 2.0f, 3.0f, 1.5f, false,
        )

        assertTrue(summary.resourcesFontDomainEnabled)
        assertTrue(summary.fontScaleMatches)
        assertTrue(summary.scaledDensityRatioMatches)
        assertFalse(summary.composeHeavyCurrentRoot)
        assertFalse(summary.resourcesHandled)
    }

    @Test
    fun resourcesHandledComposeIsFalseWhenResourcesFontDomainDisabled() {
        assertFalse(
            ComposeResourcesFontEvidence.isResourcesHandledCompose(
                Arbitration.resolveDomainPlan(false, false), 1.5f, 2.0f, 3.0f, 1.5f, true,
            ),
        )
    }

    @Test
    fun resourcesHandledComposeIsFalseWhenFontScaleDoesNotMatch() {
        assertFalse(
            ComposeResourcesFontEvidence.isResourcesHandledCompose(
                Arbitration.resolveDomainPlan(true, false), 1.4f, 2.0f, 3.0f, 1.5f, true,
            ),
        )
    }

    @Test
    fun resourcesHandledComposeIsFalseWhenScaledDensityRatioDoesNotMatch() {
        assertFalse(
            ComposeResourcesFontEvidence.isResourcesHandledCompose(
                Arbitration.resolveDomainPlan(true, false), 1.5f, 2.0f, 2.5f, 1.5f, true,
            ),
        )
    }

    @Test
    fun resourcesHandledComposeIsFalseWhenCurrentRootIsNotComposeHeavy() {
        assertFalse(
            ComposeResourcesFontEvidence.isResourcesHandledCompose(
                Arbitration.resolveDomainPlan(true, false), 1.5f, 2.0f, 3.0f, 1.5f, false,
            ),
        )
    }

    private fun node(className: String, vararg children: FakeNode) = FakeNode(className, children.toList())

    private class FakeNode(
        private val className: String,
        private val children: List<FakeNode>,
    ) : ComposeRuntimeClassifier.ViewTreeNode {
        override fun className() = className
        override fun children(): List<ComposeRuntimeClassifier.ViewTreeNode> = children
    }
}
