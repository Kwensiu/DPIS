package io.github.kwensiu.dpis.runtime.font

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(io.kotest.common.ExperimentalKotest::class)
class ResourcesFontSchedulerPropertyTest {
    @Before
    fun setUp() {
        ResourcesFontScheduler.clearForTest()
    }

    @After
    fun tearDown() {
        ResourcesFontScheduler.clearForTest()
    }

    @Test
    fun cachedResolutionRequiresMatchingOwnerPackageAndRouteInputs() = runBlocking {
        checkAll(
            PropTestConfig(seed = CACHE_KEY_SEED, iterations = PROPERTY_ITERATIONS),
            Arb.list(Arb.int(50..200), range = 3..3),
        ) { inputs ->
            ResourcesFontScheduler.clearForTest()

            val resourceScope = Any()
            val packageName = "com.example.font.${inputs[2]}"
            val routeGeneration = inputs[2].toLong()
            val currentFontScale = inputs[0] / 100f
            val targetPercent = inputs[1]
            val targetFactor = targetPercent / 100f
            val result = FontScaleOverride.Result(
                currentFontScale,
                targetFactor,
                targetPercent,
                currentFontScale != targetFactor,
            )
            val expectedStateVersion = ResourcesFontScheduler.stateVersion()

            ResourcesFontScheduler.rememberResolution(
                resourceScope,
                packageName,
                routeGeneration,
                currentFontScale,
                targetFactor,
                expectedStateVersion,
                result,
            )

            assertResultFieldsEqual(
                result,
                ResourcesFontScheduler.cachedResolution(
                    resourceScope,
                    packageName,
                    routeGeneration,
                    currentFontScale,
                    targetFactor,
                ),
            )
            assertNull(
                ResourcesFontScheduler.cachedResolution(
                    Any(), packageName, routeGeneration, currentFontScale, targetFactor,
                ),
            )
            assertNull(
                ResourcesFontScheduler.cachedResolution(
                    resourceScope,
                    "$packageName.other",
                    routeGeneration,
                    currentFontScale,
                    targetFactor,
                ),
            )
            assertNull(
                ResourcesFontScheduler.cachedResolution(
                    resourceScope,
                    packageName,
                    routeGeneration + 1L,
                    currentFontScale,
                    targetFactor,
                ),
            )
            assertNull(
                ResourcesFontScheduler.cachedResolution(
                    resourceScope,
                    packageName,
                    routeGeneration,
                    currentFontScale + 0.01f,
                    targetFactor,
                ),
            )
            assertNull(
                ResourcesFontScheduler.cachedResolution(
                    resourceScope,
                    packageName,
                    routeGeneration,
                    currentFontScale,
                    targetFactor + 0.01f,
                ),
            )
        }
        Unit
    }

    @Test
    fun boundedObservationSequencesAdvanceStateAndRejectStaleReceipts() = runBlocking {
        val packageNames = arrayOf(
            "com.example.font.sequence.a",
            "com.example.font.sequence.b",
        )

        checkAll(
            PropTestConfig(seed = STATE_SEQUENCE_SEED, iterations = PROPERTY_ITERATIONS),
            Arb.list(Arb.int(0..TRANSITIONS.lastIndex), range = 1..MAX_SEQUENCE_LENGTH),
        ) { sequence ->
            ResourcesFontScheduler.clearForTest()
            val scopes = arrayOf(Any(), Any())

            sequence.forEachIndexed { index, transitionIndex ->
                val transition = TRANSITIONS[transitionIndex]
                val resourceScope = scopes[transition.scopeIndex]
                val packageName = packageNames[transition.packageIndex]
                val routeGeneration = index.toLong() + 1L
                val targetFactor = transition.targetPercent / 100f
                val result = FontScaleOverride.Result(
                    transition.baseFontScale,
                    transition.baseFontScale * targetFactor,
                    transition.targetPercent,
                    true,
                )
                val versionBeforeTransition = ResourcesFontScheduler.stateVersion()

                ResourcesFontScheduler.rememberResolution(
                    resourceScope,
                    packageName,
                    routeGeneration,
                    transition.baseFontScale,
                    targetFactor,
                    versionBeforeTransition,
                    result,
                )
                assertResultFieldsEqual(
                    result,
                    ResourcesFontScheduler.cachedResolution(
                        resourceScope,
                        packageName,
                        routeGeneration,
                        transition.baseFontScale,
                        targetFactor,
                    ),
                )

                ResourcesFontScheduler.observeResourcesFontScale(
                    resourceScope,
                    packageName,
                    transition.baseFontScale,
                    targetFactor,
                )
                val versionAfterBaseObservation = ResourcesFontScheduler.stateVersion()
                assertTrue(versionAfterBaseObservation >= versionBeforeTransition)

                ResourcesFontScheduler.observeResourcesFontScale(
                    resourceScope,
                    packageName,
                    transition.baseFontScale * targetFactor,
                    targetFactor,
                )
                val versionAfterTargetObservation = ResourcesFontScheduler.stateVersion()
                assertTrue(versionAfterTargetObservation > versionBeforeTransition)
                assertTrue(versionAfterTargetObservation >= versionAfterBaseObservation)

                assertNull(
                    ResourcesFontScheduler.cachedResolution(
                        resourceScope,
                        packageName,
                        routeGeneration,
                        transition.baseFontScale,
                        targetFactor,
                    ),
                )
                ResourcesFontScheduler.rememberResolution(
                    resourceScope,
                    packageName,
                    routeGeneration,
                    transition.baseFontScale,
                    targetFactor,
                    versionBeforeTransition,
                    result,
                )
                assertNull(
                    ResourcesFontScheduler.cachedResolution(
                        resourceScope,
                        packageName,
                        routeGeneration,
                        transition.baseFontScale,
                        targetFactor,
                    ),
                )

                val probeScale = 0.73f
                assertEquals(
                    transition.baseFontScale * targetFactor,
                    ResourcesFontScheduler.maybeSuppressMetricsFontScale(
                        resourceScope,
                        packageName,
                        probeScale,
                        targetFactor,
                    ),
                    0.0001f,
                )
                // Resource read conflicts intentionally propagate across owners for one package.
                assertEquals(
                    transition.baseFontScale * targetFactor,
                    ResourcesFontScheduler.maybeSuppressMetricsFontScale(
                        Any(), packageName, probeScale, targetFactor,
                    ),
                    0.0001f,
                )
                assertEquals(
                    probeScale,
                    ResourcesFontScheduler.maybeSuppressMetricsFontScale(
                        resourceScope,
                        "$packageName.unobserved",
                        probeScale,
                        targetFactor,
                    ),
                    0.0001f,
                )
                assertEquals(
                    probeScale,
                    ResourcesFontScheduler.maybeSuppressMetricsFontScale(
                        resourceScope,
                        packageName,
                        probeScale,
                        targetFactor + 0.02f,
                    ),
                    0.0001f,
                )
            }
        }
        Unit
    }

    private fun assertResultFieldsEqual(
        expected: FontScaleOverride.Result,
        actual: FontScaleOverride.Result?,
    ) {
        assertNotNull(actual)
        val cached = requireNotNull(actual)
        assertEquals(expected.original, cached.original, 0f)
        assertEquals(expected.effective, cached.effective, 0f)
        assertEquals(expected.targetPercent, cached.targetPercent)
        assertEquals(expected.changed, cached.changed)
    }

    private data class Transition(
        val scopeIndex: Int,
        val packageIndex: Int,
        val baseFontScale: Float,
        val targetPercent: Int,
    )

    private companion object {
        const val CACHE_KEY_SEED = 77_2026L
        const val STATE_SEQUENCE_SEED = 77_770L
        const val PROPERTY_ITERATIONS = 64
        const val MAX_SEQUENCE_LENGTH = 24

        val TRANSITIONS = listOf(
            Transition(0, 0, 0.80f, 110),
            Transition(0, 0, 0.90f, 120),
            Transition(1, 0, 1.00f, 130),
            Transition(0, 1, 1.10f, 140),
            Transition(1, 1, 1.20f, 150),
            Transition(0, 1, 0.85f, 125),
            Transition(1, 0, 0.95f, 135),
            Transition(0, 0, 1.05f, 145),
        )
    }
}
