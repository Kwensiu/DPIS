package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import io.github.kwensiu.dpis.config.PerAppDisplayConfig
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.runtime.systemserver.EnvironmentWrite
import io.github.kwensiu.dpis.runtime.systemserver.HookInstaller
import io.github.kwensiu.dpis.runtime.systemserver.JvmMarkerHarnessPreflight
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.min
import kotlin.math.roundToInt

class ViewportWorkloadInvariantTest {
    @Before
    fun verifyMarkerHarness() {
        JvmMarkerHarnessPreflight.assertAvailable()
    }

    @After
    fun clearRuntimeMarkers() {
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    /** A stable target may be resolved repeatedly, but only the first state change writes fields. */
    @Test
    fun repeatedResolutionHasExactlyOneEffectiveConfigurationWrite() {
        val packageName = "com.example.viewport.workload"
        val userId = 11
        val landscape = false
        val (widthPx, heightPx) = if (landscape) 2376 to 1080 else 1080 to 2376
        val configuration = physicalConfiguration(widthPx, heightPx)
        val config = displayConfig(packageName, 160_000)
        var firstEnvironment: PerAppDisplayEnvironment? = null
        var effectiveWrites = 0

        repeat(REPLAY_COUNT) { pass ->
            val environment = HookInstaller.resolveLaunchViewportEnvironment(
                packageName,
                copyConfiguration(configuration),
                widthPx,
                heightPx,
                config,
                userId,
            )
            val resolved = environment ?: throw AssertionError("pass=$pass did not resolve")
            val expected = firstEnvironment
            if (expected == null) {
                firstEnvironment = resolved
            } else {
                assertEnvironmentEquals(expected, resolved, "pass=$pass drifted")
            }
            if (EnvironmentWrite.applyConfiguration(configuration, resolved)) {
                effectiveWrites++
            }
        }

        val stableEnvironment = firstEnvironment ?: throw AssertionError("no replay resolved")
        assertEquals(1, effectiveWrites)
        assertEquals(stableEnvironment.widthDp, configuration.screenWidthDp)
        assertEquals(stableEnvironment.heightDp, configuration.screenHeightDp)
        assertEquals(stableEnvironment.smallestWidthDp, configuration.smallestScreenWidthDp)
        assertEquals(stableEnvironment.densityDpi, configuration.densityDpi)
    }

    /** A viewport write aligns all four related fields when any one field is stale. */
    @Test
    fun configurationWriteAlignsAllViewportFieldsTogether() {
        val configuration = physicalConfiguration(1080, 2376).apply {
            screenWidthDp -= 1
        }
        val environment = PerAppDisplayEnvironment(
            widthDp = 658,
            heightDp = 1448,
            smallestWidthDp = 658,
            densityDpi = 262,
            widthPx = 1080,
            heightPx = 2376,
        )

        assertTrue(EnvironmentWrite.applyConfiguration(configuration, environment))
        assertEquals(environment.widthDp, configuration.screenWidthDp)
        assertEquals(environment.heightDp, configuration.screenHeightDp)
        assertEquals(environment.smallestWidthDp, configuration.smallestScreenWidthDp)
        assertEquals(environment.densityDpi, configuration.densityDpi)
        assertFalse(EnvironmentWrite.applyConfiguration(configuration, environment))
    }

    /** Viewport resolution must preserve fontScale because font routing is a separate mutation field. */
    @Test
    fun viewportResolutionPreservesFontScale() {
        val configuration = physicalConfiguration(1080, 2376).apply { fontScale = 1.37f }
        val before = configuration.fontScale
        val config = displayConfig("com.example.viewport.font-boundary", 125_000)

        val environment = HookInstaller.resolveLaunchViewportEnvironment(
            config.packageName,
            copyConfiguration(configuration),
            1080,
            2376,
            config,
            3,
        )
        val resolved = environment ?: throw AssertionError("font-boundary target did not resolve")
        EnvironmentWrite.applyConfiguration(configuration, resolved)

        assertEquals(before, configuration.fontScale, 0.0001f)
    }

    /** A marker for one target must not satisfy a different target even when result dimensions match. */
    @Test
    fun markerTargetIdentityIsCheckedBeyondResultDimensions() {
        val packageName = "com.example.viewport.target-identity"
        val userId = 17
        val targetA = ViewportTargetSpec.relativeScale(160_000)
        val targetB = ViewportTargetSpec.relativeScale(160_001)
        assertNotEquals(targetA.fingerprint(), targetB.fingerprint())

        val published = ViewportRuntimeMarkerBridge.publishSystemServerRecord(
            packageName,
            targetA,
            dimensions(411, 905, 411, 420),
            dimensions(658, 1448, 658, 262),
            ViewportSourceSnapshot.SCOPE_DISPLAY,
            100L,
            userId,
        )
        assertTrue(published)
        assertTrue(
            ViewportRuntimeMarkerBridge.read(packageName, targetA.fingerprint(), 101L, userId).hit,
        )
        assertFalse(
            ViewportRuntimeMarkerBridge.read(packageName, targetB.fingerprint(), 101L, userId).hit,
        )
    }

    private fun displayConfig(packageName: String, scale: Int): PerAppDisplayConfig =
        PerAppDisplayConfig(
            packageName,
            ViewportTargetSpec.relativeScale(scale),
            ViewportApplyMode.SYSTEM,
            null,
            FontApplyMode.OFF,
            false,
            HookDomainOverride.automatic(),
        )

    private fun physicalConfiguration(widthPx: Int, heightPx: Int): Configuration {
        val densityDpi = 420
        val widthDp = (widthPx * 160f / densityDpi).roundToInt()
        val heightDp = (heightPx * 160f / densityDpi).roundToInt()
        return Configuration().apply {
            this.densityDpi = densityDpi
            screenWidthDp = widthDp
            screenHeightDp = heightDp
            smallestScreenWidthDp = min(widthDp, heightDp)
        }
    }

    private fun copyConfiguration(source: Configuration): Configuration = Configuration().apply {
        screenWidthDp = source.screenWidthDp
        screenHeightDp = source.screenHeightDp
        smallestScreenWidthDp = source.smallestScreenWidthDp
        densityDpi = source.densityDpi
        fontScale = source.fontScale
    }

    private fun dimensions(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
    ): ViewportRuntimeMarkerBridge.ConfigurationLike = object : ViewportRuntimeMarkerBridge.ConfigurationLike {
        override fun widthDp(): Int = widthDp
        override fun heightDp(): Int = heightDp
        override fun smallestWidthDp(): Int = smallestWidthDp
        override fun densityDpi(): Int = densityDpi
    }

    private fun assertEnvironmentEquals(
        expected: PerAppDisplayEnvironment,
        actual: PerAppDisplayEnvironment,
        message: String,
    ) {
        assertEquals(message, expected.widthDp, actual.widthDp)
        assertEquals(message, expected.heightDp, actual.heightDp)
        assertEquals(message, expected.smallestWidthDp, actual.smallestWidthDp)
        assertEquals(message, expected.densityDpi, actual.densityDpi)
        assertEquals(message, expected.widthPx, actual.widthPx)
        assertEquals(message, expected.heightPx, actual.heightPx)
    }

    private companion object {
        const val REPLAY_COUNT = 100
    }
}
