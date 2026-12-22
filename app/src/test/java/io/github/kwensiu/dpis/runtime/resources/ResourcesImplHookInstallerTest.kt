package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.FakePrefs
import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.resources.ResourceProjectionTestIdentityFixture
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplProjectionWriter
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller.shouldPublishResourcesImplResultForTest
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller.applyDensityOverride as applyDensityOverrideWithIdentity
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller.applyDensityOverrideForTest as applyDensityOverrideForTestWithIdentity

class ResourcesImplHookInstallerTest {
    private val resourceIdentityFixture = ResourceProjectionTestIdentityFixture()

    @Before
    fun setUp() {
        DensityOverride.resetProcessBitmapDensityForTest()
        clearProcessViewportState()
    }

    @After
    fun tearDown() {
        DensityOverride.resetProcessBitmapDensityForTest()
        clearProcessViewportState()
        WindowBoundsState.clearForTest()
        ResourcesFontScheduler.clearForTest()
    }

    private fun clearProcessViewportState() {
        VirtualDisplayState.resetForHotReload()
        resourceIdentityFixture.clear()
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.clearForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    /**
     * Installs the process route a real process would have frozen before the first
     * Resources callback. Generation-bound projection requires it: without a route the
     * coordinator rejects every callback and the test would assert nothing.
     */
    private fun installRoute(
        packageName: String,
        store: DpisConfigStore,
        viewportEnabled: Boolean = true,
    ) {
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            store.getTargetViewportSpec(packageName),
            store.getTargetViewportApplyMode(packageName),
            store.getTargetFontScalePercent(packageName),
            store.getTargetFontApplyMode(packageName),
            viewportEnabled,
            store.isSystemServerHooksEnabled(),
        )
    }

    private fun currentRouteGeneration(packageName: String): Long =
        requireNotNull(ProcessRuntimeSnapshotRegistry.forPackage(packageName)) {
            "install a process route for $packageName before publishing viewport state"
        }.generation

    private fun publishState(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        result: VirtualDisplayOverride.Result,
        provenance: String = ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
    ) {
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
                result.widthPx,
                result.heightPx,
            ),
            ViewportOverride.Result(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
            ),
            result,
            provenance,
            currentRouteGeneration(packageName),
        )
    }

    private fun stateFor(
        packageName: String,
        targetSpec: ViewportTargetSpec,
    ): VirtualDisplayOverride.Result? = VirtualDisplayState.getForTarget(
        packageName,
        targetSpec,
        null,
        currentRouteGeneration(packageName),
    )

    @Test
    fun updateRestoresMissingMetricsPixelsFromItsValidConfiguration() {
        val packageName = "com.example.viewport.missing-metrics-pixels"
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        installRoute(packageName, store, viewportEnabled = false)
        val configuration = Configuration().apply {
            screenWidthDp = 432
            screenHeightDp = 883
            smallestScreenWidthDp = 432
            densityDpi = 400
            fontScale = 1.2f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 400
            density = 2.5f
            writeScaledDensity(3f)
        }

        val changed = ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
            MetricsImplementation(metrics),
            packageName,
            configuration,
            store,
            policy = null,
            viewportHandlingEnabled = false,
        )

        Assert.assertTrue(changed)
        Assert.assertEquals(1080, metrics.widthPixels)
        Assert.assertEquals(2208, metrics.heightPixels)
        Assert.assertEquals(400, metrics.densityDpi)
        Assert.assertEquals(3f, metrics.readScaledDensity(), 0.0001f)
    }


    @Test
    fun updateKeepsExistingResourcePixelGeometryWhenConfigurationDiffers() {
        val packageName = "com.example.viewport.existing-metrics-pixels"
        val store = DpisConfigStore(FakePrefs())
        installRoute(packageName, store, viewportEnabled = false)
        val configuration = Configuration().apply {
            screenWidthDp = 432
            screenHeightDp = 883
            densityDpi = 400
            fontScale = 1.2f
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 400
            density = 2.5f
            writeScaledDensity(3f)
        }

        val changed = ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
            MetricsImplementation(metrics),
            packageName,
            configuration,
            store,
            policy = null,
            viewportHandlingEnabled = false,
        )

        Assert.assertFalse(changed)
        Assert.assertEquals(1080, metrics.widthPixels)
        Assert.assertEquals(2376, metrics.heightPixels)
    }

    @Test
    fun updateFillsOnlyMissingResourcePixelDimension() {
        val packageName = "com.example.viewport.partial-metrics-pixels"
        val store = DpisConfigStore(FakePrefs())
        installRoute(packageName, store, viewportEnabled = false)
        val configuration = Configuration().apply {
            screenWidthDp = 432
            screenHeightDp = 883
            densityDpi = 400
            fontScale = 1.2f
        }
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            densityDpi = 400
            density = 2.5f
            writeScaledDensity(3f)
        }

        val changed = ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
            MetricsImplementation(metrics),
            packageName,
            configuration,
            store,
            policy = null,
            viewportHandlingEnabled = false,
        )

        Assert.assertTrue(changed)
        Assert.assertEquals(1080, metrics.widthPixels)
        Assert.assertEquals(2208, metrics.heightPixels)
    }

    @Test
    fun creationSeedDoesNotDerivePixelsFromTransientConfiguration() {
        val configuration = Configuration().apply {
            screenWidthDp = 18
            screenHeightDp = 31
            densityDpi = 9603
            fontScale = 1f
        }
        val metrics = DisplayMetrics()

        val changed = ResourcesImplProjectionWriter.applyCreationSeed(
            MetricsImplementation(metrics),
            9603,
            1f,
            configuration = configuration,
        )

        Assert.assertTrue(changed)
        Assert.assertEquals(9603, metrics.densityDpi)
        Assert.assertEquals(0, metrics.widthPixels)
        Assert.assertEquals(0, metrics.heightPixels)
    }

    @Test
    fun updateDoesNotDerivePixelsFromTransientConfiguration() {
        val packageName = "com.example.viewport.transient-metrics-pixels"
        val store = DpisConfigStore(FakePrefs())
        installRoute(packageName, store, viewportEnabled = false)
        val configuration = Configuration().apply {
            screenWidthDp = 18
            screenHeightDp = 31
            densityDpi = 9603
            fontScale = 1f
        }
        val metrics = DisplayMetrics()

        val changed = ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
            MetricsImplementation(metrics),
            packageName,
            configuration,
            store,
            policy = null,
            viewportHandlingEnabled = false,
        )

        Assert.assertTrue(changed)
        Assert.assertEquals(9603, metrics.densityDpi)
        Assert.assertEquals(0, metrics.widthPixels)
        Assert.assertEquals(0, metrics.heightPixels)
    }

    @Test
    fun transientTinyResourcesConfigurationIsLeftUntouched() {
        val packageName = "com.example.viewport.transient"
        val prefs = FakePrefs()
        putCompatViewport(prefs, packageName, 299)
        val store = DpisConfigStore(prefs)
        val config = Configuration().apply {
            screenWidthDp = 18
            screenHeightDp = 31
            smallestScreenWidthDp = 18
            densityDpi = 9603
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 9603
            density = 60.01875f
            writeScaledDensity(60.01875f)
            widthPixels = 1080
            heightPixels = 2376
        }

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(18, config.screenWidthDp.toLong())
        Assert.assertEquals(31, config.screenHeightDp.toLong())
        Assert.assertEquals(9603, config.densityDpi.toLong())
        Assert.assertEquals(1.0f, config.fontScale, 0.0f)
        Assert.assertEquals(9603, metrics.densityDpi.toLong())
        Assert.assertEquals(60.01875f, metrics.readScaledDensity(), 0.0f)
    }

    @Test
    fun compactWindowConfigurationWithRealDensityIsProjected() {
        // 248x441dp at 697dpi rounds to 1080x1921, within the callback pixel tolerance.
        // This is a real compact-phone form factor, not an intermediate frame.
        val packageName = "com.example.viewport.compact-window"
        val prefs = FakePrefs()
        putCompatViewport(prefs, packageName, 299)
        val store = DpisConfigStore(prefs)
        val config = Configuration().apply {
            screenWidthDp = 248
            screenHeightDp = 441
            smallestScreenWidthDp = 248
            densityDpi = 697
            fontScale = 1.0f
        }
        val metrics = windowMetrics(1080, 1920)

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(299, config.screenWidthDp.toLong())
        Assert.assertEquals(697, config.densityDpi.toLong())
        Assert.assertEquals(1.0f, config.fontScale, 0.0f)
    }

    @Test
    fun ignoresUninitializedConfigurationInsteadOfInventingSquareViewport() {
        val config = Configuration()
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 560
        metrics.density = 3.5f
        metrics.writeScaledDensity(3.5f)
        metrics.widthPixels = 1216
        metrics.heightPixels = 2640
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 466)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(0, config.screenWidthDp.toLong())
        Assert.assertEquals(0, config.screenHeightDp.toLong())
        Assert.assertEquals(0, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(0, config.densityDpi.toLong())
        Assert.assertEquals(1.0f, config.fontScale, 0.0001f)
    }

    @Test
    fun rejectsNonPositiveFontScaleResult() {
        val config = Configuration()
        config.fontScale = 1.0f
        val result = FontScaleOverride.Result(1.0f, 0.0f, 0, true)

        Assert.assertFalse(FontScaleOverride.applyToConfiguration(config, result))
        Assert.assertEquals(1.0f, config.fontScale, 0.0001f)
    }

    @Test
    fun compatWithoutMetricsBaselineLeavesViewportConfigurationUntouched() {
        val config = Configuration()
        config.densityDpi = 320
        config.screenWidthDp = 600
        config.screenHeightDp = 1000
        config.smallestScreenWidthDp = 600
        config.fontScale = 1.1f
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", TARGET_WIDTH_DP)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, null, store)

        Assert.assertEquals(600, config.screenWidthDp.toLong())
        Assert.assertEquals(1000, config.screenHeightDp.toLong())
        Assert.assertEquals(600, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(320, config.densityDpi.toLong())
    }

    @Test
    fun displayMetricsFieldsUpdatedWhenPresent() {
        val config = Configuration()
        config.densityDpi = 320
        config.screenWidthDp = 600
        config.screenHeightDp = 1000
        config.smallestScreenWidthDp = 600
        config.fontScale = 1.25f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 320
        metrics.density = 2.0f
        metrics.writeScaledDensity(2.5f)
        metrics.widthPixels = 1200
        metrics.heightPixels = 2000
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", TARGET_WIDTH_DP)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(
            TARGET_WIDTH_DP.toLong(),
            config.screenWidthDp.toLong()
        )
        Assert.assertEquals(600, config.screenHeightDp.toLong())
        Assert.assertEquals(
            TARGET_WIDTH_DP.toLong(),
            config.smallestScreenWidthDp.toLong()
        )
        Assert.assertEquals(320, config.densityDpi.toLong())
        Assert.assertEquals(533, metrics.densityDpi.toLong())
        Assert.assertEquals(DensityOverride.densityFromDpi(533), metrics.density, 0.0001f)
        Assert.assertEquals(
            DensityOverride.scaledDensityFrom(533, config.fontScale),
            metrics.readScaledDensity(),
            0.0001f
        )
        Assert.assertEquals(1200, metrics.widthPixels.toLong())
        Assert.assertEquals(2000, metrics.heightPixels.toLong())
    }

    @Test
    fun fontOnlyResourcesImplRouteLeavesViewportFieldsUntouched() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 600
        config.screenHeightDp = 1000
        config.smallestScreenWidthDp = 600
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = 1200
        metrics.heightPixels = 2000
        val prefs = FakePrefs()
        prefs.edit().putInt("font.bin.mt.plus.canary.scale_percent", 115).commit()
        val store = DpisConfigStore(prefs)

        applyDensityOverrideForTest(
            "bin.mt.plus.canary",
            config,
            metrics,
            store,
            false,
            false,
        )

        Assert.assertEquals(600, config.screenWidthDp.toLong())
        Assert.assertEquals(1000, config.screenHeightDp.toLong())
        Assert.assertEquals(600, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, config.densityDpi.toLong())
        Assert.assertEquals(1.15f, config.fontScale, 0.0001f)
        Assert.assertEquals(480, metrics.densityDpi.toLong())
        Assert.assertEquals(1200, metrics.widthPixels.toLong())
        Assert.assertEquals(2000, metrics.heightPixels.toLong())
        Assert.assertEquals(3.45f, metrics.readScaledDensity(), 0.0001f)
    }

    @Test
    fun skipsOverrideWhenTargetViewportMissing() {
        val config = Configuration()
        config.densityDpi = 480
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(480, config.densityDpi.toLong())
        Assert.assertEquals(480, metrics.densityDpi.toLong())
        Assert.assertEquals(3.0f, metrics.density, 0.0001f)
        Assert.assertEquals(3.0f, metrics.readScaledDensity(), 0.0001f)
    }

    @Test
    fun appliesFontScaleWhenViewportMissing() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        val prefs = FakePrefs()
        prefs.edit().putInt("font.bin.mt.plus.canary.scale_percent", 115).commit()
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(1.15f, config.fontScale, 0.0001f)
        Assert.assertEquals(3.0f, metrics.density, 0.0001f)
        Assert.assertEquals(480, metrics.densityDpi.toLong())
        Assert.assertEquals(
            DensityOverride.scaledDensityFrom(480, 1.15f),
            metrics.readScaledDensity(),
            0.0001f
        )
    }

    @Test
    fun updatesMetricsWhenConfigurationAlreadyMatchesTarget() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = TARGET_WIDTH_DP
        config.screenHeightDp = 600
        config.smallestScreenWidthDp = TARGET_WIDTH_DP
        config.fontScale = 1.15f
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", TARGET_WIDTH_DP)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(
            TARGET_WIDTH_DP.toLong(),
            config.screenWidthDp.toLong()
        )
        Assert.assertEquals(600, config.screenHeightDp.toLong())
        Assert.assertEquals(
            TARGET_WIDTH_DP.toLong(),
            config.smallestScreenWidthDp.toLong()
        )
        Assert.assertEquals(480, config.densityDpi.toLong())
        Assert.assertEquals(480, metrics.densityDpi.toLong())
    }

    @Test
    fun keepsStableVirtualDisplayStateWhenConfigurationAlreadyAtTargetButMetricsAreStale() {
        installRoute("bin.mt.plus.canary", DpisConfigStore(FakePrefs().also {
            putCompatViewport(it, "bin.mt.plus.canary", 200)
        }))
        publishState(
            "bin.mt.plus.canary",
            ViewportTargetSpec.absoluteDp(200),
            VirtualDisplayOverride.Result(200, 409, 200, 864, 600, 1227),
        )
        val config = Configuration()
        config.densityDpi = 864
        config.screenWidthDp = 200
        config.screenHeightDp = 409
        config.smallestScreenWidthDp = 200
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 200)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(
            1080,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(200))!!.widthPx.toLong()
        )
        Assert.assertEquals(
            2208,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(200))!!.heightPx.toLong()
        )
    }

    @Test
    fun inconsistentSourceGeometryDoesNotReuseAStaleTargetBaseline() {
        installRoute("bin.mt.plus.canary", DpisConfigStore(FakePrefs().also {
            putCompatViewport(it, "bin.mt.plus.canary", 800)
        }))
        publishState(
            "bin.mt.plus.canary",
            ViewportTargetSpec.absoluteDp(800),
            VirtualDisplayOverride.Result(800, 1636, 800, 216, 1080, 2209),
        )
        val config = Configuration()
        config.densityDpi = 456
        config.screenWidthDp = 800
        config.screenHeightDp = 1636
        config.smallestScreenWidthDp = 800
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 456
        metrics.density = 2.85f
        metrics.writeScaledDensity(2.85f)
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 800)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(800, config.screenWidthDp.toLong())
        Assert.assertEquals(1636, config.screenHeightDp.toLong())
        Assert.assertEquals(800, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(456, config.densityDpi.toLong())
        Assert.assertEquals(456, metrics.densityDpi.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(2208, metrics.heightPixels.toLong())
        Assert.assertEquals(
            216,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(800))!!.densityDpi.toLong()
        )
    }

    @Test
    fun keepsSharedDensityStableWhenLandscapeConfigAlreadyMatchesTargetShortSide() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 792
        config.screenHeightDp = 360
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.15f

        val metrics = DisplayMetrics()
        metrics.widthPixels = 2376
        metrics.heightPixels = 1080
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.45f)

        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 360)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(
            480,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(360))!!.densityDpi.toLong()
        )
        Assert.assertEquals(
            2376,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(360))!!.widthPx.toLong()
        )
        Assert.assertEquals(
            1080,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(360))!!.heightPx.toLong()
        )
    }

    @Test
    fun targetMatchingSmallestWidthDoesNotRewriteCurrentWindowMetrics() {
        val config = Configuration()
        config.densityDpi = 420
        config.screenWidthDp = 448
        config.screenHeightDp = 970
        config.smallestScreenWidthDp = 411
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1176
        metrics.heightPixels = 2546
        metrics.densityDpi = 420
        metrics.density = 2.625f
        metrics.writeScaledDensity(2.625f)
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 411)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(448, config.screenWidthDp.toLong())
        Assert.assertEquals(970, config.screenHeightDp.toLong())
        Assert.assertEquals(411, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(420, config.densityDpi.toLong())
        Assert.assertEquals(420, metrics.densityDpi.toLong())
        Assert.assertEquals(1176, metrics.widthPixels.toLong())
        Assert.assertEquals(2546, metrics.heightPixels.toLong())
        Assert.assertEquals(
            420,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(411))!!.densityDpi.toLong()
        )
        Assert.assertEquals(
            1176,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(411))!!.widthPx.toLong()
        )
        Assert.assertEquals(
            2546,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(411))!!.heightPx.toLong()
        )
    }

    @Test
    fun unknownDensityDoesNotPublishMdpiVirtualDisplayState() {
        val config = Configuration()
        config.densityDpi = 0
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 360)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(0, config.densityDpi.toLong())
        Assert.assertEquals(480, metrics.densityDpi.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(2208, metrics.heightPixels.toLong())
        Assert.assertEquals(
            null,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(360))
        )
    }

    @Test
    fun missingMetricsPixelsFailClosedAndDoNotPublishVirtualDisplayState() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 0
        metrics.heightPixels = 0
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 500)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(360, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, config.densityDpi.toLong())
        Assert.assertEquals(
            null,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(500))
        )
    }

    @Test
    fun untrustedMetricsPixelsFailClosedInsteadOfReusingStaleState() {
        installRoute("bin.mt.plus.canary", DpisConfigStore(FakePrefs().also {
            putCompatViewport(it, "bin.mt.plus.canary", 500)
        }))
        publishState(
            "bin.mt.plus.canary",
            ViewportTargetSpec.absoluteDp(360),
            VirtualDisplayOverride.Result(360, 736, 360, 480, 1080, 2208),
        )
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 0
        metrics.heightPixels = 0
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 500)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(360, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, config.densityDpi.toLong())
        Assert.assertEquals(480, metrics.densityDpi.toLong())
        Assert.assertEquals(0, metrics.widthPixels.toLong())
        Assert.assertEquals(0, metrics.heightPixels.toLong())
        Assert.assertEquals(
            480,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(360))!!.densityDpi.toLong()
        )
    }

    @Test
    fun replacingViewportTo500dpKeepsPhysicalPixels() {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        val prefs = FakePrefs()
        putCompatViewport(prefs, "bin.mt.plus.canary", 500)
        val store = DpisConfigStore(prefs)

        applyDensityOverride("bin.mt.plus.canary", config, metrics, store)

        Assert.assertEquals(500, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(2208, metrics.heightPixels.toLong())
        Assert.assertEquals(
            1080,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(500))!!.widthPx.toLong()
        )
        Assert.assertEquals(
            2208,
            stateFor("bin.mt.plus.canary", ViewportTargetSpec.absoluteDp(500))!!.heightPx.toLong()
        )
        Assert.assertEquals(500, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, config.densityDpi.toLong())
        Assert.assertEquals(346, metrics.densityDpi.toLong())
    }

    @Test
    fun absoluteViewportKeepsSourceConfigurationDensityAndTargetsMetrics() {
        val packageName = "com.example.viewport"
        val targetSpec = ViewportTargetSpec.absoluteDp(500)
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            360,
            736,
            360,
            480,
            1080,
            2208
        )
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, targetSpec)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        installRoute(packageName, store)
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            source,
            ViewportOverride.Result(500, 1022, 500, 346),
            null,
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            currentRouteGeneration(packageName),
        )
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(500, config.screenWidthDp.toLong())
        Assert.assertEquals(1022, config.screenHeightDp.toLong())
        Assert.assertEquals(500, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, config.densityDpi.toLong())
        Assert.assertEquals(346, metrics.densityDpi.toLong())
    }

    @Test
    fun stalePortraitRecordDoesNotRewriteLandscapeConfigurationAsPortrait() {
        val packageName = "com.example.viewport"
        val targetSpec = ViewportTargetSpec.relativeScale(200000)
        val portraitSource = ViewportSourceSnapshot.systemDisplayInfo(
            462, 1001, 462, 374, 1080, 2340
        )
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, targetSpec)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        installRoute(packageName, store)
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            portraitSource,
            ViewportOverride.Result(924, 2002, 924, 187),
            VirtualDisplayOverride.Result(924, 2002, 924, 187, 1080, 2340),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(packageName),
        )
        val landscape = Configuration()
        landscape.screenWidthDp = 1001
        landscape.screenHeightDp = 462
        landscape.smallestScreenWidthDp = 462
        landscape.densityDpi = 374
        landscape.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 2340
        metrics.heightPixels = 1080
        metrics.densityDpi = 374

        applyDensityOverride(packageName, landscape, metrics, store)

        Assert.assertEquals(2002, landscape.screenWidthDp.toLong())
        Assert.assertEquals(924, landscape.screenHeightDp.toLong())
        Assert.assertEquals(924, landscape.smallestScreenWidthDp.toLong())
        Assert.assertEquals(374, landscape.densityDpi.toLong())
        Assert.assertEquals(187, metrics.densityDpi.toLong())
    }

    @Test
    fun chromeResourcesImplConfigurationAppliesCompatViewport() {
        val packageName = WebApkRuntimeOwnerBridge.CHROME_PACKAGE
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(200000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        val config = Configuration()
        config.screenWidthDp = 1001
        config.screenHeightDp = 462
        config.smallestScreenWidthDp = 462
        config.densityDpi = 374
        config.fontScale = 1.15f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 2340
        metrics.heightPixels = 1080
        metrics.densityDpi = 374
        metrics.density = 2.3375f
        metrics.writeScaledDensity(2.688125f)

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(2002, config.screenWidthDp.toLong())
        Assert.assertEquals(924, config.screenHeightDp.toLong())
        Assert.assertEquals(924, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(374, config.densityDpi.toLong())
        Assert.assertEquals(187, metrics.densityDpi.toLong())
    }

    @Test
    fun absoluteViewportUsesPhysicalPixelsWhenSourceDensityDrifted() {
        val packageName = "com.example.viewport"
        val config = Configuration()
        config.densityDpi = 432
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 432
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.absoluteDp(500))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(500, config.screenWidthDp.toLong())
        Assert.assertEquals(1022, config.screenHeightDp.toLong())
        Assert.assertEquals(500, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(432, config.densityDpi.toLong())
        Assert.assertEquals(346, metrics.densityDpi.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(2208, metrics.heightPixels.toLong())
        Assert.assertEquals(346, DensityOverride.processBitmapDensityDpi().toLong())
    }

    @Test
    fun compatWidthKeepsCallbackPixelsAndAdoptsLayoutDensityForBitmaps() {
        val packageName = "com.example.viewport"
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        // Keep the input Configuration and callback metrics on the same display rectangle.
        config.screenHeightDp = 792
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2376
        metrics.densityDpi = 480
        metrics.density = 3.0f
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.absoluteDp(320))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(320, config.screenWidthDp.toLong())
        Assert.assertEquals(480, config.densityDpi.toLong())
        Assert.assertEquals(540, metrics.densityDpi.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(2376, metrics.heightPixels.toLong())
        Assert.assertEquals(540, DensityOverride.processBitmapDensityDpi().toLong())
    }

    @Test
    fun absoluteViewportUsesPhysicalPixelsWhenConfigAndMetricsDensityDisagree() {
        val packageName = "com.example.viewport"
        val config = Configuration()
        config.densityDpi = 432
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.absoluteDp(500))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(500, config.screenWidthDp.toLong())
        Assert.assertEquals(1022, config.screenHeightDp.toLong())
        Assert.assertEquals(500, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(432, config.densityDpi.toLong())
        Assert.assertEquals(346, metrics.densityDpi.toLong())
    }

    @Test
    fun relativeScaleDoesNotTreatResourcesConfigurationAsANewBaseline() {
        val packageName = "com.example.viewport"
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)

        val firstConfig = Configuration()
        firstConfig.screenWidthDp = 360
        firstConfig.screenHeightDp = 792
        firstConfig.smallestScreenWidthDp = 360
        firstConfig.densityDpi = 480
        firstConfig.fontScale = 1.0f
        val firstMetrics = DisplayMetrics()
        firstMetrics.widthPixels = 1080
        firstMetrics.heightPixels = 2376
        firstMetrics.densityDpi = 480

        applyDensityOverride(packageName, firstConfig, firstMetrics, store)

        Assert.assertEquals(432, firstConfig.smallestScreenWidthDp.toLong())

        val secondConfig = Configuration()
        secondConfig.screenWidthDp = 432
        secondConfig.screenHeightDp = 950
        secondConfig.smallestScreenWidthDp = 432
        secondConfig.densityDpi = 400
        secondConfig.fontScale = 1.0f
        val secondMetrics = DisplayMetrics()
        secondMetrics.widthPixels = 1080
        secondMetrics.heightPixels = 2376
        secondMetrics.densityDpi = 400

        applyDensityOverride(packageName, secondConfig, secondMetrics, store)

        Assert.assertEquals(432, secondConfig.screenWidthDp.toLong())
        Assert.assertEquals(432, secondConfig.smallestScreenWidthDp.toLong())
        Assert.assertEquals(400, secondConfig.densityDpi.toLong())
    }

    @Test
    fun relativeScaleDoesNotCompoundWhenConfigurationAlreadyMatchesTarget() {
        val packageName = "com.example.viewport"
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)

        val firstConfig = Configuration()
        firstConfig.densityDpi = 480
        firstConfig.screenWidthDp = 360
        firstConfig.screenHeightDp = 792
        firstConfig.smallestScreenWidthDp = 360
        firstConfig.fontScale = 1.0f
        val firstMetrics = DisplayMetrics()
        firstMetrics.widthPixels = 1080
        firstMetrics.heightPixels = 2376
        firstMetrics.densityDpi = 480

        applyDensityOverride(
            packageName, firstConfig, firstMetrics, store
        )

        // The 1080x2208 callback is an inset/content rectangle, so its first
        // projection is derived from the observed content pixels. The second
        // callback must still remain at its already-resolved target instead of
        // compounding the relative scale.
        Assert.assertEquals(432, firstConfig.smallestScreenWidthDp.toLong())

        val secondConfig = Configuration()
        secondConfig.densityDpi = 480
        secondConfig.screenWidthDp = 432
        secondConfig.screenHeightDp = 950
        secondConfig.smallestScreenWidthDp = 432
        secondConfig.fontScale = 1.0f
        val secondMetrics = firstMetrics

        applyDensityOverride(
            packageName, secondConfig, secondMetrics, store
        )

        Assert.assertEquals(432, secondConfig.screenWidthDp.toLong())
        Assert.assertEquals(950, secondConfig.screenHeightDp.toLong())
        Assert.assertEquals(432, secondConfig.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, secondConfig.densityDpi.toLong())
        Assert.assertEquals(400, secondMetrics.densityDpi.toLong())
        Assert.assertEquals(1080, secondMetrics.widthPixels.toLong())
        Assert.assertEquals(2376, secondMetrics.heightPixels.toLong())
    }

    @Test
    fun systemOwnedFullscreenUpdateFallsBackUntilSystemResultIsPublished() {
        val packageName = "com.example.viewport.first-pass"
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)

        val firstConfig = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val firstMetrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
        }

        applyDensityOverride(packageName, firstConfig, firstMetrics, store)

        Assert.assertEquals(432, firstConfig.screenWidthDp.toLong())
        Assert.assertEquals(950, firstConfig.screenHeightDp.toLong())
        Assert.assertEquals(432, firstConfig.smallestScreenWidthDp.toLong())
        Assert.assertEquals(400, firstConfig.densityDpi.toLong())
        Assert.assertEquals(400, firstMetrics.densityDpi.toLong())
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            ViewportTargetSpec.relativeScale(120000).fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        Assert.assertTrue(marker.hit)

        val secondConfig = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val secondMetrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2376
            densityDpi = 480
        }

        applyDensityOverride(packageName, secondConfig, secondMetrics, store)

        Assert.assertEquals(432, secondConfig.screenWidthDp.toLong())
        Assert.assertEquals(950, secondConfig.screenHeightDp.toLong())
        Assert.assertEquals(400, secondConfig.densityDpi.toLong())
        Assert.assertEquals(1080, secondMetrics.widthPixels.toLong())
        Assert.assertEquals(2376, secondMetrics.heightPixels.toLong())
    }

    @Test
    fun matchingViewportConfigurationPublishesStableMetricsWithoutRewriting() {
        val packageName = "com.example.viewport"
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.absoluteDp(540))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        val config = Configuration()
        config.densityDpi = 320
        config.screenWidthDp = 540
        config.screenHeightDp = 960
        config.smallestScreenWidthDp = 540
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        metrics.densityDpi = 320

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(540, config.screenWidthDp.toLong())
        Assert.assertEquals(960, config.screenHeightDp.toLong())
        Assert.assertEquals(540, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(320, config.densityDpi.toLong())
        Assert.assertEquals(
            320,
            stateFor(packageName, ViewportTargetSpec.absoluteDp(540))!!.densityDpi.toLong()
        )
        Assert.assertEquals(
            1080,
            stateFor(packageName, ViewportTargetSpec.absoluteDp(540))!!.widthPx.toLong()
        )
        Assert.assertEquals(
            1920,
            stateFor(packageName, ViewportTargetSpec.absoluteDp(540))!!.heightPx.toLong()
        )
    }

    @Test
    fun relativeScaleBorrowOnlyResourcesImplDoesNotReplaceDisplayRecord() {
        val packageName = "com.example.viewport"
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        val displaySource = Configuration()
        displaySource.densityDpi = 480
        displaySource.screenWidthDp = 360
        displaySource.screenHeightDp = 792
        displaySource.smallestScreenWidthDp = 360
        displaySource.fontScale = 1.0f
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, targetSpec)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        installRoute(packageName, store)
        val displayResult =
            ViewportOverride.Result(540, 1188, 540, 320)
        val displayVirtualResult =
            VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2376)
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            requireNotNull(
                ViewportSourceSnapshot.fromConfiguration(
                    ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER,
                    displaySource,
                    null,
                )
            ),
            displayResult,
            displayVirtualResult,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(packageName),
        )
        val windowConfig = Configuration()
        windowConfig.densityDpi = 480
        windowConfig.screenWidthDp = 360
        windowConfig.screenHeightDp = 640
        windowConfig.smallestScreenWidthDp = 360
        windowConfig.fontScale = 1.0f
        val windowMetrics = DisplayMetrics()
        windowMetrics.widthPixels = 1080
        windowMetrics.heightPixels = 1920
        windowMetrics.densityDpi = 480

        applyDensityOverrideForTest(
            packageName, windowConfig, windowMetrics, store, true
        )

        Assert.assertEquals(360, windowConfig.screenWidthDp.toLong())
        Assert.assertEquals(640, windowConfig.screenHeightDp.toLong())
        Assert.assertEquals(360, windowConfig.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, windowConfig.densityDpi.toLong())
        Assert.assertEquals(320, windowMetrics.densityDpi.toLong())
        Assert.assertEquals(1080, windowMetrics.widthPixels.toLong())
        Assert.assertEquals(1920, windowMetrics.heightPixels.toLong())
        Assert.assertEquals(
            540,
            stateFor(packageName, ViewportTargetSpec.relativeScale(150000))!!.widthDp.toLong()
        )
        Assert.assertEquals(
            1188,
            stateFor(packageName, ViewportTargetSpec.relativeScale(150000))!!.heightDp.toLong()
        )
        Assert.assertEquals(
            1080,
            stateFor(packageName, ViewportTargetSpec.relativeScale(150000))!!.widthPx.toLong()
        )
        Assert.assertEquals(
            2376,
            stateFor(packageName, ViewportTargetSpec.relativeScale(150000))!!.heightPx.toLong()
        )
    }

    @Test
    fun relativeScaleWindowResourcesImplKeepsWindowDpAndAppliesTargetDensity() {
        val packageName = "com.example.viewport"
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(150000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        val windowConfig = Configuration()
        windowConfig.densityDpi = 480
        windowConfig.screenWidthDp = 360
        windowConfig.screenHeightDp = 640
        windowConfig.smallestScreenWidthDp = 360
        windowConfig.fontScale = 1.0f
        val windowMetrics = DisplayMetrics()
        windowMetrics.widthPixels = 1080
        windowMetrics.heightPixels = 1920
        windowMetrics.densityDpi = 480
        windowMetrics.density = 3.0f
        windowMetrics.writeScaledDensity(3.0f)

        applyDensityOverrideForTest(
            packageName, windowConfig, windowMetrics, store, true
        )

        Assert.assertEquals(360, windowConfig.screenWidthDp.toLong())
        Assert.assertEquals(640, windowConfig.screenHeightDp.toLong())
        Assert.assertEquals(360, windowConfig.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, windowConfig.densityDpi.toLong())
        Assert.assertEquals(320, windowMetrics.densityDpi.toLong())
        Assert.assertEquals(DensityOverride.densityFromDpi(320), windowMetrics.density, 0.0001f)
        Assert.assertEquals(
            DensityOverride.scaledDensityFrom(320, 1.0f),
            windowMetrics.readScaledDensity(), 0.0001f
        )
        Assert.assertEquals(1080, windowMetrics.widthPixels.toLong())
        Assert.assertEquals(1920, windowMetrics.heightPixels.toLong())
        Assert.assertEquals(null, stateFor(packageName, ViewportTargetSpec.relativeScale(150000)))

        applyDensityOverrideForTest(
            packageName, windowConfig, windowMetrics, store, true
        )

        Assert.assertEquals(480, windowConfig.densityDpi.toLong())
        Assert.assertEquals(320, windowMetrics.densityDpi.toLong())
    }

    @Test
    fun wideSplitBoundsKeepResourcesImplMetricsWithinObservedWindow() {
        val packageName = "com.example.viewport.split"
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        installRoute(packageName, store)
        publishState(
            packageName,
            ViewportTargetSpec.relativeScale(120000),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
        )
        WindowBoundsState.record(packageName, 278, 144, 2196, 1223)
        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 639
            screenHeightDp = 360
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3.0f
            writeScaledDensity(3.0f)
            widthPixels = 1918
            heightPixels = 1079
        }

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(1918, metrics.widthPixels.toLong())
        Assert.assertEquals(1079, metrics.heightPixels.toLong())
        Assert.assertEquals(400, metrics.densityDpi.toLong())
    }

    @Test
    fun splitBoundsDoNotTrustStaleVirtualDisplayDensity() {
        val packageName = "com.example.viewport.split.stale"
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        installRoute(packageName, store)
        publishState(
            packageName,
            ViewportTargetSpec.relativeScale(120000),
            VirtualDisplayOverride.Result(518, 1140, 518, 334, 1080, 2376),
        )
        WindowBoundsState.record(packageName, 0, 0, 1080, 1116)
        val config = Configuration().apply {
            densityDpi = 480
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            fontScale = 1.0f
        }
        val metrics = DisplayMetrics().apply {
            densityDpi = 480
            density = 3.0f
            writeScaledDensity(3.0f)
            widthPixels = 1080
            heightPixels = 2376
        }

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(400, metrics.densityDpi.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(2376, metrics.heightPixels.toLong())
    }

    @Test
    fun windowCallbackKeepsItsOwnHeightWhenDisplayMarkerIsComplete() {
        val packageName = "com.example.viewport.window-marker"
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, targetSpec)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        installRoute(packageName, store)
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(432, 950, 432, 400),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(packageName),
        )
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                targetSpec,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)
        val tallWindow = windowConfiguration(640)
        val tallMetrics = windowMetrics(1080, 1920)

        applyDensityOverride(packageName, tallWindow, tallMetrics, store)

        Assert.assertEquals(432, tallWindow.screenWidthDp.toLong())
        Assert.assertEquals(768, tallWindow.screenHeightDp.toLong())
        Assert.assertEquals(432, tallWindow.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, tallWindow.densityDpi.toLong())
        Assert.assertEquals(400, tallMetrics.densityDpi.toLong())
        Assert.assertEquals(1080, tallMetrics.widthPixels.toLong())
        Assert.assertEquals(1920, tallMetrics.heightPixels.toLong())

        val shortWindow = windowConfiguration(480)
        val shortMetrics = windowMetrics(1079, 1439)
        WindowBoundsState.record(packageName, 0, 0, 1079, 1439)

        applyDensityOverride(packageName, shortWindow, shortMetrics, store)

        Assert.assertEquals(432, shortWindow.screenWidthDp.toLong())
        Assert.assertEquals(576, shortWindow.screenHeightDp.toLong())
        Assert.assertEquals(480, shortWindow.densityDpi.toLong())
        Assert.assertEquals(400, shortMetrics.densityDpi.toLong())
        Assert.assertEquals(1079, shortMetrics.widthPixels.toLong())
        Assert.assertEquals(1439, shortMetrics.heightPixels.toLong())
        Assert.assertEquals(
            2376,
            stateFor(packageName, ViewportTargetSpec.relativeScale(120000))!!.heightPx.toLong()
        )
    }

    @Test
    fun landscapeWindowDoesNotReplaceThePortraitDisplay() {
        val packageName = "com.example.viewport.landscape-window"
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, targetSpec)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        installRoute(packageName, store)
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(432, 950, 432, 400),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(packageName),
        )
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                targetSpec,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        val landscape = Configuration()
        landscape.densityDpi = 480
        landscape.screenWidthDp = 640
        landscape.screenHeightDp = 360
        landscape.smallestScreenWidthDp = 360
        landscape.fontScale = 1.0f
        val metrics = windowMetrics(1921, 1081)

        applyDensityOverride(packageName, landscape, metrics, store)

        Assert.assertEquals(768, landscape.screenWidthDp.toLong())
        Assert.assertEquals(432, landscape.screenHeightDp.toLong())
        Assert.assertEquals(432, landscape.smallestScreenWidthDp.toLong())
        Assert.assertEquals(480, landscape.densityDpi.toLong())
        Assert.assertEquals(400, metrics.densityDpi.toLong())
        Assert.assertEquals(1921, metrics.widthPixels.toLong())
        Assert.assertEquals(1081, metrics.heightPixels.toLong())
        Assert.assertEquals(
            1080,
            stateFor(packageName, ViewportTargetSpec.relativeScale(120000))!!.widthPx.toLong()
        )
        Assert.assertEquals(
            2376,
            stateFor(packageName, ViewportTargetSpec.relativeScale(120000))!!.heightPx.toLong()
        )
    }

    @Test
    fun displayPixelsStayOnTheDisplayScaleWhileAWindowIsActive() {
        val packageName = "com.example.viewport.display-during-window"
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, targetSpec)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)
        installRoute(packageName, store)
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(432, 950, 432, 400),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(packageName),
        )
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                targetSpec,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        WindowBoundsState.record(packageName, 0, 0, 1080, 1441)
        val config = windowConfiguration(792)
        val metrics = windowMetrics(1080, 2376)

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(432, config.screenWidthDp.toLong())
        Assert.assertEquals(950, config.screenHeightDp.toLong())
        Assert.assertEquals(432, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(400, config.densityDpi.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(2376, metrics.heightPixels.toLong())
        Assert.assertEquals(400, metrics.densityDpi.toLong())
    }

    private fun windowConfiguration(heightDp: Int): Configuration {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = heightDp
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        return config
    }

    private fun windowMetrics(widthPx: Int, heightPx: Int): DisplayMetrics {
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = widthPx
        metrics.heightPixels = heightPx
        return metrics
    }

    @Test
    fun webApkBorrowTargetPublishesResourcesImplDisplayState() {
        val spec = ViewportTargetSpec.relativeScale(150000)
        val record = ViewportRuntimeRecord(
            "org.chromium.webapk.ac19cf34f94565db5_v2",
            spec,
            "source",
            540,
            ViewportOverride.Result(540, 1188, 540, 320),
            VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2376),
            "result",
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            1L,
            ViewportSourceSnapshot.SCOPE_DISPLAY,
            0L,
        )
        val resolution =
            ViewportTargetResolution.fromAppProcessBorrowRecord(record)

        Assert.assertTrue(
            shouldPublishResourcesImplResultForTest(
                "org.chromium.webapk.ac19cf34f94565db5_v2", resolution, true
            )
        )
        Assert.assertFalse(
            shouldPublishResourcesImplResultForTest(
                "com.example.viewport", resolution, true
            )
        )
    }

    @Test
    fun systemOwnedFullscreenConfigurationFallsBackUntilSystemResultExists() {
        val packageName = "com.example.viewport"
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)
        val config = Configuration()
        config.screenWidthDp = 360
        config.screenHeightDp = 792
        config.smallestScreenWidthDp = 360
        config.densityDpi = 480
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2376
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(432, config.screenWidthDp.toLong())
        Assert.assertEquals(950, config.screenHeightDp.toLong())
        Assert.assertEquals(432, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(400, config.densityDpi.toLong())
        Assert.assertEquals(400, metrics.densityDpi.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(2376, metrics.heightPixels.toLong())
    }

    @Test
    fun systemOwnedWindowConfigurationKeepsItsOwnHeight() {
        val packageName = "com.example.viewport"
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)
        installRoute(packageName, store)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                ViewportTargetSpec.relativeScale(120000),
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)
        val config = Configuration()
        config.screenWidthDp = 360
        config.screenHeightDp = 640
        config.smallestScreenWidthDp = 360
        config.densityDpi = 480
        config.fontScale = 1.0f
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 1920
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)

        applyDensityOverride(packageName, config, metrics, store)

        Assert.assertEquals(432, config.screenWidthDp.toLong())
        Assert.assertEquals(768, config.screenHeightDp.toLong())
        Assert.assertEquals(432, config.smallestScreenWidthDp.toLong())
        Assert.assertEquals(400, config.densityDpi.toLong())
        Assert.assertEquals(1080, metrics.widthPixels.toLong())
        Assert.assertEquals(1920, metrics.heightPixels.toLong())
    }

    private fun applyDensityOverride(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
    ) {
        installRouteIfMissing(packageName, store)
        val identity = resourceIdentityFixture.bind(packageName, config, metrics)
        applyDensityOverrideWithIdentity(
            packageName,
            config,
            metrics,
            store,
            resourceScope = identity,
        )
    }

    /**
     * Freezes the process route for the package under test.
     *
     * Production installs one route per package before the first Resources callback, and
     * every generation-bound lookup (identity baseline, published display record,
     * settled target) is keyed by it. A test that skips the install observes rejected
     * callbacks, not the projection it asserts on.
     */
    private fun installRouteIfMissing(packageName: String?, store: DpisConfigStore?) {
        if (packageName == null || store == null) return
        if (ProcessRuntimeSnapshotRegistry.forPackage(packageName) != null) return
        installRoute(packageName, store)
    }

    private fun applyDensityOverrideForTest(
        packageName: String?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        store: DpisConfigStore?,
        windowScoped: Boolean,
        viewportHandlingEnabled: Boolean = true,
    ) {
        installRouteIfMissing(packageName, store)
        val identity = resourceIdentityFixture.bind(
            packageName,
            config,
            metrics,
        )
        applyDensityOverrideForTestWithIdentity(
            packageName,
            config,
            metrics,
            store,
            windowScoped,
            viewportHandlingEnabled,
            identity,
        )
    }

    private class MetricsImplementation(@JvmField val mMetrics: DisplayMetrics)

    companion object {
        private const val TARGET_WIDTH_DP = 360

        private fun putCompatViewport(prefs: FakePrefs, packageName: String?, widthDp: Int) {
            prefs.edit()
                .putInt("viewport." + packageName + ".width_dp", widthDp)
                .putString("viewport." + packageName + ".mode", ViewportApplyMode.COMPAT)
                .commit()
        }
    }
}
