package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesConfigurationRead
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class ResourcesReadRelativeScaleTest {
    private fun installRoute(
        targetSpec: ViewportTargetSpec,
        requestedMode: String,
        systemHooksEnabled: Boolean,
    ): Long = requireNotNull(
        ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            targetSpec,
            requestedMode,
            null,
            null,
            viewportEnabled = true,
            systemHooksEnabled = systemHooksEnabled,
        ),
    ).generation

    private fun currentRouteGeneration(packageName: String): Long =
        requireNotNull(ProcessRuntimeSnapshotRegistry.forPackage(packageName)) {
            "install a process route for $packageName before publishing viewport state"
        }.generation

    private fun stateFor(
        packageName: String,
        targetSpec: ViewportTargetSpec,
    ): VirtualDisplayOverride.Result? {
        // Display records are generation bound; without an installed route this package
        // cannot have published one, so "no state" is the honest answer.
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            ?: return null
        return VirtualDisplayState.getForTarget(packageName, targetSpec, null, generation)
    }
    @Before
    fun setUp() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
        ResourcesReadHooker.resetHotPathSamplerForTest()
    }

    @After
    fun tearDown() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        ResourcesReadHooker.resetHotPathSamplerForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ViewportConfigurationScope.resetReflectionCacheForTest()
        VirtualDisplayState.resetForHotReload()
        WindowBoundsState.clearForTest()
        ResourcesFontScheduler.clearForTest()
        ResourcesMetricsReadReuse.clearForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    @Test
    fun displayReadWithoutResourceIdentityPassesThroughAndKeepsPublishedResultStable() {
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)
        installRoute(targetSpec, ViewportApplyMode.AUTO, systemHooksEnabled = true)
        ViewportRuntimeMarkerBridge.publish(
            PACKAGE_NAME,
            ViewportRuntimeMarkerBridge.createRecord(
                PACKAGE_NAME,
                targetSpec,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        val physical = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val scaled = Configuration().apply {
            densityDpi = 400
            screenWidthDp = 432
            screenHeightDp = 950
            smallestScreenWidthDp = 432
            fontScale = 1.0f
        }

        ResourcesReadHooker.applyConfigurationOverride(
            physical,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )
        ResourcesReadHooker.applyConfigurationOverride(
            scaled,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(360, physical.screenWidthDp)
        assertEquals(792, physical.screenHeightDp)
        assertEquals(360, physical.smallestScreenWidthDp)
        assertEquals(480, physical.densityDpi)
        assertEquals(432, scaled.screenWidthDp)
        assertEquals(950, scaled.screenHeightDp)
        assertEquals(432, scaled.smallestScreenWidthDp)
        assertEquals(400, scaled.densityDpi)
    }

    @Test
    fun displayConfigurationReadWithoutResourceIdentityPassesThroughWithoutPublishingRecord() {
        val config = Configuration()
        config.densityDpi = 420
        config.screenWidthDp = 400
        config.screenHeightDp = 800
        config.smallestScreenWidthDp = 400
        config.fontScale = 1.0f
        val targetSpec = ViewportTargetSpec.relativeScale(90000)
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            config.screenWidthDp,
            config.screenHeightDp,
            config.smallestScreenWidthDp,
            config.densityDpi,
            1080,
            2160,
        )
        // COMPAT route: app-process publication and lookup are generation bound.
        installRoute(targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            source,
            ViewportOverride.Result(360, 720, 360, 467),
            null,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(PACKAGE_NAME),
        )
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHooker.applyConfigurationOverride(
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(400, config.screenWidthDp)
        assertEquals(800, config.screenHeightDp)
        assertEquals(400, config.smallestScreenWidthDp)
        assertEquals(420, config.densityDpi)
        val record = VirtualDisplayState.findBySignature(
            PACKAGE_NAME,
            targetSpec,
            ViewportRuntimeMarkerBridge.configurationSignature(
                360,
                720,
                360,
                467,
                ViewportSourceSnapshot.SCOPE_DISPLAY,
            ),
            currentRouteGeneration(PACKAGE_NAME),
        )
        assertNotNull(record)
        assertEquals(ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, record!!.provenance)
    }

    @Test
    fun relativeScaleConfigurationReadDoesNotDeriveWithoutDisplayBaseline() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 640
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.relativeScale(150000))
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        // Route present, display baseline absent: the read must not invent one.
        installRoute(ViewportTargetSpec.relativeScale(150000), ViewportApplyMode.COMPAT, false)

        ResourcesReadHooker.applyConfigurationOverride(
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(640, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
        assertNull(stateFor(PACKAGE_NAME, ViewportTargetSpec.relativeScale(150000)))
    }

    @Test
    fun compatWindowConfigurationReadKeepsSourceDensityAndProjectsWindowGeometry() {
        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 640
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val targetSpec = ViewportTargetSpec.relativeScale(119000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        }
        // The window read reuses this generation's settled target width, so the route must
        // exist before publication.
        installRoute(targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(428, 942, 428, 404),
            VirtualDisplayOverride.Result(428, 942, 428, 404, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(PACKAGE_NAME),
        )
        WindowBoundsState.record(PACKAGE_NAME, 759, 144, 1839, 2064)

        ResourcesConfigurationRead.apply(
            resourceScope = Any(),
            config = config,
            packageName = PACKAGE_NAME,
            store = store,
            sourceTag = "ResourcesRead(getConfiguration)",
            windowScopedOverride = true,
        )

        assertEquals(428, config.screenWidthDp)
        assertEquals(760, config.screenHeightDp)
        assertEquals(428, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun relativeScaleWindowConfigurationReadKeepsWindowGeometryForBorrowTarget() {
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        val displaySource = Configuration()
        displaySource.densityDpi = 480
        displaySource.screenWidthDp = 360
        displaySource.screenHeightDp = 792
        displaySource.smallestScreenWidthDp = 360
        displaySource.fontScale = 1.0f
        // A window borrows this generation's published display record.
        installRoute(targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(
                displaySource.screenWidthDp,
                displaySource.screenHeightDp,
                displaySource.smallestScreenWidthDp,
                displaySource.densityDpi,
                1080,
                2376,
            ),
            ViewportOverride.Result(540, 1188, 540, 320),
            null,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(PACKAGE_NAME),
        )
        val windowConfig = Configuration()
        windowConfig.densityDpi = 480
        windowConfig.screenWidthDp = 360
        windowConfig.screenHeightDp = 640
        windowConfig.smallestScreenWidthDp = 360
        windowConfig.fontScale = 1.0f
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            null,
            windowConfig,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
            true,
        )

        assertEquals(360, windowConfig.screenWidthDp)
        assertEquals(640, windowConfig.screenHeightDp)
        assertEquals(360, windowConfig.smallestScreenWidthDp)
        assertEquals(480, windowConfig.densityDpi)
    }

    @Test
    fun relativeScaleWindowConfigurationReadRepairsStaleDisplayGeometryWhenBoundsAreKnown() {
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val displaySource = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        // The window repair reads this generation's published display record.
        installRoute(targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(
                displaySource.screenWidthDp,
                displaySource.screenHeightDp,
                displaySource.smallestScreenWidthDp,
                displaySource.densityDpi,
                1080,
                2376,
            ),
            ViewportOverride.Result(432, 950, 432, 400),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(PACKAGE_NAME),
        )
        WindowBoundsState.record(PACKAGE_NAME, 759, 144, 1839, 2064)
        val windowConfig = Configuration().apply {
            densityDpi = 400
            screenWidthDp = 432
            screenHeightDp = 950
            smallestScreenWidthDp = 432
            fontScale = 1.0f
        }
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            null,
            windowConfig,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
            true,
        )

        assertEquals(432, windowConfig.screenWidthDp)
        assertEquals(768, windowConfig.screenHeightDp)
        assertEquals(432, windowConfig.smallestScreenWidthDp)
        assertEquals(400, windowConfig.densityDpi)
    }

    @Test
    fun relativeScaleWindowUsesTheCallbackSizeInsteadOfTheLatchedWindow() {
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val displaySource = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        // The window read derives from this generation's published display record.
        installRoute(targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(
                displaySource.screenWidthDp,
                displaySource.screenHeightDp,
                displaySource.smallestScreenWidthDp,
                displaySource.densityDpi,
                1080,
                2376,
            ),
            ViewportOverride.Result(432, 950, 432, 400),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(PACKAGE_NAME),
        )
        WindowBoundsState.record(PACKAGE_NAME, 759, 144, 1839, 2064)
        val windowConfig = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 480
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            null,
            windowConfig,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
            true,
        )

        assertEquals(432, windowConfig.screenWidthDp)
        assertEquals(576, windowConfig.screenHeightDp)
        assertEquals(432, windowConfig.smallestScreenWidthDp)
        assertEquals(480, windowConfig.densityDpi)
    }

    @Test
    fun relativeScaleMetricsReadDoesNotDeriveWithoutDisplayBaseline() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 640
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.relativeScale(150000))
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        // Route present, display baseline absent.
        installRoute(ViewportTargetSpec.relativeScale(150000), ViewportApplyMode.COMPAT, false)

        ResourcesReadHooker.applyMetricsOverride(
            null,
            metrics,
            config,
            PACKAGE_NAME,
            store,
        )

        assertEquals(480, metrics.densityDpi)
        assertEquals(DensityOverride.densityFromDpi(480), metrics.density, 0.0001f)
        assertEquals(
            DensityOverride.scaledDensityFrom(480, 1.0f),
            metrics.readScaledDensity(),
            0.0001f,
        )
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
        assertNull(stateFor(PACKAGE_NAME, ViewportTargetSpec.relativeScale(150000)))
    }

    @Test
    fun relativeScaleWindowMetricsReadDoesNotDeriveWithoutDisplayBaseline() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 640
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.relativeScale(150000))
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
        // Route present, display baseline absent.
        installRoute(ViewportTargetSpec.relativeScale(150000), ViewportApplyMode.COMPAT, false)

        ResourcesReadHooker.applyMetricsOverrideForTest(
            null,
            metrics,
            config,
            PACKAGE_NAME,
            true,
            store,
        )

        assertEquals(480, metrics.densityDpi)
        assertEquals(DensityOverride.densityFromDpi(480), metrics.density, 0.0001f)
        assertEquals(
            DensityOverride.scaledDensityFrom(480, 1.0f),
            metrics.readScaledDensity(),
            0.0001f,
        )
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
        assertNull(stateFor(PACKAGE_NAME, ViewportTargetSpec.relativeScale(150000)))
    }

    @Test
    fun relativeScaleWindowMetricsReadUsesBorrowedRecordDensityWithoutCompounding() {
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        val displaySource = Configuration()
        displaySource.densityDpi = 480
        displaySource.screenWidthDp = 360
        displaySource.screenHeightDp = 792
        displaySource.smallestScreenWidthDp = 360
        displaySource.fontScale = 1.0f
        // The window metrics read borrows this generation's published display density.
        installRoute(targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(
                displaySource.screenWidthDp,
                displaySource.screenHeightDp,
                displaySource.smallestScreenWidthDp,
                displaySource.densityDpi,
                1080,
                2376,
            ),
            ViewportOverride.Result(540, 1188, 540, 320),
            null,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(PACKAGE_NAME),
        )
        val config = Configuration()
        config.densityDpi = 320
        config.screenWidthDp = 360
        config.screenHeightDp = 640
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 320
        metrics.density = 2.0f
        metrics.writeScaledDensity(2.0f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHooker.applyMetricsOverrideForTest(
            null,
            metrics,
            config,
            PACKAGE_NAME,
            true,
            store,
        )

        assertEquals(320, metrics.densityDpi)
        assertEquals(DensityOverride.densityFromDpi(320), metrics.density, 0.0001f)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
    }

    @Test
    fun systemOwnedMetricsAreNotResetToPhysicalConfigurationDensity() {
        val targetSpec = ViewportTargetSpec.relativeScale(80000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.SYSTEM)
        store.setSystemServerHooksEnabled(true)
        installRoute(targetSpec, ViewportApplyMode.SYSTEM, systemHooksEnabled = true)
        ViewportRuntimeMarkerBridge.publish(
            PACKAGE_NAME,
            ViewportRuntimeMarkerBridge.createRecord(
                PACKAGE_NAME,
                targetSpec,
                288,
                ViewportSourceSnapshot.systemDisplayInfo(
                    360, 792, 360, 480, 1080, 2376,
                ),
                ViewportOverride.Result(288, 634, 288, 600),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 600
            density = 3.75f
            writeScaledDensity(3.75f)
            widthPixels = 1080
            heightPixels = 2376
        }

        ResourcesReadHooker.applyMetricsOverrideForTest(
            null,
            metrics,
            config,
            PACKAGE_NAME,
            false,
            store,
        )

        assertEquals(600, metrics.densityDpi)
        assertEquals(3.75f, metrics.density, 0.0001f)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(2376, metrics.heightPixels)
    }
    @Test
    fun relativeScaleMixedTargetSmallestWidthMetricsReadUsesBorrowedDensity() {
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        val displaySource = Configuration()
        displaySource.densityDpi = 480
        displaySource.screenWidthDp = 360
        displaySource.screenHeightDp = 792
        displaySource.smallestScreenWidthDp = 360
        displaySource.fontScale = 1.0f
        // The borrowed density comes from this generation's published display record.
        installRoute(targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(
                displaySource.screenWidthDp,
                displaySource.screenHeightDp,
                displaySource.smallestScreenWidthDp,
                displaySource.densityDpi,
                1080,
                2376,
            ),
            ViewportOverride.Result(540, 1188, 540, 320),
            null,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(PACKAGE_NAME),
        )
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 640
        config.smallestScreenWidthDp = 540
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHooker.applyMetricsOverrideForTest(
            null,
            metrics,
            config,
            PACKAGE_NAME,
            true,
            store,
        )

        assertEquals(480, metrics.densityDpi)
        assertEquals(DensityOverride.densityFromDpi(480), metrics.density, 0.0001f)
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
    }
}
