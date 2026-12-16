package io.github.kwensiu.dpis.runtime.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the lazy-detail contract of [RuntimeHotPathEvidenceSampler].
 *
 * The sampler sits behind `Resources.getDisplayMetrics` and `Configuration` callbacks,
 * which run thousands of times per session. Building the evidence text before the rate
 * limiter could answer "skip" allocated two strings per call; on device that appeared as
 * sustained GC pressure (110 young collections in 30 s with the read route installed,
 * 19 without) rather than as useful evidence.
 */
class LazyHotPathEvidenceSamplerTest {
    @Test
    fun firstSampleIsEmittedAndBuildsItsDetailOnce() {
        val sampler = RuntimeHotPathEvidenceSampler()
        val key = RuntimeHotPathEvidenceSampler.Key("skip", "metrics", "com.example", "no_target")

        var detailBuilds = 0
        val emit = sampler.sample(key) {
            detailBuilds++
            "detail"
        }

        assertTrue(emit.emit)
        assertEquals(1, detailBuilds)
        assertEquals("detail, hitCount=1, suppressedCount=0", emit.detail)
    }

    @Test
    fun suppressedSampleDoesNotBuildItsDetail() {
        val sampler = RuntimeHotPathEvidenceSampler()
        val key = RuntimeHotPathEvidenceSampler.Key("skip", "metrics", "com.example", "no_target")

        sampler.sample(key) { "first" }
        var detailBuilds = 0
        repeat(10) {
            val sample = sampler.sample(key) {
                detailBuilds++
                "detail"
            }
            assertFalse(sample.emit)
        }

        assertEquals("a suppressed sample must not build its detail", 0, detailBuilds)
    }

    @Test
    fun distinctKeyPartsAreDistinctBuckets() {
        val sampler = RuntimeHotPathEvidenceSampler()
        val first = sampler.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", "metrics", "com.example.a", "no_target"),
        ) { "a" }
        val second = sampler.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", "metrics", "com.example.b", "no_target"),
        ) { "b" }

        assertTrue("each package keeps its own first hit", first.emit)
        assertTrue("a different package is not suppressed by its neighbour", second.emit)
    }

    @Test
    fun equalKeyPartsShareOneBucket() {
        val sampler = RuntimeHotPathEvidenceSampler()
        val emit = sampler.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", "metrics", "com.example", "no_target"),
        ) { "first" }
        val suppressed = sampler.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", "metrics", "com.example", "no_target"),
        ) { "second" }

        assertTrue(emit.emit)
        assertFalse("an equal key must reuse the same bucket", suppressed.emit)
    }
}
