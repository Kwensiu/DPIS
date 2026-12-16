package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration
import io.github.kwensiu.dpis.runtime.font.ComposeResourcesFontEvidence
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ResourcesFontSchedulerTest {
    @After
    fun tearDown() {
        ResourcesFontScheduler.clearForTest()
    }

    @Test
    fun resourcesHandledComposeSuppressesResourcesFontToObservedBaseScale() {
        val evidence = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.5f, 3.0f, 4.5f, 1.5f, true,
        )
        val target = FontScaleOverride.Result(1.5f, 1.5f, 150, false)
        val resources = Any()
        ResourcesFontScheduler.observe("com.example.compose", "root-a", resources, evidence, 1.5f, 1.5f, 1_000L)

        val result = ResourcesFontScheduler.maybeSuppressResourcesFont(resources, "com.example.compose", target, 1_100L)

        assertEquals(1.5f, result.original, 0.0001f)
        assertEquals(1.0f, result.effective, 0.0001f)
    }

    @Test
    fun nonComposeObservationClearsSuppression() {
        val plan = Arbitration.resolveDomainPlan(true, false)
        val handled = ComposeResourcesFontEvidence.summarize(plan, 1.5f, 3.0f, 4.5f, 1.5f, true)
        val nonCompose = ComposeResourcesFontEvidence.summarize(plan, 1.5f, 3.0f, 4.5f, 1.5f, false)
        val target = FontScaleOverride.Result(1.5f, 1.5f, 150, false)
        val resources = Any()
        ResourcesFontScheduler.observe("com.example.compose", "root-a", resources, handled, 1.5f, 1.5f, 1_000L)
        ResourcesFontScheduler.observe("com.example.compose", "root-a", resources, nonCompose, 1.5f, 1.5f, 1_100L)

        val result = ResourcesFontScheduler.maybeSuppressResourcesFont(resources, "com.example.compose", target, 1_200L)

        assertEquals(1.5f, result.effective, 0.0001f)
    }

    @Test
    fun suppressionPersistsWithoutTimeExpiry() {
        val evidence = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.5f, 3.0f, 4.5f, 1.5f, true,
        )
        val target = FontScaleOverride.Result(1.5f, 1.5f, 150, false)
        val resources = Any()
        ResourcesFontScheduler.observe("com.example.compose", "root-a", resources, evidence, 1.5f, 1.5f, 1_000L)

        val result = ResourcesFontScheduler.maybeSuppressResourcesFont(resources, "com.example.compose", target, 60_000L)

        assertEquals(1.0f, result.effective, 0.0001f)
    }

    @Test
    fun resourcesReadConflictEventSuppressesResourcesFont() {
        val target = FontScaleOverride.Result(1.4f, 1.4f, 140, false)
        val resources = Any()
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example.compose", 1.0f, 1.4f)
        val first = ResourcesFontScheduler.maybeSuppressResourcesFont(resources, "com.example.compose", target, 1_100L)
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example.compose", 1.4f, 1.4f)
        val second = ResourcesFontScheduler.maybeSuppressResourcesFont(resources, "com.example.compose", target, 1_200L)

        assertEquals(1.4f, first.effective, 0.0001f)
        assertEquals(1.4f, second.effective, 0.0001f)
    }

    @Test
    fun targetFactorChangeStartsANewResourcesReadEventBoundary() {
        val resources = Any()
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example.compose", 1.0f, 1.4f)
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example.compose", 1.4f, 1.4f)

        val oldTarget = ResourcesFontScheduler.maybeSuppressMetricsFontScale(resources, "com.example.compose", 1.4f, 1.4f)
        val newTarget = ResourcesFontScheduler.maybeSuppressMetricsFontScale(resources, "com.example.compose", 1.5f, 1.5f)

        assertEquals(1.4f, oldTarget, 0.0001f)
        assertEquals(1.5f, newTarget, 0.0001f)
    }

    @Test
    fun conflictEventPropagatesAcrossResourceScopesWithinPackage() {
        val resourcesA = Any()
        val resourcesB = Any()
        val target = FontScaleOverride.Result(1.4f, 1.4f, 140, false)
        ResourcesFontScheduler.observeResourcesFontScale(resourcesA, "com.example.compose", 1.0f, 1.4f)
        ResourcesFontScheduler.observeResourcesFontScale(resourcesA, "com.example.compose", 1.4f, 1.4f)

        val result = ResourcesFontScheduler.maybeSuppressResourcesFont(resourcesB, "com.example.compose", target, 1_200L)

        assertEquals(1.4f, result.effective, 0.0001f)
    }

    @Test
    fun metricsFontScaleUsesSuppressedBaseScale() {
        val evidence = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.5f, 3.0f, 4.5f, 1.5f, true,
        )
        val resources = Any()
        ResourcesFontScheduler.observe("com.example.compose", "root-a", resources, evidence, 1.5f, 1.5f, 1_000L)

        val result = ResourcesFontScheduler.maybeSuppressMetricsFontScale(resources, "com.example.compose", 1.5f, 1_100L)

        assertEquals(1.0f, result, 0.0001f)
    }

    @Test
    fun packageOnlyObservationDoesNotSuppressResourcesFont() {
        val evidence = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.5f, 3.0f, 4.5f, 1.5f, true,
        )
        val target = FontScaleOverride.Result(1.5f, 1.5f, 150, false)
        ResourcesFontScheduler.observe("com.example.compose", evidence, 1.5f, 1.5f, 1_000L)

        val result = ResourcesFontScheduler.maybeSuppressResourcesFont("com.example.compose", target, 1_100L)

        assertEquals(1.5f, result.effective, 0.0001f)
    }

    @Test
    fun resourceScopesStayIndependentWithinPackage() {
        val evidence = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.5f, 3.0f, 4.5f, 1.5f, true,
        )
        val target = FontScaleOverride.Result(1.5f, 1.5f, 150, false)
        val resourcesA = Any()
        val resourcesB = Any()
        ResourcesFontScheduler.observe("com.example.compose", "root-a", resourcesA, evidence, 1.5f, 1.5f, 1_000L)
        ResourcesFontScheduler.observe("com.example.compose", "root-b", resourcesB, evidence, 1.8f, 1.5f, 1_100L)

        val oldResult = ResourcesFontScheduler.maybeSuppressResourcesFont(resourcesA, "com.example.compose", target, 1_200L)
        val newResult = ResourcesFontScheduler.maybeSuppressResourcesFont(resourcesB, "com.example.compose", target, 1_200L)

        assertEquals(1.0f, oldResult.effective, 0.0001f)
        assertEquals(1.2f, newResult.effective, 0.0001f)
    }

    @Test
    fun composeObservationDoesNotOverrideTargetSuppression() {
        val evidence = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.4f, 3.0f, 4.2f, 1.4f, true,
        )
        val resources = Any()
        val target = FontScaleOverride.Result(1.4f, 1.4f, 140, false)
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example.compose", 1.0f, 1.4f)
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example.compose", 1.4f, 1.4f)
        ResourcesFontScheduler.observe("com.example.compose", "root-a", resources, evidence, 1.4f, 1.4f, 1_300L)

        val result = ResourcesFontScheduler.maybeSuppressResourcesFont(resources, "com.example.compose", target, 1_400L)

        assertEquals(1.4f, result.effective, 0.0001f)
    }

    @Test
    fun nonComposeObservationDoesNotClearTargetSuppression() {
        val nonCompose = ComposeResourcesFontEvidence.summarize(
            Arbitration.resolveDomainPlan(true, false), 1.4f, 3.0f, 4.2f, 1.4f, false,
        )
        val resources = Any()
        val target = FontScaleOverride.Result(1.4f, 1.4f, 140, false)
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example.compose", 1.0f, 1.4f)
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example.compose", 1.4f, 1.4f)
        ResourcesFontScheduler.observe("com.example.compose", "root-a", resources, nonCompose, 1.4f, 1.4f, 1_300L)

        val result = ResourcesFontScheduler.maybeSuppressResourcesFont(resources, "com.example.compose", target, 1_400L)

        assertEquals(1.4f, result.effective, 0.0001f)
    }
}
