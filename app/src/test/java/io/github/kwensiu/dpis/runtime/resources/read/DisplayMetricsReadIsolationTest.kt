package io.github.kwensiu.dpis.runtime.resources.read

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.ResourcesReadHookPolicy
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.stableConfig
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.stableMetrics
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.model.ConfigurationDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsPixelPolicy
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionScope
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionTarget
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import io.github.kwensiu.dpis.viewport.window.WindowScopeDecision
import io.github.kwensiu.dpis.viewport.window.WindowScopeDetector
import io.github.kwensiu.dpis.viewport.window.WindowScopeInput
import io.github.kwensiu.dpis.viewport.window.WindowScopeKind
import io.github.kwensiu.dpis.viewport.window.WindowScopeResolver
import io.github.kwensiu.dpis.writeScaledDensity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class DisplayMetricsReadIsolationTest {
    private val resources = TestResources()
    private val system = TestResources()
    private val isolation = newIsolation()
    private val live get() = resources.mMetrics
    private val target = ViewportTargetSpec.absoluteDp(360)
    private val store = DpisConfigStore(FakePrefs())
    private var scope = WindowScopeKind.DISPLAY
    private var generation = 0L

    @Before
    fun setUp() {
        WindowScopeResolver.register(object : WindowScopeDetector {
            override fun detect(input: WindowScopeInput) = WindowScopeDecision(scope)
        })
        generation = install()
    }

    @After
    fun tearDown() {
        ViewportRuntimeMarkerBridge.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        AppProcessDensityProjection.resetForTest()
        ResourceProjectionRegistry.clearForHotReload()
        ResourcesMetricsReadReuse.clearForTest()
        SettledResourceState.clearForTest()
        VirtualDisplayState.resetForHotReload()
        WindowScopeResolver.resetForTest()
        WindowBoundsState.clearForTest()
        DensityOverride.resetProcessBitmapDensityForTest()
    }

    private fun install() = requireNotNull(
        ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME, target, ViewportApplyMode.COMPAT, null, null,
            viewportEnabled = true, systemHooksEnabled = false,
        ),
    ).generation

    private fun publish() {
        VirtualDisplayState.publish(
            PACKAGE_NAME, target,
            ViewportSourceSnapshot.systemDisplayInfo(360, 736, 360, 480, 1080, 2208),
            ViewportOverride.Result(360, 736, 360, 480),
            VirtualDisplayOverride.Result(360, 736, 360, 480, 1080, 2208),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            generation,
        )
    }

    // The local Android jar throws from Resources.getSystem and DisplayMetrics.setTo.
    private fun newIsolation() = DisplayMetricsReadIsolation(system) { source ->
        DisplayMetrics().apply {
            densityDpi = source.densityDpi
            density = source.density
            widthPixels = source.widthPixels
            heightPixels = source.heightPixels
            writeScaledDensity(source.readScaledDensity())
        }
    }

    private fun callbacks() = ResourcesReadCallbacks(
        PACKAGE_NAME, store, null, ResourcesReadHookPolicy.FULL,
        AppProcessDensityProjection.freezeRoute(store, PACKAGE_NAME), newIsolation(),
    )

    private fun repair(
        owner: TestResources = resources,
        result: DisplayMetrics = owner.mMetrics,
        before: Int = 512,
    ) = isolation.afterRead(owner, result, owner.configuration, before, result.density, PACKAGE_NAME, generation, null)

    @Suppress("DEPRECATION")
    private class TestResources : Resources(null, null, null), HookBackend.Chain {
        var mMetrics = stableMetrics()
        var scratch: DisplayMetrics? = null
        private val config = stableConfig()
        override fun getConfiguration(): Configuration = config
        override val thisObject get() = this
        override val args = emptyList<Any?>()
        override fun getArg(index: Int) = args[index]
        override fun proceed() = scratch ?: mMetrics
        override fun proceed(args: Array<Any?>) = proceed()
    }

    @Test
    fun publishedDisplayStopsRepeatedCallerWritesFromReachingLiveMetrics() {
        publish()
        val reader = callbacks()
        fun read() = reader.metrics(resources) as DisplayMetrics
        assertSame(live, read())
        overwrite(live)
        assertSame(live, read())
        assertEquals(480, live.densityDpi)
        assertSame(live, read())
        overwrite(live)
        val escaped = read()
        assertNotSame(live, escaped)
        overwrite(escaped)
        val next = read()
        assertNotSame(escaped, next)
        assertNotSame(live, next)
        assertEquals(480, next.densityDpi)
        assertEquals(480, live.densityDpi)
        assertEquals(3f, live.density, 0f)
        assertSame(live, callbacks().metrics(resources))
    }

    @Test
    fun aDifferentForeignDpiCannotExposeAnAlreadyIsolatedLiveObject() {
        publish()
        val reader = callbacks()
        overwrite(live)
        assertSame(live, reader.metrics(resources))
        overwrite(live)
        val firstCopy = reader.metrics(resources)
        assertNotSame(live, firstCopy)

        live.densityDpi = 524
        live.density = 3.275f
        val repaired = reader.metrics(resources) as DisplayMetrics
        assertNotSame(live, repaired)
        assertNotSame(firstCopy, repaired)
        assertEquals(480, repaired.densityDpi)
        assertNotSame(live, reader.metrics(resources))
    }

    @Test
    fun repeatedDensityOnlyCorrectionsIsolateTheLiveSettledObjectAtUnchangedDpi() {
        SettledResourceState.recordSettledTarget(PACKAGE_NAME, generation, ViewportOverride.Result(360, 736, 360, 480))
        val reader = callbacks()
        fun read() = reader.metrics(resources) as DisplayMetrics
        live.density = 3.2f
        assertSame(live, read())
        assertEquals(3f, live.density, 0f)
        live.density = 3.25f
        assertSame(live, read())
        assertSame(live, read())
        live.density = 3.25f
        val copy = read()
        assertNotSame(live, copy)
        assertEquals(480, copy.densityDpi)
        assertEquals(3f, copy.density, 0f)
        copy.density = 4f
        assertEquals(3f, live.density, 0f)
        assertNotSame(live, read())
    }

    @Test
    fun fontAndPixelCorrectionsAloneDoNotTriggerDensityIsolation() {
        publish()
        val reader = callbacks()
        repeat(3) {
            live.writeScaledDensity(3.25f)
            live.heightPixels = 2200
            assertSame(live, reader.metrics(resources))
            assertEquals(3f, live.readScaledDensity(), 0f)
            assertEquals(2208, live.heightPixels)
        }
    }

    @Test
    fun invalidScratchFallbackPreservesIsolationWithoutCountingAsAnotherRepair() {
        publish()
        val reader = callbacks()
        fun read() = reader.metrics(resources) as DisplayMetrics
        fun fallback(): DisplayMetrics {
            ResourcesMetricsReadReuse.remember(
                resources, live.densityDpi, live.density.toBits(), live.readScaledDensity().toBits(),
                live.widthPixels, live.heightPixels, System.nanoTime(),
            )
            resources.scratch = DisplayMetrics()
            return try {
                read()
            } finally {
                resources.scratch = null
            }
        }

        overwrite(live)
        assertSame(live, read())
        assertSame(live, fallback())
        overwrite(live)
        assertNotSame(live, read())
        val returned = fallback()
        assertNotSame(live, returned)
        assertEquals(480, returned.densityDpi)
        overwrite(returned)
        assertEquals(480, live.densityDpi)
        assertNotSame(live, read())
    }

    private fun installSystemRoute(): ViewportTargetSpec {
        val spec = ViewportTargetSpec.relativeScale(120000)
        ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME, spec, ViewportApplyMode.SYSTEM, null, null,
            viewportEnabled = true, systemHooksEnabled = true,
        )
        return spec
    }

    private fun publishSystemDisplay(spec: ViewportTargetSpec, height: Int) {
        ViewportRuntimeMarkerBridge.publish(
            PACKAGE_NAME,
            ViewportRuntimeMarkerBridge.createRecord(
                PACKAGE_NAME, spec, 360,
                ViewportSourceSnapshot.systemDisplayInfo(300, 613, 300, 576, 1080, 2208),
                ViewportOverride.Result(360, height, 360, 480),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
    }

    @Test
    fun reenabledReaderRequiresTheCurrentSystemDisplayBeforeRepairingCallerWrites() {
        val spec = installSystemRoute()
        overwrite(live)
        publishSystemDisplay(spec, 600)
        assertSame(live, callbacks().metrics(resources))
        assertEquals(512, live.densityDpi)
        publishSystemDisplay(spec, 736)
        val reader = callbacks()
        assertSame(live, reader.metrics(resources))
        assertEquals(480, live.densityDpi)
        overwrite(live)
        overwrite(reader.metrics(resources) as DisplayMetrics)
        assertEquals(480, live.densityDpi)
    }

    @Test
    fun recoveredSystemDisplayCannotOverwriteAnotherConfigurationOrPixelGeometry() {
        publishSystemDisplay(installSystemRoute(), 736)
        val reader = callbacks()
        overwrite(live)
        reader.metrics(resources)
        assertEquals(480, live.densityDpi)

        val other = TestResources()
        overwrite(other.mMetrics)
        other.mMetrics.heightPixels = 1800
        assertSame(other.mMetrics, reader.metrics(other))
        assertEquals(512, other.mMetrics.densityDpi)
        assertEquals(1800, other.mMetrics.heightPixels)
        other.mMetrics.heightPixels = 2208
        other.configuration.screenHeightDp = 600
        reader.metrics(other)
        assertEquals(512, other.mMetrics.densityDpi)
        other.configuration.screenHeightDp = 736
        other.configuration.densityDpi = 420
        reader.metrics(other)
        assertEquals(512, other.mMetrics.densityDpi)

        overwrite(live)
        assertNotSame(live, reader.metrics(resources))
        assertEquals(480, live.densityDpi)
        assertNotSame(live, reader.metrics(resources))
    }

    @Test
    fun decisionAndAlreadyMatchingFastPathRespectTheSameObjectBoundary() {
        val decision = ResourceProjectionDecision(
            generation, ResourceProjectionScope.DISPLAY, null,
            ResourceProjectionTarget(360, 736, 360, 480, 1080, 2208),
            ConfigurationDensityPolicy.TARGET, MetricsDensityPolicy.TARGET,
            MetricsPixelPolicy.DISPLAY, writable = true, reason = "bound_identity",
        )
        ResourceProjectionRegistry.rememberDecision(resources, PACKAGE_NAME, decision)
        val reader = callbacks()
        overwrite(live)
        assertSame(live, reader.metrics(resources))
        overwrite(live)
        assertNotSame(live, reader.metrics(resources))
        assertNotSame(live, reader.metrics(resources))
        ResourceProjectionRegistry.rememberDecision(
            resources, PACKAGE_NAME, decision.copy(scope = ResourceProjectionScope.WINDOW),
        )
        assertSame(live, reader.metrics(resources))
    }

    @Test
    fun identityAndRepeatedForeignDensityAreBothRequired() {
        publish()
        val other = TestResources()
        val scratch = stableMetrics()
        repeat(2) {
            assertSame(system.mMetrics, repair(system))
            assertSame(scratch, repair(result = scratch))
        }
        assertSame(live, repair())
        assertSame(other.mMetrics, repair(other))
        assertSame(live, repair(before = 524))
        assertNotSame(live, repair(before = 524))
        resources.mMetrics = stableMetrics()
        assertSame(live, repair(before = 524))
    }

    @Test
    fun leavingDisplayScopeRequiresNewConflicts() {
        publish()
        val reader = callbacks()
        for (kind in listOf(WindowScopeKind.WINDOW, WindowScopeKind.UNKNOWN)) {
            overwrite(live)
            assertSame(live, reader.metrics(resources))
            overwrite(live)
            assertNotSame(live, reader.metrics(resources))
            scope = kind
            assertSame(live, reader.metrics(resources))
            scope = WindowScopeKind.DISPLAY
            assertSame(live, reader.metrics(resources))
        }
    }

    @Test
    fun invalidMetricsOrConfigurationClearTheRepairHistory() {
        publish()
        assertSame(live, repair())
        assertNotSame(live, repair())
        live.widthPixels = 0
        repeat(2) { assertSame(live, repair()) }
        live.widthPixels = 1080
        resources.configuration.fontScale = Float.POSITIVE_INFINITY
        repeat(2) { assertSame(live, repair()) }
        resources.configuration.fontScale = 1f
        resources.configuration.densityDpi = 320
        repeat(2) { assertSame(live, repair()) }
        resources.configuration.densityDpi = 480
        assertSame(live, repair())
    }

    @Test
    fun stableCopiesReflectCurrentFontButPixelChangesRequireNewRepairs() {
        publish()
        assertSame(live, repair())
        assertNotSame(live, repair())
        live.writeScaledDensity(2.25f)
        val copy = repair(before = live.densityDpi)
        assertNotSame(live, copy)
        assertEquals(2.25f, copy.readScaledDensity(), 0f)
        live.heightPixels -= 1
        assertSame(live, repair(before = live.densityDpi))
        assertSame(live, repair())
        assertNotSame(live, repair())
    }

    @Test
    fun disabledOrReinstalledViewportNeedsFreshProjectionAndFreshConflicts() {
        repeat(2) { assertSame(live, repair()) }
        publish()
        assertSame(live, repair())
        assertNotSame(live, repair())
        ProcessRuntimeSnapshotRegistry.installFontOnly(PACKAGE_NAME, 75, "field_rewrite")
        assertSame(live, repair())
        val nextGeneration = install()
        assertSame(live, repair())
        generation = nextGeneration
        publish()
        assertSame(live, repair())
        assertNotSame(live, repair())
    }

    private fun overwrite(metrics: DisplayMetrics) {
        metrics.densityDpi = 512
        metrics.density = 3.2f
        metrics.writeScaledDensity(3.2f)
    }
}
