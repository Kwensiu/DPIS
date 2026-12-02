package com.dpis.module.runtime.resources

import android.util.DisplayMetrics
import com.dpis.module.viewport.platform.resources.impl.ResourcesImplStoredMetrics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
    fun repeatedTargetMetricsDoNotRewriteTheStoredImplementationMetrics() {
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2208
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            scaledDensity = density
        }
        val implementation = MetricsImplementation(metrics)

        assertFalse(ResourcesImplStoredMetrics.apply(implementation, 436, 1f, 1080, 2208))
        assertEquals(436, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)

        assertTrue(ResourcesImplStoredMetrics.apply(implementation, 440, 1f, 1080, 2208))
        assertEquals(440, metrics.densityDpi)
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

    private class MetricsImplementation(@JvmField val mMetrics: DisplayMetrics)
}
