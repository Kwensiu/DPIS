package io.github.kwensiu.dpis.runtime.systemserver

import android.content.res.Configuration
import android.graphics.Rect
import io.github.kwensiu.dpis.config.PerAppDisplayConfig
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.viewport.LaunchConfigurationFieldPolicy
import io.github.kwensiu.dpis.viewport.PerAppDisplayEnvironment
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.window.WindowScopeDecision
import io.github.kwensiu.dpis.viewport.window.WindowScopeDetector
import io.github.kwensiu.dpis.viewport.window.WindowScopeInput
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind
import io.github.kwensiu.dpis.viewport.window.WindowScopeResolver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportRectangleModeTest {
    @After
    fun resetWindowScopeAndMarkers() {
        WindowScopeResolver.resetForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    /** System and auto own display rectangles; compat and off do not enter the system-server route. */
    @Test
    fun applyModesSelectExpectedRectangleOwner() {
        for (mode in listOf(
            ViewportApplyMode.SYSTEM,
            ViewportApplyMode.AUTO,
            ViewportApplyMode.COMPAT,
            ViewportApplyMode.OFF,
        )) {
            val config = viewportConfig("com.example.mode.$mode", mode)
            val selected = ConfigSelection.selectConfigForSystemServerEntry(null, config)
            if (mode == ViewportApplyMode.SYSTEM || mode == ViewportApplyMode.AUTO) {
                assertNotNull("mode=$mode should enter system route", selected)
            } else {
                assertNull("mode=$mode must stay out of system route", selected)
            }
        }
    }

    /** A smaller actual rectangle is window-local, while no window rectangle uses display ownership. */
    @Test
    fun windowAndDisplayLaunchesHaveDifferentScopeOwnership() {
        registerRectangleDetector()
        val packageName = "com.example.rectangle.ownership"
        val config = viewportConfig(packageName, ViewportApplyMode.SYSTEM)
        val narrow = Rect().apply { right = 600; bottom = 1200 }
        val displayBounds: Rect? = null

        assertEquals(
            WindowScopeKind.WINDOW,
            WindowScopeResolver.resolve(physicalConfiguration(), null, narrow).kind,
        )
        assertFalse(LaunchConfigurationFieldPolicy.replacesLaunchConfiguration(true))
        assertTrue(LaunchConfigurationFieldPolicy.replacesLaunchConfiguration(false))

        val windowEnvironment = resolve(packageName, config, narrow)
        assertNotNull(windowEnvironment)
        val displayEnvironment = resolve(packageName, config, displayBounds)
        assertNotNull(displayEnvironment)
        assertEnvironmentEquals(windowEnvironment!!, displayEnvironment!!)
    }

    /** Unknown and invalid rectangles may produce a local result, but cannot claim display ownership. */
    @Test
    fun unknownOrInvalidRectanglesNeverPublishDisplayBaseline() {
        WindowScopeResolver.register(object : WindowScopeDetector {
            override fun detect(input: WindowScopeInput): WindowScopeDecision? =
                if (input.actualWindowBounds != null) {
                    WindowScopeDecision(WindowScopeKind.UNKNOWN)
                } else {
                    null
                }
        })
        val packageName = "com.example.rectangle.unknown"
        val config = viewportConfig(packageName, ViewportApplyMode.SYSTEM)

        val unknownBounds = Rect().apply { right = 1080; bottom = 2376 }
        assertEquals(
            WindowScopeKind.UNKNOWN,
            WindowScopeResolver.resolve(physicalConfiguration(), null, unknownBounds).kind,
        )
        val unknownEnvironment = resolve(packageName, config, unknownBounds)
        assertNotNull(unknownEnvironment)

        val invalidBounds = Rect()
        assertEquals(
            WindowScopeKind.UNKNOWN,
            WindowScopeResolver.resolve(physicalConfiguration(), null, invalidBounds).kind,
        )
        val invalidEnvironment = resolve(packageName, config, invalidBounds)
        assertNotNull(invalidEnvironment)
    }

    /** Returning from a window to fullscreen can publish and then reuse the display baseline. */
    @Test
    fun fullscreenReturnReusesTheDisplayRectangleResult() {
        registerRectangleDetector()
        val packageName = "com.example.rectangle.return"
        val config = viewportConfig(packageName, ViewportApplyMode.AUTO)
        val narrow = Rect().apply { right = 600; bottom = 1200 }
        val displayBounds: Rect? = null

        resolve(packageName, config, narrow)
        val firstDisplay = resolve(packageName, config, displayBounds)
        val secondDisplay = resolve(packageName, config, displayBounds)

        assertNotNull(firstDisplay)
        assertNotNull(secondDisplay)
        assertEnvironmentEquals(firstDisplay!!, secondDisplay!!)
    }

    private fun registerRectangleDetector() {
        WindowScopeResolver.register(object : WindowScopeDetector {
            override fun detect(input: WindowScopeInput): WindowScopeDecision? {
                val bounds = input.actualWindowBounds ?: return null
                val width = bounds.right - bounds.left
                val height = bounds.bottom - bounds.top
                return if (width == 1080 && height == 2376) {
                    WindowScopeDecision(WindowScopeKind.DISPLAY)
                } else {
                    WindowScopeDecision(WindowScopeKind.WINDOW)
                }
            }
        })
    }

    private fun resolve(
        packageName: String,
        config: PerAppDisplayConfig,
        bounds: Rect?,
    ): PerAppDisplayEnvironment? = HookInstaller.resolveLaunchViewportEnvironment(
        packageName,
        physicalConfiguration(),
        1080,
        2376,
        config,
        4,
        bounds,
    )

    private fun viewportConfig(packageName: String, mode: String): PerAppDisplayConfig =
        PerAppDisplayConfig(
            packageName,
            ViewportTargetSpec.relativeScale(150_000),
            mode,
            null,
            FontApplyMode.OFF,
            false,
            HookDomainOverride.automatic(),
        )

    private fun physicalConfiguration(): Configuration = Configuration().apply {
        densityDpi = 480
        screenWidthDp = 360
        screenHeightDp = 792
        smallestScreenWidthDp = 360
    }

    private fun assertEnvironmentEquals(
        expected: PerAppDisplayEnvironment,
        actual: PerAppDisplayEnvironment,
    ) {
        assertEquals(expected.widthDp, actual.widthDp)
        assertEquals(expected.heightDp, actual.heightDp)
        assertEquals(expected.smallestWidthDp, actual.smallestWidthDp)
        assertEquals(expected.densityDpi, actual.densityDpi)
        assertEquals(expected.widthPx, actual.widthPx)
        assertEquals(expected.heightPx, actual.heightPx)
    }
}
