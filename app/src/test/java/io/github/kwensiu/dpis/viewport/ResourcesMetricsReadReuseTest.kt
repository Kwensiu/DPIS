package io.github.kwensiu.dpis.viewport

import android.util.DisplayMetrics
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourcesMetricsReadReuseTest {
    @After
    fun tearDown() {
        ResourcesMetricsReadReuse.clearForTest()
    }

    @Test
    fun zeroGeometryIsNotAValidViewportSource() {
        val metrics = DisplayMetrics().apply {
            widthPixels = 0
            heightPixels = 2376
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            scaledDensity = density
        }

        assertFalse(ResourcesMetricsReadReuse.isValidViewportSource(metrics))
        assertFalse(
            ResourcesMetricsReadReuse.isValidViewportSource(
                436,
                metrics.density.toBits(),
                metrics.scaledDensity.toBits(),
                0,
                2376,
            ),
        )
    }

    @Test
    fun unchangedReadReusesUntilTheWindowExpires() {
        val scope = Any()

        assertFalse(matches(scope, 1_000L))
        remember(scope, 1_000L)

        assertTrue(matches(scope, 1_000L + 500_000_000L))
        assertFalse(matches(scope, 1_000L + ResourcesMetricsReadReuse.REUSE_TTL_NANOS))
    }

    @Test
    fun returnedMetricsAndGenerationDecideTheHit() {
        val scope = Any()
        remember(scope, 1_000L)

        assertTrue(matches(scope, 1_000L))
        assertFalse(
            ResourcesMetricsReadReuse.matchesDisplayMetrics(
                scope,
                320,
                3.0f.toBits(),
                3.0f.toBits(),
                1080,
                2208,
                1_000L,
            ),
        )
        assertFalse(matches(Any(), 1_000L))
        assertFalse(matches(null, 1_000L))
        ResourcesMetricsReadReuse.bump()
        assertFalse(matches(scope, 1_000L))
    }

    @Test
    fun slowPathReasonIsBoundToTheCacheDecision() {
        val firstScope = Any()
        assertEquals(
            ResourcesMetricsReadReuse.CacheMissReason.FIRST_SCOPE,
            decision(firstScope, 1_000L).missReason,
        )

        val configScope = Any()
        ResourcesMetricsReadReuse.remember(
            configScope,
            480,
            3.0f.toBits(),
            3.0f.toBits(),
            1080,
            2208,
            1_000L,
            configurationWidthDp = 432,
            configurationHeightDp = 883,
            configurationSmallestWidthDp = 432,
        )
        assertEquals(
            ResourcesMetricsReadReuse.CacheMissReason.CONFIG_CHANGED,
            decision(configScope, 1_001L, configurationWidthDp = 518).missReason,
        )

        val generationScope = Any()
        ResourcesMetricsReadReuse.remember(
            generationScope,
            480,
            3.0f.toBits(),
            3.0f.toBits(),
            1080,
            2208,
            1_000L,
            sourceDensityDpi = 480,
            sourceDensityBits = 3.0f.toBits(),
            sourceScaledDensityBits = 3.0f.toBits(),
            sourceWidthPx = 1080,
            sourceHeightPx = 2208,
        )
        ResourcesMetricsReadReuse.bump()
        assertEquals(
            ResourcesMetricsReadReuse.CacheMissReason.GENERATION_CHANGED,
            decision(generationScope, 1_001L).missReason,
        )

        val ttlScope = Any()
        ResourcesMetricsReadReuse.remember(
            ttlScope,
            480,
            3.0f.toBits(),
            3.0f.toBits(),
            1080,
            2208,
            1_000L,
            sourceDensityDpi = 480,
            sourceDensityBits = 3.0f.toBits(),
            sourceScaledDensityBits = 3.0f.toBits(),
            sourceWidthPx = 1080,
            sourceHeightPx = 2208,
        )
        assertEquals(
            ResourcesMetricsReadReuse.CacheMissReason.TTL_EXPIRED,
            decision(ttlScope, 1_000L + ResourcesMetricsReadReuse.REUSE_TTL_NANOS).missReason,
        )

        val otherScope = Any()
        remember(otherScope, 1_000L)
        val otherDecision = decision(otherScope, 1_001L, densityDpi = 320)
        assertEquals(ResourcesMetricsReadReuse.CacheMissReason.OTHER, otherDecision.missReason)
        assertEquals("source_density_changed", otherDecision.missDetail)
    }

    @Test
    fun oneDecisionEmitsOneAuthoritativeSourceChangedMiss() {
        val scope = Any()
        remember(scope, 1_000L)

        val result = decision(scope, 1_001L, densityDpi = 320)

        assertFalse(result.hit)
        assertEquals(
            "slow_path_resolve/source_changed",
            ResourcesMetricsReadReuse.slowPathLabel(result),
        )
    }

    @Test
    fun compatFixedPointRejectsSourceDriftEvenWhenLegacyFlagIsSet() {
        val scope = Any()
        ResourcesMetricsReadReuse.remember(
            scope,
            404,
            (404f / DisplayMetrics.DENSITY_DEFAULT).toBits(),
            (404f / DisplayMetrics.DENSITY_DEFAULT).toBits(),
            1080,
            2376,
            1_000L,
            configurationWidthDp = 400,
            configurationHeightDp = 880,
            configurationSmallestWidthDp = 400,
        )
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3.0f
            scaledDensity = 3.0f
            widthPixels = 1090
            heightPixels = 2398
        }

        assertFalse(
            ResourcesMetricsReadReuse.applyCachedConfiguration(
                scope,
                400,
                880,
                400,
                1.0f,
                metrics,
                1_000L + ResourcesMetricsReadReuse.REUSE_TTL_NANOS + 1L,
                allowSourceDrift = true,
            ),
        )
        assertEquals(480, metrics.densityDpi)
        assertEquals(1090, metrics.widthPixels)

        ResourcesMetricsReadReuse.bump()
        assertFalse(
            ResourcesMetricsReadReuse.applyCachedConfiguration(
                scope,
                400,
                880,
                400,
                1.0f,
                metrics,
                2_000L,
                allowSourceDrift = true,
            ),
        )
    }

    @Test
    fun cachedConfigurationReusesFontOnlyMetricsUntilInputChanges() {
        val scope = Any()
        ResourcesMetricsReadReuse.remember(
            scope,
            480,
            3.0f.toBits(),
            4.17f.toBits(),
            1080,
            2208,
            1_000L,
            sourceDensityDpi = 480,
            sourceDensityBits = 3.0f.toBits(),
            sourceScaledDensityBits = 3.0f.toBits(),
            sourceWidthPx = 1080,
            sourceHeightPx = 2208,
        )
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3.0f
            scaledDensity = 3.0f
            widthPixels = 1080
            heightPixels = 2208
        }

        assertTrue(
            ResourcesMetricsReadReuse.applyCachedConfiguration(
                scope,
                0,
                0,
                0,
                4.17f / 3.0f,
                metrics,
                1_001L,
                sourceDensityDpi = 480,
                sourceDensityBits = 3.0f.toBits(),
                sourceScaledDensityBits = 3.0f.toBits(),
                sourceWidthPx = 1080,
                sourceHeightPx = 2208,
            ),
        )
        assertEquals(4.17f, metrics.scaledDensity, 0.0001f)
        assertFalse(
            ResourcesMetricsReadReuse.applyCachedConfiguration(
                scope,
                0,
                0,
                0,
                1.0f,
                metrics,
                1_002L,
                sourceDensityDpi = 480,
                sourceDensityBits = 3.0f.toBits(),
                sourceScaledDensityBits = 3.0f.toBits(),
                sourceWidthPx = 1080,
                sourceHeightPx = 2208,
            ),
        )
    }

    private fun remember(scope: Any, nowNanos: Long) {
        ResourcesMetricsReadReuse.remember(
            scope,
            480,
            3.0f.toBits(),
            3.0f.toBits(),
            1080,
            2208,
            nowNanos,
        )
    }

    @Test
    fun scopeTransitionInvalidatesReuseBeforeReadingTheEntry() {
        val scope = Any()
        remember(scope, 1_000L)

        assertTrue(
            ResourcesMetricsReadReuse.matchesDisplayMetrics(
                scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208,
                1_001L, viewportScope = ViewportSourceSnapshot.SCOPE_DISPLAY,
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.matchesDisplayMetrics(
                scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208,
                1_002L, viewportScope = ViewportSourceSnapshot.SCOPE_WINDOW,
            ),
        )
        assertFalse(
            ResourcesMetricsReadReuse.matchesDisplayMetrics(
                scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208,
                1_003L, viewportScope = ViewportSourceSnapshot.SCOPE_UNKNOWN,
            ),
        )

        ResourcesMetricsReadReuse.remember(
            scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208, 1_004L,
            viewportScope = ViewportSourceSnapshot.SCOPE_WINDOW,
        )
        assertTrue(
            ResourcesMetricsReadReuse.matchesDisplayMetrics(
                scope, 480, 3.0f.toBits(), 3.0f.toBits(), 1080, 2208,
                1_005L, viewportScope = ViewportSourceSnapshot.SCOPE_WINDOW,
            ),
        )
    }

    private fun matches(scope: Any?, nowNanos: Long): Boolean {
        return ResourcesMetricsReadReuse.matchesDisplayMetrics(
            scope,
            480,
            3.0f.toBits(),
            3.0f.toBits(),
            1080,
            2208,
            nowNanos,
        )
    }

    private fun decision(
        scope: Any?,
        nowNanos: Long,
        densityDpi: Int = 480,
        configurationWidthDp: Int = 0,
    ): ResourcesMetricsReadReuse.DisplayMetricsDecision {
        return ResourcesMetricsReadReuse.displayMetricsDecision(
            scope,
            densityDpi,
            3.0f.toBits(),
            3.0f.toBits(),
            1080,
            2208,
            nowNanos,
            configurationWidthDp = configurationWidthDp,
        )
    }
}
