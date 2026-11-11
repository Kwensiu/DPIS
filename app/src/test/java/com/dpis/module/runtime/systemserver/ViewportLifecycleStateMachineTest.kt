package com.dpis.module.runtime.systemserver

import android.content.res.Configuration
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.HookDomainOverride
import com.dpis.module.runtime.systemserver.mutation.EnvironmentWrite
import com.dpis.module.viewport.PerAppDisplayEnvironment
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.Random
import kotlin.math.min
import kotlin.math.roundToInt

class ViewportLifecycleStateMachineTest {
    @After
    fun clearRuntimeMarkers() {
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    /** Repeated launch resolution must converge without compounding the relative scale. */
    @Test
    fun generatedLaunchSequencesConvergeAcrossUsersTargetsAndOrientations() {
        JvmMarkerHarnessPreflight.assertAvailable()
        val scales = intArrayOf(80_000, 100_000, 125_000, 160_000, 200_000)
        val failureTrace = ArrayList<String>()

        for (seed in 0 until SEED_COUNT) {
            ViewportRuntimeMarkerBridge.clearForTest()
            val random = Random(seed.toLong())
            val packageName = "com.example.viewport.state$seed"
            val states = LinkedHashMap<RuntimeStateKey, Configuration>()
            failureTrace.clear()

            repeat(EVENT_COUNT) { eventIndex ->
                val scenario = Scenario(
                    userId = random.nextInt(USER_COUNT),
                    scale = scales[random.nextInt(scales.size)],
                    landscape = random.nextBoolean(),
                )
                failureTrace += "#$eventIndex user=${scenario.userId} " +
                    "scale=${scenario.scale} orientation=${if (scenario.landscape) "landscape" else "portrait"}"
                val stateKey = RuntimeStateKey(scenario.userId, scenario.landscape)
                val configuration = states.getOrPut(stateKey) {
                    physicalConfiguration(scenario.landscape)
                }
                assertLaunchConverges(
                    packageName = packageName,
                    userId = scenario.userId,
                    scale = scenario.scale,
                    landscape = scenario.landscape,
                    configuration = configuration,
                    trace = failureTrace,
                    seed = seed,
                )
            }
        }
    }

    private fun assertLaunchConverges(
        packageName: String,
        userId: Int,
        scale: Int,
        landscape: Boolean,
        configuration: Configuration,
        trace: List<String>,
        seed: Int,
    ) {
        val (widthPx, heightPx) = pixelBounds(landscape)
        val target = ViewportTargetSpec.relativeScale(scale)
        val config = PerAppDisplayConfig(
            packageName,
            target,
            ViewportApplyMode.SYSTEM,
            null,
            FontApplyMode.OFF,
            false,
            HookDomainOverride.automatic(),
        )
        val before = copyConfiguration(configuration)
        val environment = HookInstaller.resolveLaunchViewportEnvironment(
            packageName,
            copyConfiguration(configuration),
            widthPx,
            heightPx,
            config,
            userId,
        )
        assertNotNull(failureMessage(seed, trace, "first launch did not resolve an environment"), environment)

        val didWrite = EnvironmentWrite.applyConfiguration(configuration, environment!!)
        assertMatches(environment, configuration, failureMessage(seed, trace, "first write mismatch"))
        val expectedWrite = !sameEnvironmentAsConfiguration(environment, before)
        assertEquals(
            failureMessage(seed, trace, "first write changed unexpectedly") +
                "; expected=$expectedWrite, actual=$didWrite, before=" + describe(before) +
                ", result=" + describe(environment),
            expectedWrite,
            didWrite,
        )

        val repeated = HookInstaller.resolveLaunchViewportEnvironment(
            packageName,
            configuration,
            widthPx,
            heightPx,
            config,
            userId,
        )
        assertNotNull(failureMessage(seed, trace, "repeat launch did not resolve"), repeated)
        assertEnvironmentEquals(
            environment,
            repeated!!,
            failureMessage(seed, trace, "repeat launch compounded or changed the result"),
        )
        assertFalse(
            failureMessage(seed, trace, "repeat launch attempted another configuration write"),
            EnvironmentWrite.applyConfiguration(configuration, repeated),
        )
        assertMatches(repeated, configuration, failureMessage(seed, trace, "repeat write mismatch"))
        assertEquals(
            failureMessage(seed, trace, "font scale changed during viewport processing"),
            before.fontScale,
            configuration.fontScale,
            0.0001f,
        )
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

    private fun describe(configuration: Configuration): String =
        "${configuration.screenWidthDp}x${configuration.screenHeightDp}/" +
            "${configuration.smallestScreenWidthDp}@${configuration.densityDpi}"

    private fun describe(environment: PerAppDisplayEnvironment): String =
        "${environment.widthDp}x${environment.heightDp}/" +
            "${environment.smallestWidthDp}@${environment.densityDpi}"

    private fun copyConfiguration(source: Configuration): Configuration = Configuration().apply {
        screenWidthDp = source.screenWidthDp
        screenHeightDp = source.screenHeightDp
        smallestScreenWidthDp = source.smallestScreenWidthDp
        densityDpi = source.densityDpi
        fontScale = source.fontScale
    }

    private fun sameEnvironmentAsConfiguration(
        environment: PerAppDisplayEnvironment,
        configuration: Configuration,
    ): Boolean = environment.widthDp == configuration.screenWidthDp &&
        environment.heightDp == configuration.screenHeightDp &&
        environment.smallestWidthDp == configuration.smallestScreenWidthDp &&
        environment.densityDpi == configuration.densityDpi

    private fun assertMatches(
        environment: PerAppDisplayEnvironment,
        configuration: Configuration,
        message: String,
    ) {
        assertEquals(message, environment.widthDp, configuration.screenWidthDp)
        assertEquals(message, environment.heightDp, configuration.screenHeightDp)
        assertEquals(message, environment.smallestWidthDp, configuration.smallestScreenWidthDp)
        assertEquals(message, environment.densityDpi, configuration.densityDpi)
    }

    private fun physicalConfiguration(landscape: Boolean): Configuration {
        val (widthPx, heightPx) = pixelBounds(landscape)
        val densityDpi = BASELINE_DENSITY_DPI
        val widthDp = (widthPx * 160f / densityDpi).roundToInt()
        val heightDp = (heightPx * 160f / densityDpi).roundToInt()
        return Configuration().apply {
            this.densityDpi = densityDpi
            screenWidthDp = widthDp
            screenHeightDp = heightDp
            smallestScreenWidthDp = min(widthDp, heightDp)
        }
    }

    private fun pixelBounds(landscape: Boolean): Pair<Int, Int> =
        if (landscape) LANDSCAPE_PIXELS else PORTRAIT_PIXELS

    private fun failureMessage(seed: Int, trace: List<String>, reason: String): String =
        "seed=$seed, $reason; events=${trace.joinToString(" -> ")}"

    private data class RuntimeStateKey(
        val userId: Int,
        val landscape: Boolean,
    )

    private data class Scenario(
        val userId: Int,
        val scale: Int,
        val landscape: Boolean,
    )

    private companion object {
        const val SEED_COUNT = 48
        const val EVENT_COUNT = 36
        const val USER_COUNT = 3
        const val BASELINE_DENSITY_DPI = 420
        val PORTRAIT_PIXELS = 1080 to 2376
        val LANDSCAPE_PIXELS = 2376 to 1080
    }
}
