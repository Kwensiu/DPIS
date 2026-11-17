package com.dpis.module.runtime.systemserver

import android.content.res.Configuration
import android.graphics.Rect
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.HookDomainOverride
import com.dpis.module.runtime.systemserver.mutation.EnvironmentWrite
import com.dpis.module.runtime.systemserver.selection.ConfigSelection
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

class CrossFeatureOperationModelTest {
    @After
    fun clearRuntimeMarkers() {
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    /** Configuration snapshots may be delayed or replayed, but each callback must obey the independent field model. */
    @Test
    fun generatedOperationsMatchIndependentOwnershipModel() {
        JvmMarkerHarnessPreflight.assertAvailable()
        for (seed in 0 until SEED_COUNT) {
            val operations = generateOperations(seed)
            try {
                executeSequence(seed, operations)
            } catch (failure: AssertionError) {
                val reduced = shrinkFailingSequence(seed, operations)
                throw AssertionError(
                    "seed=$seed, minimizedOperations=${reduced.joinToString(" -> ") { it.describe() }}; " +
                        "original=${failure.message}",
                    failure,
                )
            }
        }
    }

    private fun generateOperations(seed: Int): List<Operation> {
        val random = Random(seed.toLong())
        val history = ArrayList<Snapshot>()
        var active = snapshotFor(seed, 0)
        var userId = 0
        var landscape = false
        val operations = ArrayList<Operation>(OPERATION_COUNT)

        repeat(OPERATION_COUNT) { index ->
            when (index % 9) {
                0, 7 -> {
                    active = snapshotFor(seed, index + random.nextInt(17))
                    history += active
                    operations += Operation.SetConfig(active)
                }
                1 -> {
                    userId = random.nextInt(USER_COUNT)
                    landscape = random.nextBoolean()
                    operations += Operation.SwitchContext(userId, landscape)
                }
                2 -> operations += Operation.ClearMarkers
                3, 8 -> {
                    val snapshot = if (history.isEmpty() || random.nextInt(4) != 0) {
                        active
                    } else {
                        history[random.nextInt(history.size)]
                    }
                    operations += Operation.CallbackOp(
                        Callback(snapshot, userId, landscape, random.nextBoolean(), entryName(random)),
                        reentrant = false,
                    )
                }
                else -> operations += Operation.CallbackOp(
                    Callback(active, userId, landscape, true, ENTRY_LAUNCH),
                    reentrant = true,
                )
            }
        }
        return operations
    }

    private fun executeSequence(seed: Int, operations: List<Operation>) {
        ViewportRuntimeMarkerBridge.clearForTest()
        val packageName = "com.example.cross.feature.operations" + seed
        val states = LinkedHashMap<RuntimeStateKey, Configuration>()
        val trace = ArrayList<String>()

        for (operation in operations) {
            trace += operation.describe()
            when (operation) {
                is Operation.CallbackOp -> {
                    assertCallbackMatchesModel(packageName, operation.callback, states, trace, seed)
                    if (operation.reentrant) {
                        assertCallbackMatchesModel(packageName, operation.callback, states, trace, seed)
                    }
                }
                is Operation.ClearMarkers -> ViewportRuntimeMarkerBridge.clearForTest()
                is Operation.SetConfig, is Operation.SwitchContext -> Unit
            }
        }
    }

    private fun shrinkFailingSequence(seed: Int, operations: List<Operation>): List<Operation> {
        var reduced = operations.toMutableList()
        var changed: Boolean
        do {
            changed = false
            var index = reduced.lastIndex
            while (index >= 0) {
                val candidate = reduced.toMutableList().apply { removeAt(index) }
                if (candidate.isNotEmpty() && fails(seed, candidate)) {
                    reduced = candidate
                    changed = true
                    index = min(index, reduced.lastIndex)
                } else {
                    index--
                }
            }
        } while (changed)
        return reduced
    }

    private fun fails(seed: Int, operations: List<Operation>): Boolean = try {
        executeSequence(seed, operations)
        false
    } catch (_: AssertionError) {
        true
    }

    private fun assertCallbackMatchesModel(
        packageName: String,
        callback: Callback,
        states: MutableMap<RuntimeStateKey, Configuration>,
        trace: List<String>,
        seed: Int,
    ) {
        val config = callback.snapshot.config(packageName)
        val systemViewport = ConfigSelection.hasSystemServerViewportOverride(config)
        val systemFont = ConfigSelection.hasSystemServerFontOverride(config)
        val expectedSelection = systemViewport || (systemFont && callback.entryName == ENTRY_LAUNCH)
        val selected = ConfigSelection.selectConfigForSystemServerEntry(callback.entryName, config)
        val message = failureMessage(seed, trace)
        assertEquals(message + " selection", expectedSelection, selected != null)

        val stateKey = RuntimeStateKey(callback.userId, callback.landscape)
        val configuration = states.getOrPut(stateKey) {
            physicalConfiguration(callback.landscape)
        }
        val (widthPx, heightPx) = pixelBounds(callback.landscape)
        val bounds = if (callback.windowed) {
            Rect().apply { right = widthPx - 300; bottom = heightPx - 400 }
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
                callback.userId,
                bounds,
            )
        } else {
            null
        }
        if (systemViewport) {
            assertNotNull(message + " viewport resolution", environment)
        }

        val before = copyConfiguration(configuration)
        val expected = copyConfiguration(before)
        // config-dispatch is updateReportedConfigurationAndSend: writing the
        // projected density/smallestWidth there flips CONFIG_DENSITY_CHANGED and
        // forces an Activity recreation, which reloads WebViews on warm start.
        // The projection is delivered by the app-process Resources route instead.
        val entryWritesConfiguration =
            callback.entryName != "config-dispatch" && callback.entryName != "relayout-dispatch"
        if (systemViewport && environment != null && entryWritesConfiguration) {
            expected.screenWidthDp = environment.widthDp
            expected.screenHeightDp = environment.heightDp
            expected.smallestScreenWidthDp = environment.smallestWidthDp
            expected.densityDpi = environment.densityDpi
        }
        if (systemFont && callback.entryName == ENTRY_LAUNCH) {
            expected.fontScale = callback.snapshot.fontPercent / 100.0f
        }

        val didWrite = EnvironmentWrite.apply(
            callback.entryName,
            configuration,
            null,
            null,
            environment,
            config,
            callback.userId,
        )
        assertConfigurationEquals(expected, configuration, message + " apply")
        assertEquals(message + " effective write", !sameState(before, expected), didWrite)

        val repeated = EnvironmentWrite.apply(
            callback.entryName,
            configuration,
            null,
            null,
            environment,
            config,
            callback.userId,
        )
        assertFalse(message + " reentrant write", repeated)
        assertConfigurationEquals(expected, configuration, message + " reentrant result")
    }

    private fun snapshotFor(seed: Int, step: Int): Snapshot {
        val route = ROUTES[(seed + step) % ROUTES.size]
        return Snapshot(
            viewportMode = route.first,
            fontMode = route.second,
            scale = SCALES[(seed * 3 + step) % SCALES.size],
            fontPercent = FONT_PERCENTS[(seed + step * 3) % FONT_PERCENTS.size],
        )
    }

    private fun entryName(random: Random): String =
        if (random.nextBoolean()) ENTRY_LAUNCH else ENTRY_CONFIG_DISPATCH

    private fun Snapshot.config(packageName: String): PerAppDisplayConfig =
        PerAppDisplayConfig(
            packageName,
            if (viewportMode == ViewportApplyMode.OFF) {
                ViewportTargetSpec.off()
            } else {
                ViewportTargetSpec.relativeScale(scale)
            },
            viewportMode,
            if (fontMode == FontApplyMode.OFF) 0 else fontPercent,
            fontMode,
            true,
            HookDomainOverride.automatic(),
        )

    private fun Snapshot.describe(): String =
        "viewport=" + viewportMode + ",font=" + fontMode +
            ",scale=" + scale + ",fontPercent=" + fontPercent

    private fun Callback.describe(): String =
        "user=" + userId + ",landscape=" + landscape +
            ",windowed=" + windowed + ",entry=" + entryName +
            ",snapshot={" + snapshot.describe() + "}"

    private fun assertConfigurationEquals(expected: Configuration, actual: Configuration, message: String) {
        assertEquals(message, expected.screenWidthDp, actual.screenWidthDp)
        assertEquals(message, expected.screenHeightDp, actual.screenHeightDp)
        assertEquals(message, expected.smallestScreenWidthDp, actual.smallestScreenWidthDp)
        assertEquals(message, expected.densityDpi, actual.densityDpi)
        assertEquals(message, expected.fontScale, actual.fontScale, EPSILON)
    }

    private fun sameState(left: Configuration, right: Configuration): Boolean =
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

    private fun failureMessage(seed: Int, trace: List<String>): String =
        "seed=" + seed + ", trace=" + trace.joinToString(" -> ")

    private sealed interface Operation {
        data class SetConfig(val snapshot: Snapshot) : Operation
        data class SwitchContext(val userId: Int, val landscape: Boolean) : Operation
        data object ClearMarkers : Operation
        data class CallbackOp(val callback: Callback, val reentrant: Boolean) : Operation
    }

    private fun Operation.describe(): String = when (this) {
        is Operation.SetConfig -> "set-config " + snapshot.describe()
        is Operation.SwitchContext -> "switch-context user=$userId landscape=$landscape"
        Operation.ClearMarkers -> "clear-markers"
        is Operation.CallbackOp ->
            (if (reentrant) "reentrant-callback " else "callback ") + callback.describe()
    }

    private data class Snapshot(
        val viewportMode: String,
        val fontMode: String,
        val scale: Int,
        val fontPercent: Int,
    )

    private data class Callback(
        val snapshot: Snapshot,
        val userId: Int,
        val landscape: Boolean,
        val windowed: Boolean,
        val entryName: String,
    )

    private data class RuntimeStateKey(
        val userId: Int,
        val landscape: Boolean,
    )

    private companion object {
        const val ENTRY_LAUNCH = "launch-activity-item"
        const val ENTRY_CONFIG_DISPATCH = "config-dispatch"
        const val SEED_COUNT = 48
        const val OPERATION_COUNT = 81
        const val USER_COUNT = 4
        const val BASELINE_DENSITY_DPI = 420
        const val EPSILON = 0.0001f
        val SCALES = intArrayOf(70_000, 80_000, 100_000, 125_000, 160_000, 200_000)
        val FONT_PERCENTS = intArrayOf(75, 100, 125, 150, 175)
        val ROUTES = listOf(
            ViewportApplyMode.OFF to FontApplyMode.OFF,
            ViewportApplyMode.OFF to FontApplyMode.SYSTEM_EMULATION,
            ViewportApplyMode.OFF to FontApplyMode.FIELD_REWRITE,
            ViewportApplyMode.SYSTEM to FontApplyMode.OFF,
            ViewportApplyMode.SYSTEM to FontApplyMode.SYSTEM_EMULATION,
            ViewportApplyMode.SYSTEM to FontApplyMode.FIELD_REWRITE,
            ViewportApplyMode.COMPAT to FontApplyMode.OFF,
            ViewportApplyMode.COMPAT to FontApplyMode.SYSTEM_EMULATION,
            ViewportApplyMode.COMPAT to FontApplyMode.FIELD_REWRITE,
            ViewportApplyMode.AUTO to FontApplyMode.OFF,
            ViewportApplyMode.AUTO to FontApplyMode.SYSTEM_EMULATION,
            ViewportApplyMode.AUTO to FontApplyMode.FIELD_REWRITE,
        )
        val PORTRAIT_PIXELS = 1080 to 2376
        val LANDSCAPE_PIXELS = 2376 to 1080
    }
}
