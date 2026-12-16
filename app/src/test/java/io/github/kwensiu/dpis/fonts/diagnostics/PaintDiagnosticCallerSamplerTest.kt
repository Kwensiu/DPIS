package io.github.kwensiu.dpis.fonts.diagnostics

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaintDiagnosticCallerSamplerTest {
    @After
    fun tearDown() {
        PaintDiagnosticCallerSampler.resetForTest()
    }

    @Test
    fun keepsInitialAndPeriodicSamplesForEachPaintInputBucket() {
        assertTrue(PaintDiagnosticCallerSampler.shouldCapture("X.0ljv", 39f))
        assertTrue(PaintDiagnosticCallerSampler.shouldCapture("X.0ljv", 39f))
        repeat(30) {
            assertFalse(PaintDiagnosticCallerSampler.shouldCapture("X.0ljv", 39f))
        }
        assertTrue(PaintDiagnosticCallerSampler.shouldCapture("X.0ljv", 39f))
    }

    @Test
    fun samplesDifferentInputsIndependently() {
        assertTrue(PaintDiagnosticCallerSampler.shouldCapture("X.0ljv", 39f))
        assertTrue(PaintDiagnosticCallerSampler.shouldCapture("X.0ljv", 45f))
    }
}
