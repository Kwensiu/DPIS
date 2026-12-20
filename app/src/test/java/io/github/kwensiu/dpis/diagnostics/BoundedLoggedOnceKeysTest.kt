package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedLoggedOnceKeysTest {
    @Test
    fun evictsOldKeysAndKeepsTheMostRecentlyUsedKeysWithinCapacity() {
        val keys = BoundedLoggedOnceKeys(maxKeys = 32, shardCount = 1)
        keys.add("old-resource")

        repeat(10_000) { index ->
            assertTrue(keys.add("resource-$index"))
        }

        assertEquals(32, keys.size())
        assertFalse(keys.add("resource-9999"))
        assertTrue(keys.add("old-resource"))
        assertFalse(keys.add("old-resource"))
        assertEquals(32, keys.size())

        keys.clear()
        assertEquals(0, keys.size())
    }

    @Test
    fun capacitiesBelowShardCountStillSuppressResidentDuplicates() {
        val keys = BoundedLoggedOnceKeys(maxKeys = 1)

        assertTrue(keys.add("first"))
        assertFalse(keys.add("first"))
        assertEquals(1, keys.size())

        assertTrue(keys.add("second"))
        assertFalse(keys.add("second"))
        assertTrue(keys.add("first"))
        assertFalse(keys.add("first"))
        assertEquals(1, keys.size())
    }

    @Test
    fun zeroCapacityDoesNotRetainKeys() {
        val keys = BoundedLoggedOnceKeys(maxKeys = 0)

        assertTrue(keys.add("resource"))
        assertTrue(keys.add("resource"))
        assertEquals(0, keys.size())
    }

    @Test
    fun concurrentUniqueKeysStayWithinTheConfiguredCapacity() {
        val keys = BoundedLoggedOnceKeys(maxKeys = 64, shardCount = 8)
        val workers = (0 until 8).map { worker ->
            Thread {
                repeat(1_000) { index ->
                    keys.add("worker-$worker-key-$index")
                }
            }
        }

        workers.forEach(Thread::start)
        workers.forEach(Thread::join)

        assertTrue(keys.size() <= 64)
    }
}
