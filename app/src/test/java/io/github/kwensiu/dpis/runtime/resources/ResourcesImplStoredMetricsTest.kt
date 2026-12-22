package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplProjectionWriter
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
        resetDiagnosticSession()
    }

    @After
    fun tearDown() {
        resetDiagnosticSession()
    }

    private fun resetDiagnosticSession() {
        RuntimeTransport.cancel { _ -> ShellResult(0, "") }
        RuntimeTransport.flushForTest()
        RuntimeHotPathEvents.resetForTest()
        ResourcesImplStoredMetrics.resetForTest()
    }

    private fun startCapture() {
        RuntimeTransport.start(
            "com.example.app",
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
    }

    @Test
    fun repeatedTargetMetricsDoNotRewriteTheStoredImplementationMetrics() {
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2208
            densityDpi = 436
            density = 436f / DisplayMetrics.DENSITY_DEFAULT
            writeScaledDensity(density)
        }
        val implementation = MetricsImplementation(metrics)
        startCapture()

        assertFalse(ResourcesImplStoredMetrics.apply(implementation, 436, 1f, 1080, 2208))
        assertEquals(436, metrics.densityDpi)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2208, metrics.heightPixels)

        assertTrue(ResourcesImplStoredMetrics.apply(implementation, 440, 1f, 1080, 2208))
        assertEquals(440, metrics.densityDpi)
        val route = RuntimeHotPathEvents.performanceSnapshotForTest()["resources_impl.stored_metrics.deferred"]!!
        assertEquals(2L, route.calls)
        assertEquals(1L, route.applied)
        assertEquals(1L, route.kept)
        assertEquals(2L, route.pathCounts["write_attempt"])
        assertEquals(1L, route.pathCounts["changed"])
        assertEquals(1L, route.pathCounts["same_value_noop"])
    }

    @Test
    fun creationSeedClassifies640To480WithoutChangingTheExistingCounterPath() {
        val metrics = DisplayMetrics().apply {
            widthPixels = 1440
            heightPixels = 2960
            densityDpi = 640
            density = 4f
            writeScaledDensity(4f)
        }
        val resources = ChildWrapper(MetricsImplementation(metrics))
        startCapture()

        assertTrue(ResourcesImplProjectionWriter.applyCreationSeed(resources, 480, 1f))

        assertEquals(480, metrics.densityDpi)
        assertEquals(3f, metrics.density, 0.0001f)
        val route = RuntimeHotPathEvents.performanceSnapshotForTest()["resources_impl.stored_metrics.seed"]!!
        assertEquals(1L, route.calls)
        assertEquals(1L, route.applied)
        assertEquals(1L, route.pathCounts["write_attempt"])
        assertEquals(1L, route.pathCounts["changed"])
        assertEquals(
            1L,
            RuntimeHotPathEvents.counterSnapshot()[
                "resources_impl.stored_metrics_write/from=640_to=480_path=deferred"
            ],
        )
    }
    @Test
    fun sourceConfigurationPixelsUseSourceDensityRatherThanSettledTargetDensity() {
        val metrics = DisplayMetrics()
        val configuration = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 640
            densityDpi = 480
        }

        assertTrue(
            ResourcesImplProjectionWriter.applySettledAfterUpdate(
                MetricsImplementation(metrics),
                400,
                1f,
                configuration,
                configurationPixelDensityDpi = configuration.densityDpi,
            ),
        )

        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
        assertEquals(400, metrics.densityDpi)
    }

    @Test
    fun projectedCompatConfigurationPixelsUseTargetDensity() {
        val metrics = DisplayMetrics()
        val configuration = Configuration().apply {
            screenWidthDp = 432
            screenHeightDp = 768
            densityDpi = 480
        }

        assertTrue(
            ResourcesImplProjectionWriter.applySettledAfterUpdate(
                MetricsImplementation(metrics),
                400,
                1f,
                configuration,
                configurationPixelDensityDpi = 400,
            ),
        )

        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
        assertEquals(400, metrics.densityDpi)
    }

    @Test
    fun zeroConfigurationDensityDoesNotGuessSettledDensityForPixels() {
        val metrics = DisplayMetrics()
        val configuration = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 640
            densityDpi = 0
        }

        assertTrue(
            ResourcesImplProjectionWriter.applySettledAfterUpdate(
                MetricsImplementation(metrics),
                400,
                1f,
                configuration,
            )
        )

        assertEquals(400, metrics.densityDpi)
        assertEquals(0, metrics.widthPixels)
        assertEquals(0, metrics.heightPixels)
    }

    @Test
    fun zeroConfigurationDensityUsesPixelsOnlyWithExplicitConversionEvidence() {
        val metrics = DisplayMetrics()
        val configuration = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 640
            densityDpi = 0
        }

        assertTrue(
            ResourcesImplProjectionWriter.applySettledAfterUpdate(
                MetricsImplementation(metrics),
                400,
                1f,
                configuration,
                configurationPixelDensityDpi = 400,
            )
        )

        assertEquals(900, metrics.widthPixels)
        assertEquals(1600, metrics.heightPixels)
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
