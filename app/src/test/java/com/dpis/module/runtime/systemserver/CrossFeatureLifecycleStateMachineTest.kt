package com.dpis.module.runtime.systemserver

import android.content.res.Configuration
import android.graphics.Rect
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.HookDomainOverride
import com.dpis.module.runtime.systemserver.mutation.EnvironmentWrite
import com.dpis.module.runtime.systemserver.selection.ConfigSelection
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

class CrossFeatureLifecycleStateMachineTest {
    @After
    fun clearRuntimeMarkers() {
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    /** Interleaved feature changes must preserve field ownership across users, rotations, windows, and entry routes. */
    @Test
    fun generatedCrossFeatureSequencesConvergeWithoutCrossContamination() {
        JvmMarkerHarnessPreflight.assertAvailable()
        for (seed in 0 until SEED_COUNT) {
            ViewportRuntimeMarkerBridge.clearForTest()
            val random = Random(seed.toLong())
            val packageName = "com.example.cross.feature.state" + seed
            val states = LinkedHashMap<RuntimeStateKey, Configuration>()
            val trace = ArrayList<String>()

            repeat(EVENT_COUNT) { eventIndex ->
                val event = nextEvent(random, eventIndex)
                trace += describeEvent(event)
                val stateKey = RuntimeStateKey(event.userId, event.landscape)
                val configuration = states.getOrPut(stateKey) {
                    physicalConfiguration(event.landscape)
                }
                applyEvent(
                    packageName = packageName,
                    configuration = configuration,
                    event = event,
                    trace = trace,
                    seed = seed,
                )
            }
        }
    }

    private fun applyEvent(
        packageName: String,
        configuration: Configuration,
        event: Event,
        trace: List<String>,
        seed: Int,
    ) {
        val config = configFor(packageName, event)
        val systemViewport = ConfigSelection.hasSystemServerViewportOverride(config)
        val systemFont = ConfigSelection.hasSystemServerFontOverride(config)
        val selected = ConfigSelection.selectConfigForSystemServerEntry(event.entryName, config)
        val message = failureMessage(seed, trace)

        assertEquals(
            message + " system selection mismatch",
            systemViewport || (systemFont && event.entryName == ENTRY_LAUNCH),
            selected != null,
        )

        val (widthPx, heightPx) = pixelBounds(event.landscape)
        val actualWindowBounds = if (event.windowed) {
            Rect().apply { right = widthPx - 240; bottom = heightPx - 320 }
        } else {
            null
        }
        val environment = if (systemViewport) {
            HookInstaller.resolveLaunchViewportEnvironment(
                packageName,
                copyConfiguration(configuration),
                widthPx,
                heightPx,
                config,
                event.userId,
                actualWindowBounds,
            )
        } else {
            null
        }
        if (systemViewport) {
            assertNotNull(message + " system viewport did not resolve", environment)
        }

        val before = copyConfiguration(configuration)
        val expected = copyConfiguration(before)
        // config-dispatch and relayout no longer write the framework
        // Configuration: doing so flips CONFIG_DENSITY_CHANGED /
        // CONFIG_SMALLEST_SCREEN_SIZE_CHANGED and forces an Activity recreation.
        // The projection is delivered by the app-process Resources route.
        val entryWritesConfiguration =
            event.entryName != "config-dispatch" && event.entryName != "relayout-dispatch"
        if (systemViewport && environment != null && entryWritesConfiguration) {
            applyViewportExpectation(expected, environment)
        }
        if (systemFont && event.entryName == ENTRY_LAUNCH) {
            expected.fontScale = event.fontPercent / 100.0f
        }

        val didWrite = EnvironmentWrite.apply(
            event.entryName,
            configuration,
            null,
            null,
            environment,
            config,
            event.userId,
        )
        assertConfigurationEquals(expected, configuration, message + " first apply")
        assertEquals(
            message + " effective-write mismatch",
            !sameConfigurationState(before, expected),
            didWrite,
        )

        val repeatedWrite = EnvironmentWrite.apply(
            event.entryName,
            configuration,
            null,
            null,
            environment,
            config,
            event.userId,
        )
        assertFalse(message + " repeated apply wrote again", repeatedWrite)
        assertConfigurationEquals(expected, configuration, message + " repeated apply")

        if (!systemViewport) {
            assertViewportEquals(before, configuration, message + " compat/off viewport leaked")
        }
        if (!systemFont || event.entryName != ENTRY_LAUNCH) {
            assertEquals(message + " font route leaked into this entry", before.fontScale, configuration.fontScale, EPSILON)
        }
    }

    private fun nextEvent(random: Random, index: Int): Event {
        val route = ROUTES[index % ROUTES.size]
        val scale = SCALES[random.nextInt(SCALES.size)]
        val fontPercent = FONT_PERCENTS[random.nextInt(FONT_PERCENTS.size)]
        return Event(
            route = route,
            scale = scale,
            fontPercent = fontPercent,
            userId = random.nextInt(USER_COUNT),
            landscape = random.nextBoolean(),
            windowed = random.nextInt(4) == 0,
            entryName = if (random.nextInt(3) == 0) ENTRY_CONFIG_DISPATCH else ENTRY_LAUNCH,
        )
    }

    private fun configFor(packageName: String, event: Event): PerAppDisplayConfig =
        PerAppDisplayConfig(
            packageName,
            if (event.route.viewportMode == ViewportApplyMode.OFF) {
                ViewportTargetSpec.off()
            } else {
                ViewportTargetSpec.relativeScale(event.scale)
            },
            event.route.viewportMode,
            if (event.route.fontMode == FontApplyMode.OFF) 0 else event.fontPercent,
            event.route.fontMode,
            true,
            HookDomainOverride.automatic(),
        )

    private fun applyViewportExpectation(
        target: Configuration,
        environment: PerAppDisplayEnvironment,
    ) {
        target.screenWidthDp = environment.widthDp
        target.screenHeightDp = environment.heightDp
        target.smallestScreenWidthDp = environment.smallestWidthDp
        target.densityDpi = environment.densityDpi
    }

    private fun assertViewportEquals(expected: Configuration, actual: Configuration, message: String) {
        assertEquals(message, expected.screenWidthDp, actual.screenWidthDp)
        assertEquals(message, expected.screenHeightDp, actual.screenHeightDp)
        assertEquals(message, expected.smallestScreenWidthDp, actual.smallestScreenWidthDp)
        assertEquals(message, expected.densityDpi, actual.densityDpi)
    }

    private fun assertConfigurationEquals(expected: Configuration, actual: Configuration, message: String) {
        assertViewportEquals(expected, actual, message)
        assertEquals(message, expected.fontScale, actual.fontScale, EPSILON)
    }

    private fun sameConfigurationState(left: Configuration, right: Configuration): Boolean =
        left.screenWidthDp == right.screenWidthDp &&
            left.screenHeightDp == right.screenHeightDp &&
            left.smallestScreenWidthDp == right.smallestScreenWidthDp &&
            left.densityDpi == right.densityDpi &&
            kotlin.math.abs(left.fontScale - right.fontScale) < EPSILON

    private fun copyConfiguration(source: Configuration): Configuration = Configuration().apply {
        screenWidthDp = source.screenWidthDp
        screenHeightDp = source.screenHeightDp
        smallestScreenWidthDp = source.smallestScreenWidthDp
        densityDpi = source.densityDpi
        fontScale = source.fontScale
    }

    private fun physicalConfiguration(landscape: Boolean): Configuration {
        val (widthPx, heightPx) = pixelBounds(landscape)
        val widthDp = (widthPx * 160f / BASELINE_DENSITY_DPI).roundToInt()
        val heightDp = (heightPx * 160f / BASELINE_DENSITY_DPI).roundToInt()
        return Configuration().apply {
            densityDpi = BASELINE_DENSITY_DPI
            screenWidthDp = widthDp
            screenHeightDp = heightDp
            smallestScreenWidthDp = min(widthDp, heightDp)
            fontScale = 1.0f
        }
    }

    private fun pixelBounds(landscape: Boolean): Pair<Int, Int> =
        if (landscape) LANDSCAPE_PIXELS else PORTRAIT_PIXELS

    private fun describeEvent(event: Event): String =
        "user=" + event.userId +
            ",orientation=" + if (event.landscape) "landscape" else "portrait" +
            ",viewport=" + event.route.viewportMode +
            ",font=" + event.route.fontMode +
            ",scale=" + event.scale +
            ",fontPercent=" + event.fontPercent +
            ",windowed=" + event.windowed +
            ",entry=" + event.entryName

    private fun failureMessage(seed: Int, trace: List<String>): String =
        "seed=" + seed + ", events=" + trace.joinToString(" -> ")

    private data class Event(
        val route: Route,
        val scale: Int,
        val fontPercent: Int,
        val userId: Int,
        val landscape: Boolean,
        val windowed: Boolean,
        val entryName: String,
    )

    private data class Route(
        val viewportMode: String,
        val fontMode: String,
    )

    private data class RuntimeStateKey(
        val userId: Int,
        val landscape: Boolean,
    )

    private companion object {
        const val ENTRY_LAUNCH = "launch-activity-item"
        const val ENTRY_CONFIG_DISPATCH = "config-dispatch"
        const val SEED_COUNT = 64
        const val EVENT_COUNT = 72
        const val USER_COUNT = 4
        const val BASELINE_DENSITY_DPI = 420
        const val EPSILON = 0.0001f
        val SCALES = intArrayOf(70_000, 80_000, 100_000, 125_000, 160_000, 200_000)
        val FONT_PERCENTS = intArrayOf(75, 100, 125, 150, 175)
        val ROUTES = listOf(
            Route(ViewportApplyMode.OFF, FontApplyMode.OFF),
            Route(ViewportApplyMode.OFF, FontApplyMode.SYSTEM_EMULATION),
            Route(ViewportApplyMode.OFF, FontApplyMode.FIELD_REWRITE),
            Route(ViewportApplyMode.SYSTEM, FontApplyMode.OFF),
            Route(ViewportApplyMode.SYSTEM, FontApplyMode.SYSTEM_EMULATION),
            Route(ViewportApplyMode.SYSTEM, FontApplyMode.FIELD_REWRITE),
            Route(ViewportApplyMode.COMPAT, FontApplyMode.OFF),
            Route(ViewportApplyMode.COMPAT, FontApplyMode.SYSTEM_EMULATION),
            Route(ViewportApplyMode.COMPAT, FontApplyMode.FIELD_REWRITE),
            Route(ViewportApplyMode.AUTO, FontApplyMode.OFF),
            Route(ViewportApplyMode.AUTO, FontApplyMode.SYSTEM_EMULATION),
            Route(ViewportApplyMode.AUTO, FontApplyMode.FIELD_REWRITE),
        )
        val PORTRAIT_PIXELS = 1080 to 2376
        val LANDSCAPE_PIXELS = 2376 to 1080
    }
}
