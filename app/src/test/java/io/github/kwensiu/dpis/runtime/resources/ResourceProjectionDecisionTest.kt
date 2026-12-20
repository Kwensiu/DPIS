package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.viewport.model.ConfigurationDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsPixelPolicy
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionScope
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionTarget
import io.github.kwensiu.dpis.viewport.model.ResourceSourceBaseline
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceProjectionDecisionTest {
    @After
    fun clearRegistry() {
        ResourceProjectionRegistry.clearForHotReload()
    }

    @Test
    fun compatKeepsConfigurationDensityAndProjectsTargetMetricsForOneIdentity() {
        val source = ResourceSourceBaseline(
            widthDp = 360,
            heightDp = 800,
            smallestWidthDp = 360,
            configurationDensityDpi = 480,
            metricsDensityDpi = 400,
            widthPx = 1080,
            heightPx = 2400,
        )
        val decision = ResourceProjectionDecision(
            generation = 3L,
            scope = ResourceProjectionScope.DISPLAY,
            source = source,
            target = ResourceProjectionTarget(428, 875, 428, 404, 1080, 2208),
            configurationDensityPolicy = ConfigurationDensityPolicy.SOURCE,
            metricsDensityPolicy = MetricsDensityPolicy.TARGET,
            metricsPixelPolicy = MetricsPixelPolicy.DISPLAY,
            writable = true,
            reason = "bound_identity",
        )
        val configuration = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 800
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2400
            densityDpi = 400
            density = 2.5f
        }

        assertTrue(ResourceProjectionApplier.applyConfiguration(decision, configuration))
        assertEquals(428, configuration.screenWidthDp)
        assertEquals(875, configuration.screenHeightDp)
        assertEquals(480, configuration.densityDpi)
        assertTrue(ResourceProjectionApplier.applyMetrics(decision, metrics, fontScale = 1.1f))
        assertEquals(404, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)
        assertEquals(404f / 160f * 1.1f, metrics.readScaledDensity(), 0.0001f)
    }

    @Test
    fun windowMetricsApplyTheirOwnPixelGeometryWhenDensityAlreadyMatches() {
        val source = ResourceSourceBaseline(
            widthDp = 360,
            heightDp = 736,
            smallestWidthDp = 360,
            configurationDensityDpi = 480,
            metricsDensityDpi = 436,
            widthPx = 1080,
            heightPx = 1920,
        )
        val decision = ResourceProjectionDecision(
            generation = 4L,
            scope = ResourceProjectionScope.WINDOW,
            source = source,
            target = ResourceProjectionTarget(396, 705, 396, 436, 1080, 1920),
            configurationDensityPolicy = ConfigurationDensityPolicy.SOURCE,
            metricsDensityPolicy = MetricsDensityPolicy.TARGET,
            metricsPixelPolicy = MetricsPixelPolicy.WINDOW,
            writable = true,
            reason = "bound_identity",
        )
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2208
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density)
        }

        assertTrue(ResourceProjectionApplier.applyMetrics(decision, metrics, fontScale = 1f))
        assertEquals(436, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
        assertFalse(ResourceProjectionApplier.applyMetrics(decision, metrics, fontScale = 1f))
    }

    @Test
    fun metricsAlreadyMatchSkipsStableDisplayProjectionButRejectsPixelMismatch() {
        val decision = ResourceProjectionDecision(
            generation = 1L,
            scope = ResourceProjectionScope.DISPLAY,
            source = null,
            target = ResourceProjectionTarget(396, 810, 396, 436, 1080, 2208),
            configurationDensityPolicy = ConfigurationDensityPolicy.SOURCE,
            metricsDensityPolicy = MetricsDensityPolicy.TARGET,
            metricsPixelPolicy = MetricsPixelPolicy.DISPLAY,
            writable = true,
            reason = "bound_identity",
        )
        val metrics = DisplayMetrics().apply {
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density * 1.1f)
            widthPixels = 1080
            heightPixels = 2208
        }

        assertTrue(
            ResourceProjectionApplier.metricsAlreadyMatch(
                decision,
                metrics,
                fontScale = 1.1f
            )
        )
        metrics.heightPixels = 1920
        assertFalse(
            ResourceProjectionApplier.metricsAlreadyMatch(
                decision,
                metrics,
                fontScale = 1.1f
            )
        )
    }

    @Test
    fun repeatedBindingKeepsOriginalSourceWhenScopeBecomesKnown() {
        val identity = Any()
        val packageName = "com.example.app"
        val baseline = ResourceProjectionRegistry.bind(
            identity, packageName, 9L,
            configuration(360, 800, 480), metrics(1080, 2400, 480),
        )
        assertNotNull(baseline)

        val transition = ResourceProjectionRegistry.observeScope(
            identity, packageName, 9L, ResourceProjectionScope.WINDOW, confirmed = true,
        )
        assertTrue(transition.accepted)
        val repeated = ResourceProjectionRegistry.bind(
            identity, packageName, 9L,
            configuration(400, 900, 480), metrics(1200, 2700, 480),
        )

        assertSame(baseline, repeated)
        assertSame(baseline, ResourceProjectionRegistry.baselineFor(identity, packageName, 9L))
        assertEquals(ResourceSourceBaseline(360, 800, 360, 480, 480, 1080, 2400), repeated)
    }

    @Test
    fun equalButDistinctResourceIdentitiesKeepSeparateBaselines() {
        val first = EqualIdentity(1)
        val second = EqualIdentity(1)

        ResourceProjectionRegistry.bind(
            first,
            "com.example.app",
            9L,
            configuration(360, 800, 480),
            metrics(1080, 2400, 480),
        )
        ResourceProjectionRegistry.bind(
            second,
            "com.example.app",
            9L,
            configuration(420, 900, 400),
            metrics(1260, 2700, 400),
        )

        assertEquals(360, ResourceProjectionRegistry.baselineFor(first, "com.example.app", 9L)?.widthDp)
        assertEquals(420, ResourceProjectionRegistry.baselineFor(second, "com.example.app", 9L)?.widthDp)
    }

    @Test
    fun resourceIdentitiesKeepIndependentBaselinesAndScopeEpisodes() {
        val first = Any()
        val second = Any()
        val firstConfiguration = configuration(360, 800, 480)
        val secondConfiguration = configuration(420, 900, 400)

        assertNotNull(
            ResourceProjectionRegistry.bind(
                first, "com.example.app", 9L, firstConfiguration,
                metrics(1080, 2400, 400),
            ),
        )
        assertNotNull(
            ResourceProjectionRegistry.bind(
                second, "com.example.app", 9L, secondConfiguration,
                metrics(1260, 2700, 400),
            ),
        )
        assertEquals(
            360,
            ResourceProjectionRegistry.baselineFor(first, "com.example.app", 9L)?.widthDp,
        )
        assertEquals(
            420,
            ResourceProjectionRegistry.baselineFor(second, "com.example.app", 9L)?.widthDp,
        )

        val firstDisplay = ResourceProjectionRegistry.observeScope(
            first, "com.example.app", 9L, ResourceProjectionScope.DISPLAY, confirmed = false,
        )
        val secondWindow = ResourceProjectionRegistry.observeScope(
            second, "com.example.app", 9L, ResourceProjectionScope.WINDOW, confirmed = false,
        )
        val staleWindow = ResourceProjectionRegistry.observeScope(
            first, "com.example.app", 9L, ResourceProjectionScope.WINDOW, confirmed = false,
        )

        assertTrue(firstDisplay.accepted)
        assertTrue(secondWindow.accepted)
        assertFalse(staleWindow.accepted)
        assertEquals(1L, firstDisplay.episode)
        assertEquals(1L, secondWindow.episode)
    }

    @Test
    fun missingIdentityDoesNotFabricateAnEpisode() {
        val transition = ResourceProjectionRegistry.observeScope(
            null,
            "com.example.app",
            9L,
            ResourceProjectionScope.DISPLAY,
            confirmed = true,
        )

        assertFalse(transition.accepted)
        assertNull(transition.episode)
    }

    @Test
    fun unknownScopeDoesNotExposeAnUninitializedEpisode() {
        val transition = ResourceProjectionRegistry.observeScope(
            Any(),
            "com.example.app",
            9L,
            ResourceProjectionScope.UNKNOWN,
            confirmed = false,
        )

        assertFalse(transition.accepted)
        assertNull(transition.episode)
    }

    @Test
    fun refusedScopeTransitionInvalidatesPriorProjectionDecision() {
        val identity = Any()
        val packageName = "com.example.app"
        val generation = 9L
        val sourceConfiguration = configuration(360, 800, 480)
        val sourceMetrics = metrics(1080, 2400, 480)
        assertNotNull(
            ResourceProjectionRegistry.bind(
                identity,
                packageName,
                generation,
                sourceConfiguration,
                sourceMetrics,
            ),
        )
        ResourceProjectionRegistry.observeScope(
            identity,
            packageName,
            generation,
            ResourceProjectionScope.DISPLAY,
            confirmed = false,
        )
        ResourceProjectionRegistry.rememberDecision(
            identity,
            packageName,
            ResourceProjectionRegistry.decisionFor(
                identity,
                packageName,
                generation,
                ResourceProjectionScope.DISPLAY,
                ResourceProjectionTarget(396, 880, 396, 436, 1080, 2400),
                ConfigurationDensityPolicy.SOURCE,
                MetricsDensityPolicy.TARGET,
                MetricsPixelPolicy.DISPLAY,
            ),
        )
        assertNotNull(
            ResourceProjectionRegistry.decisionForResource(
                identity,
                identity,
                packageName,
                generation
            )
        )

        val refused = ResourceProjectionRegistry.observeScope(
            identity,
            packageName,
            generation,
            ResourceProjectionScope.WINDOW,
            confirmed = false,
        )
        assertFalse(refused.accepted)
        assertTrue(
            ResourceProjectionRegistry.invalidateDecisionForScopeTransition(
                identity,
                packageName,
                generation,
                ResourceProjectionScope.WINDOW,
                refused,
            ),
        )
        assertNull(
            ResourceProjectionRegistry.decisionForResource(
                identity,
                identity,
                packageName,
                generation
            )
        )
    }

    @Test
    fun rejectsDpGeometryThatCannotFitItsSourcePixels() {
        val rejected = ResourceProjectionRegistry.bind(
            Any(),
            "com.example.app",
            1L,
            configuration(4931, 10050, 480),
            metrics(1080, 2208, 480),
        )

        assertNull(rejected)
    }

    private fun configuration(width: Int, height: Int, densityDpi: Int) =
        Configuration().apply {
            screenWidthDp = width
            screenHeightDp = height
            smallestScreenWidthDp = width
            this.densityDpi = densityDpi
        }

    private class EqualIdentity(private val value: Int) {
        override fun equals(other: Any?): Boolean = other is EqualIdentity && value == other.value
        override fun hashCode(): Int = value
    }

    private fun metrics(width: Int, height: Int, densityDpi: Int) =
        DisplayMetrics().apply {
            widthPixels = width
            heightPixels = height
            this.densityDpi = densityDpi
            density = densityDpi / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        }
}
