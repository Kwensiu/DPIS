package com.dpis.module.runtime.resources

import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class ResourcesImplStoredMetricsTest {
    @Before
    fun setUp() {
        ResourcesImplStoredMetrics.resetForTest()
    }

    @After
    fun tearDown() {
        ResourcesImplStoredMetrics.resetForTest()
    }

    @Test
    fun cachedWrapperFieldReadsCurrentImplementationAfterReplacement() {
        val first = Implementation()
        val second = Implementation()
        val wrapper = ChildWrapper(first)

        assertSame(first, ResourcesImplStoredMetrics.implementationOf(wrapper))
        wrapper.mResourcesImpl = second
        assertSame(second, ResourcesImplStoredMetrics.implementationOf(wrapper))
    }

    @Test
    fun nullImplementationIsNotRememberedAsMissingField() {
        val wrapper = ChildWrapper(null)
        assertNull(ResourcesImplStoredMetrics.implementationOf(wrapper))

        val implementation = Implementation()
        wrapper.mResourcesImpl = implementation
        assertSame(implementation, ResourcesImplStoredMetrics.implementationOf(wrapper))
        assertSame(implementation, ResourcesImplStoredMetrics.implementationOf(implementation))
    }

    private open class Wrapper(@JvmField var mResourcesImpl: Any?)

    private class ChildWrapper(implementation: Any?) : Wrapper(implementation)

    private class Implementation {
        @JvmField
        val mMetrics = Any()
    }
}
