package io.github.kwensiu.dpis.viewport.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IdentityWeakMapTest {
    private data class Metrics(var dpi: Int)

    @Test
    fun equalMetricsKeepSeparateEntriesAcrossMutationAndRemoval() {
        val first = Metrics(480)
        val second = Metrics(480)
        val owners = IdentityWeakMap<String>()
        owners[first] = "first"
        owners[second] = "second"

        first.dpi = 512
        assertEquals("first", owners[first])
        owners[first] = "repaired"
        first.dpi = 480
        assertEquals("repaired", owners.remove(first))
        assertNull(owners[first])
        assertEquals("second", owners[second])
    }
}
