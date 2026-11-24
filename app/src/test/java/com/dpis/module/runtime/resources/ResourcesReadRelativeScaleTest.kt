package com.dpis.module.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.RuntimeEvents
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.runtime.font.ResourcesFontScheduler
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import com.dpis.module.viewport.DensityOverride
import com.dpis.module.viewport.ResourcesMetricsReadReuse
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class ResourcesReadRelativeScaleTest {
    @Before
    fun setUp() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
        ResourcesReadHookInstaller.resetHotPathSamplerForTest()
    }

    @After
    fun tearDown() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        ResourcesReadHookInstaller.resetHotPathSamplerForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ViewportConfigurationScope.resetReflectionCacheForTest()
        VirtualDisplayState.set(null)
        WindowBoundsState.clearForTest()
        ResourcesFontScheduler.clearForTest()
        ResourcesMetricsReadReuse.clearForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    @Test
    fun systemOwnedFullscreenReadScalesSourceAndKeepsPublishedResultStable() {
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)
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

        ResourcesReadHookInstaller.applyConfigurationOverride(
            physical,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )
        ResourcesReadHookInstaller.applyConfigurationOverride(
            scaled,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(432, physical.screenWidthDp)
        assertEquals(950, physical.screenHeightDp)
        assertEquals(432, physical.smallestScreenWidthDp)
        assertEquals(400, physical.densityDpi)
        assertEquals(432, scaled.screenWidthDp)
        assertEquals(950, scaled.screenHeightDp)
        assertEquals(432, scaled.smallestScreenWidthDp)
        assertEquals(400, scaled.densityDpi)
    }

    @Test
    fun relativeScaleConfigurationReadBorrowsTargetWithoutPublishingRecord() {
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
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            source,
            ViewportOverride.Result(360, 720, 360, 467),
            null,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
        )
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHookInstaller.applyConfigurationOverride(
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(720, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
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

        ResourcesReadHookInstaller.applyConfigurationOverride(
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(640, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
        assertNull(VirtualDisplayState.get())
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
        VirtualDisplayState.publish(
            PACKAGE_NAME,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(428, 942, 428, 404),
            VirtualDisplayOverride.Result(428, 942, 428, 404, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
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

        ResourcesReadHookInstaller.applyConfigurationOverrideForTest(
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

        ResourcesReadHookInstaller.applyConfigurationOverrideForTest(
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

        ResourcesReadHookInstaller.applyConfigurationOverrideForTest(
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
        metrics.scaledDensity = 3.0f
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.relativeScale(150000))
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHookInstaller.applyMetricsOverride(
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
            metrics.scaledDensity,
            0.0001f,
        )
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
        assertNull(VirtualDisplayState.get())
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
        metrics.scaledDensity = 3.0f
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.relativeScale(150000))
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHookInstaller.applyMetricsOverrideForTest(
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
            metrics.scaledDensity,
            0.0001f,
        )
        assertEquals(1080, metrics.widthPixels)
        assertEquals(1920, metrics.heightPixels)
        assertNull(VirtualDisplayState.get())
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
        metrics.scaledDensity = 2.0f
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHookInstaller.applyMetricsOverrideForTest(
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
            scaledDensity = 3.75f
            widthPixels = 1080
            heightPixels = 2376
        }

        ResourcesReadHookInstaller.applyMetricsOverrideForTest(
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
        metrics.scaledDensity = 3.0f
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(PACKAGE_NAME, targetSpec)
        store.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)

        ResourcesReadHookInstaller.applyMetricsOverrideForTest(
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
}
