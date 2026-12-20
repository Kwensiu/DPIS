package io.github.kwensiu.dpis.runtime.probe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class RuntimeHotPathEvidenceSamplerTest {
    @Test
    public void rateLimitRemainsTimeBasedAfterHighHitCounts() {
        RuntimeHotPathEvidenceSampler sampler = new RuntimeHotPathEvidenceSampler();

        RuntimeHotPathEvidenceSampler.Sample first = sampler.sample("route|detail", "detail=value");

        assertTrue(first.emit);
        assertTrue(first.detail.contains("hitCount=1"));
        assertTrue(first.detail.contains("suppressedCount=0"));

        for (int i = 0; i < 48; i++) {
            RuntimeHotPathEvidenceSampler.Sample skipped =
                    sampler.sample("route|detail", "detail=value");
            assertFalse(skipped.emit);
        }

        RuntimeHotPathEvidenceSampler.Sample fiftieth =
                sampler.sample("route|detail", "detail=value");

        assertFalse(fiftieth.emit);
    }
}
