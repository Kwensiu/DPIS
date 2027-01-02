package io.github.kwensiu.dpis.runtime.resources.read

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.ResourcesReadHookPolicy
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.recordStoredTarget
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.resetDiagnosticCapture
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.stableConfig
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.stableMetrics
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.startDiagnosticCapture
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowScopeDecision
import io.github.kwensiu.dpis.viewport.window.WindowScopeDetector
import io.github.kwensiu.dpis.viewport.window.WindowScopeInput
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind
import io.github.kwensiu.dpis.viewport.window.WindowScopeResolver
import io.github.kwensiu.dpis.writeScaledDensity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SystemResourcesReadTest {
    @Before
    fun setUp() {
        WindowScopeResolver.resetForTest()
        resetDiagnosticCapture()
    }

    @After
    fun tearDown() {
        resetDiagnosticCapture()
        WindowScopeResolver.resetForTest()
        SettledResourceState.clearForTest()
        ResourcesReadHooker.resetHotPathSamplerForTest()
        VirtualDisplayState.resetForHotReload()
    }

    @Suppress("DEPRECATION")
    private class SystemResources : Resources(null, null, null) {
        val config = stableConfig()
        val live = stableMetrics()
        var beforeMetricsRead: () -> Unit = {}

        override fun getConfiguration(): Configuration = config
        override fun getDisplayMetrics(): DisplayMetrics {
            beforeMetricsRead()
            return live
        }
    }

    private class Getter(private val result: Any, override val thisObject: Any? = null) : HookBackend.Chain {
        override val args = emptyList<Any?>()
        override fun getArg(index: Int) = args[index]
        override fun proceed() = result
        override fun proceed(args: Array<Any?>) = proceed()
    }

    // The JVM Configuration has no framework window evidence. An UNKNOWN viewport
    // would skip the next configuration read even after the internal guard is clear.
    private class DisplayDetector : WindowScopeDetector {
        var calls = 0
        override fun detect(input: WindowScopeInput): WindowScopeDecision {
            calls++
            return WindowScopeDecision(WindowScopeKind.DISPLAY)
        }
    }

    @Test
    fun systemResourcesUseTargetFontWithoutClassifyingOrApplyingTheAppViewport() {
        recordStoredTarget(140, FontApplyMode.SYSTEM_EMULATION)
        val system = SystemResources()
        system.config.fontScale = 1.1f
        system.live.densityDpi = 486
        system.live.density = 486f / 160f
        val policy = ResourcesReadHookPolicy(
            viewportHandlingEnabled = true,
            configurationFontOverrideEnabled = false,
            metricsTargetFontOverrideEnabled = true,
        )
        val reader = ResourcesReadCallbacks(PACKAGE_NAME, DpisConfigStore(FakePrefs()), null, policy, null)
        val detector = DisplayDetector()
        WindowScopeResolver.register(detector)

        assertSame(system, reader.system(Getter(system)))
        assertEquals(0, detector.calls)
        assertEquals(1.1f, system.config.fontScale, 0f)
        assertEquals(480, system.config.densityDpi)
        assertEquals(480, system.live.densityDpi)
        assertEquals(3f, system.live.density, 0f)
        assertEquals(4.2f, system.live.readScaledDensity(), 0.0001f)
        assertEquals(1080, system.live.widthPixels)
        assertEquals(2208, system.live.heightPixels)

        reader.configuration(Getter(system.config, system))
        assertTrue(detector.calls > 0)
    }

    @Test
    fun failedSystemReadReleasesTheGuardForTheNextFontConfigurationRead() {
        recordStoredTarget(140, FontApplyMode.FIELD_REWRITE)
        val system = SystemResources()
        val reader = ResourcesReadCallbacks(
            PACKAGE_NAME, DpisConfigStore(FakePrefs()), null, ResourcesReadHookPolicy.FULL, null,
        )
        val nested = stableConfig()
        val detector = DisplayDetector()
        WindowScopeResolver.register(detector)
        val failure = IllegalStateException("metrics unavailable")
        system.beforeMetricsRead = {
            reader.configuration(Getter(nested, system))
            throw failure
        }

        assertSame(failure, assertThrows(IllegalStateException::class.java) { reader.system(Getter(system)) })
        assertEquals(0, detector.calls)
        assertEquals(1f, nested.fontScale, 0f)
        assertEquals(1.4f, system.config.fontScale, 0.0001f)
        reader.configuration(Getter(nested, system))
        assertEquals(1.4f, nested.fontScale, 0.0001f)
    }

    @Test
    fun captureKeepsWindowMissAndFontOffEvidenceWithoutAuthorizingViewportWrites() {
        startDiagnosticCapture()
        recordStoredTarget()
        assertFalse(
            ResourcesReadHooker.isWindowScopedForMetrics(
                PACKAGE_NAME, null, viewportHandlingEnabled = false,
                captureActive = RuntimeTransport.isCaptureActive,
            ),
        )
        assertEquals(1L, RuntimeHotPathEvents.counterSnapshot()["viewport.window_scope/null_configuration"])
        val metrics = stableMetrics().apply { writeScaledDensity(3.6f) }
        ResourcesReadFallback.apply(
            Any(), metrics, stableConfig(), PACKAGE_NAME, false, DpisConfigStore(FakePrefs()),
            viewportHandlingEnabled = false, metricsTargetFontOverrideEnabled = false,
        )
        assertEquals(480, metrics.densityDpi)
        assertEquals(3.6f, metrics.readScaledDensity(), 0f)
        val font = RuntimeHotPathEvents.performanceSnapshotForTest().getValue("font.resources.metrics.apply")
        assertEquals(1L, font.skipReasons["font_off"])
    }
}
