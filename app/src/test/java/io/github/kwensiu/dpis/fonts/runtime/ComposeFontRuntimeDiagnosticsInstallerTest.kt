package io.github.kwensiu.dpis.fonts.runtime

import android.app.Application
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration
import io.github.kwensiu.dpis.runtime.font.ComposeFontRuntimeDiagnosticsInstaller
import io.github.kwensiu.dpis.runtime.font.ComposeResourcesFontEvidence
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeFontRuntimeDiagnosticsInstallerTest {
    @After
    fun tearDown() {
        ResourcesFontScheduler.clearForTest()
    }

    @Test
    fun missingCurrentApplicationDefersOnlyBeforeCallbacksRegister() {
        assertTrue(ComposeFontRuntimeDiagnosticsInstaller.shouldDeferRegistration(null, false))
        assertFalse(ComposeFontRuntimeDiagnosticsInstaller.shouldDeferRegistration(null, true))
    }

    @Test
    fun presentApplicationDoesNotDefer() {
        assertFalse(ComposeFontRuntimeDiagnosticsInstaller.shouldDeferRegistration(Application(), false))
    }

    @Test
    fun layoutEvaluationUsesThrottleWindow() {
        val nowMs = 10_000L

        assertTrue(ComposeFontRuntimeDiagnosticsInstaller.shouldEvaluateFromLayout(nowMs, 0L))
        assertFalse(ComposeFontRuntimeDiagnosticsInstaller.shouldEvaluateFromLayout(nowMs, nowMs - 100L))
        assertTrue(
            ComposeFontRuntimeDiagnosticsInstaller.shouldEvaluateFromLayout(
                nowMs,
                nowMs - ComposeFontRuntimeDiagnosticsInstaller.LAYOUT_EVALUATE_THROTTLE_MS,
            ),
        )
    }

    @Test
    fun targetFactorResolvesFromCurrentNullablePercent() {
        assertNull(ComposeFontRuntimeDiagnosticsInstaller.resolveTargetFactor(null))
        assertNull(ComposeFontRuntimeDiagnosticsInstaller.resolveTargetFactor(0))
        assertNull(ComposeFontRuntimeDiagnosticsInstaller.resolveTargetFactor(-1))
        assertEquals(1.5f, ComposeFontRuntimeDiagnosticsInstaller.resolveTargetFactor(150), 0f)
    }

    @Test
    fun targetFactorResolutionReflectsCurrentStoreValue() {
        val packageName = "com.example.compose"
        val store = DpisConfigStore(FakePrefs())

        assertNull(ComposeFontRuntimeDiagnosticsInstaller.resolveCurrentTargetFactorForTest(store, packageName))
        store.setTargetFontScalePercent(packageName, 150)
        assertEquals(1.5f, ComposeFontRuntimeDiagnosticsInstaller.resolveCurrentTargetFactorForTest(store, packageName), 0f)
        store.setTargetFontScalePercent(packageName, 125)
        assertEquals(1.25f, ComposeFontRuntimeDiagnosticsInstaller.resolveCurrentTargetFactorForTest(store, packageName), 0f)
        store.clearTargetFontScalePercent(packageName)
        assertNull(ComposeFontRuntimeDiagnosticsInstaller.resolveCurrentTargetFactorForTest(store, packageName))
    }

    @Test
    fun diagnosticsSkipOnlyAfterResourcesReadConflictTargetSuppression() {
        val packageName = "com.example.compose"
        val resources = Any()

        assertFalse(ComposeFontRuntimeDiagnosticsInstaller.shouldSkipForTargetSuppression(packageName, 1.4f))
        ResourcesFontScheduler.observeResourcesFontScale(resources, packageName, 1.0f, 1.4f)
        assertFalse(ComposeFontRuntimeDiagnosticsInstaller.shouldSkipForTargetSuppression(packageName, 1.4f))
        ResourcesFontScheduler.observeResourcesFontScale(resources, packageName, 1.4f, 1.4f)
        assertTrue(ComposeFontRuntimeDiagnosticsInstaller.shouldSkipForTargetSuppression(packageName, 1.4f))
    }

    @Test
    fun diagnosticsContinueForComposeBaseSuppression() {
        val packageName = "com.example.compose"
        val resources = Any()
        val plan = Arbitration.resolveDomainPlan(true, false)
        val evidence = ComposeResourcesFontEvidence.summarize(plan, 1.4f, 3.0f, 4.2f, 1.4f, true)
        ResourcesFontScheduler.observe(packageName, "root-a", resources, evidence, 1.4f, 1.4f, 1_000L)

        assertFalse(ComposeFontRuntimeDiagnosticsInstaller.shouldSkipForTargetSuppression(packageName, 1.4f))
    }
}
