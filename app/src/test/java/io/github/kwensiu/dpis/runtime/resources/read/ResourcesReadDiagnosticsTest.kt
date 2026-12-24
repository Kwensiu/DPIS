package io.github.kwensiu.dpis.runtime.resources.read

import android.util.DisplayMetrics
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.writeScaledDensity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

class ResourcesReadDiagnosticsTest {
    private lateinit var eventPath: File

    @Before
    fun setUp() {
        RuntimeHotPathEvents.resetForTest()
        eventPath = File.createTempFile("dpis-resources-read", ".jsonl")
        RuntimeTransport.installLocalSessionForTest(eventPath.absolutePath)
        ResourcesReadDiagnostics.resetHotPathSamplerForTest()
    }

    @After
    fun tearDown() {
        RuntimeTransport.installLocalSessionForTest("")
        RuntimeHotPathEvents.resetForTest()
        eventPath.delete()
    }

    @Test
    fun invalidMetricsCountsEveryInvalidFieldIncludingSimultaneousZeroGeometry() {
        val metrics = DisplayMetrics().apply {
            widthPixels = 0
            heightPixels = 0
            densityDpi = 0
            density = Float.NaN
            writeScaledDensity(0f)
        }

        ResourcesReadDiagnostics.recordInvalidMetrics("test.pkg", metrics, Any(), "window")

        val counters = RuntimeHotPathEvents.counterSnapshot()
        assertEquals(1L, counters["resources_read.invalid_fields/invalid_width"])
        assertEquals(1L, counters["resources_read.invalid_fields/invalid_height"])
        assertEquals(1L, counters["resources_read.invalid_fields/invalid_density_dpi"])
        assertEquals(1L, counters["resources_read.invalid_fields/invalid_density"])
        assertEquals(1L, counters["resources_read.invalid_fields/invalid_scaled_density"])
    }

    @Test
    fun eachInvalidFieldIsReportedForItsOwnRawResult() {
        val cases = listOf(
            "invalid_width" to { metrics: DisplayMetrics -> metrics.widthPixels = 0 },
            "invalid_height" to { metrics: DisplayMetrics -> metrics.heightPixels = 0 },
            "invalid_density_dpi" to { metrics: DisplayMetrics -> metrics.densityDpi = 0 },
            "invalid_density" to { metrics: DisplayMetrics -> metrics.density = Float.POSITIVE_INFINITY },
            "invalid_scaled_density" to { metrics: DisplayMetrics -> metrics.writeScaledDensity(Float.NaN) },
        )
        cases.forEach { (_, invalidate) ->
            val metrics = DisplayMetrics().apply {
                widthPixels = 1
                heightPixels = 1
                densityDpi = 1
                density = 1f
                writeScaledDensity(1f)
            }
            invalidate(metrics)
            ResourcesReadDiagnostics.recordInvalidMetrics("test.pkg", metrics, Any(), "window")
        }
        val counters = RuntimeHotPathEvents.counterSnapshot()
        cases.forEach { (label, _) ->
            assertEquals(1L, counters["resources_read.invalid_fields/$label"])
        }
    }

    @Test
    fun validMetricsDoNotCreateInvalidFieldCounters() {
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 1920
            densityDpi = 400
            density = 2.5f
            writeScaledDensity(2.5f)
        }

        ResourcesReadDiagnostics.recordInvalidMetrics("test.pkg", metrics, Any(), "display")

        assertEquals(RuntimeHotPathEvents.counterSnapshot(), emptyMap<String, Long>())
    }
}
