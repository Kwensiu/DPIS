package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelativeViewportOwnershipTest {
    private var routeGeneration = 0L

    @Test
    fun autoRelativeTargetRemainsAppOwnedUntilSystemResultIsPublished() {
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec("com.example.target", ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode("com.example.target", ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)

        assertFalse(RelativeViewportOwnership.systemServerRouteEnabled(store, "com.example.target"))
    }

    @Test
    fun compatRelativeTargetRemainsAppOwned() {
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec("com.example.target", ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode("com.example.target", ViewportApplyMode.COMPAT)
        store.setSystemServerHooksEnabled(true)

        assertFalse(RelativeViewportOwnership.systemServerRouteEnabled(store, "com.example.target"))
    }

    @Test
    fun frozenCompatRouteDoesNotConsumeSystemMarkerAfterStoreChanges() {
        val packageName = "com.example.target.frozen-compat"
        val target = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, target)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        store.setSystemServerHooksEnabled(true)
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            target,
            ViewportApplyMode.COMPAT,
            null,
            null,
            true,
            true,
        )
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )

        val context = RelativeViewportOwnership.resolveContext(store, packageName)

        assertFalse(context.systemServerOwned)
        assertNull(context.record)
    }

    @Test
    fun disabledSystemHooksKeepRelativeTargetAppOwned() {
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec("com.example.target", ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode("com.example.target", ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(false)

        assertFalse(RelativeViewportOwnership.systemServerRouteEnabled(store, "com.example.target"))
    }

    @Test
    fun activeWindowKeepsItsOwnConfigurationInTheAppProcess() {
        val packageName = "com.example.target"
        val store = systemOwnedStore(packageName)
        val target = ViewportTargetSpec.relativeScale(120000)
        publishDisplay(
            packageName,
            target,
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
        )
        WindowBoundsState.record(packageName, 0, 0, 1080, 1920)

        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(360, 640),
            ),
        )
        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(360, 792),
            ),
        )
    }

    @Test
    fun fullscreenConfigurationStaysInTheAppUntilSystemServerPublishes() {
        val packageName = "com.example.target"
        val store = systemOwnedStore(packageName)
        val target = ViewportTargetSpec.relativeScale(120000)

        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(360, 792),
            ),
        )

        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )

        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(360, 792),
            ),
        )
        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(432, 950, 400),
            ),
        )
    }

    @Test
    fun sourceWidthStaysInTheAppAfterSystemServerPublishes() {
        val packageName = "com.example.target.system"
        val store = systemOwnedStore(packageName)
        val target = ViewportTargetSpec.relativeScale(120000)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                400,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )

        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(360, 792),
            ),
        )
        assertTrue(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(432, 950, 400),
            ),
        )
    }

    @Test
    fun configurationWithDifferentPhysicalPixelsStaysAppOwnedWithoutWindowMetrics() {
        val packageName = "com.example.target.float-window"
        val store = systemOwnedStore(packageName)
        publishSystemServerResult(packageName)
        VirtualDisplayState.publish(
            packageName,
            store.getTargetViewportSpec(packageName),
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(540, 1188, 540, 320),
            VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            routeGeneration,
        )
        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(360, 640),
            ),
        )
    }

    @Test
    fun physicalWidthStaysInTheAppBeforeWindowMetricsArrives() {
        val packageName = "com.example.target.marker-baseline"
        val store = systemOwnedStore(packageName)
        publishSystemServerResult(packageName)

        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(379, 834, 456),
            ),
        )
    }

    @Test
    fun publishedDimensionsKeepThePublishedDensityWithoutAnotherScale() {
        val packageName = "com.example.target.retain-display"
        val store = systemOwnedStore(packageName)
        publishSystemServerResult(packageName)
        val config = configuration(540, 1188, 456)

        assertTrue(RelativeViewportOwnership.retainPublishedDisplay(store, packageName, config))
        assertEquals(540, config.screenWidthDp)
        assertEquals(1188, config.screenHeightDp)
        assertEquals(320, config.densityDpi)
        val current = VirtualDisplayState.getForTarget(
            packageName,
            store.getTargetViewportSpec(packageName),
            null,
            routeGeneration,
        )
        assertEquals(320, current!!.densityDpi)
        assertEquals(1080, current.widthPx)
        assertEquals(2376, current.heightPx)
        assertTrue(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(store, packageName, null, config),
        )
    }

    @Test
    fun sourceWidthDoesNotReceiveThePublishedDisplay() {
        val packageName = "com.example.target.retain-source"
        val store = systemOwnedStore(packageName)
        publishSystemServerResult(packageName)
        val config = configuration(360, 792, 480)

        assertFalse(RelativeViewportOwnership.retainPublishedDisplay(store, packageName, config))
        assertEquals(480, config.densityDpi)
        assertEquals(
            null,
            VirtualDisplayState.getForTarget(
                packageName,
                store.getTargetViewportSpec(packageName),
                null,
                routeGeneration,
            ),
        )
    }

    @Test
    fun publishedResultDimensionsStaySystemOwnedDuringDensityTransition() {
        val packageName = "com.example.target.marker-transition"
        val store = systemOwnedStore(packageName)
        publishSystemServerResult(packageName)

        assertTrue(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(540, 1188, 456),
            ),
        )
    }

    @Test
    fun sourceWidthStaysInTheAppWhenTheWindowRecordIsStale() {
        val packageName = "com.example.target.display"
        val store = systemOwnedStore(packageName)
        val target = ViewportTargetSpec.relativeScale(120000)
        publishDisplay(
            packageName,
            target,
            VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2208),
        )
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                540,
                ViewportSourceSnapshot.systemDisplayInfo(379, 834, 379, 456, 1080, 2376),
                ViewportOverride.Result(540, 1188, 540, 320),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        WindowBoundsState.record(packageName, 0, 0, 1080, 2376)
        WindowBoundsState.record(packageName, 0, 0, 1080, 2208)

        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(379, 834, 456),
            ),
        )
    }

    @Test
    fun publishedWidthWithPhysicalDensityKeepsThePublishedDensity() {
        val packageName = "com.example.target.metrics-transition"
        val store = systemOwnedStore(packageName)
        publishSystemServerResult(packageName)

        assertEquals(
            320,
            RelativeViewportOwnership.publishedMetricsDensityDpi(
                store,
                packageName,
                configuration(540, 1188, 456),
                456,
            ),
        )
        assertEquals(
            456,
            RelativeViewportOwnership.publishedMetricsDensityDpi(
                store,
                packageName,
                configuration(379, 834, 456),
                456,
            ),
        )
    }

    @Test
    fun displayMetricsAlreadyAtSystemServerDensityAreNotRewritten() {
        val packageName = "com.example.target.metrics"
        val store = systemOwnedStore(packageName)
        val target = ViewportTargetSpec.relativeScale(120000)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                540,
                ViewportSourceSnapshot.systemDisplayInfo(379, 834, 379, 456, 1080, 2376),
                ViewportOverride.Result(540, 1188, 540, 320),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )

        assertTrue(
            RelativeViewportOwnership.metricsCarryRelativeResult(
                store,
                packageName,
                320,
                1080,
                2376,
            ),
        )
        assertFalse(
            RelativeViewportOwnership.metricsCarryRelativeResult(
                store,
                packageName,
                213,
                1080,
                2376,
            ),
        )
    }

    @Test
    fun pendingSystemResultIsReportedOnlyUntilConfigurationMatchesPublishedDimensions() {
        val packageName = "com.example.target.pending"
        val store = systemOwnedStore(packageName)
        publishSystemServerResult(packageName)
        val context = RelativeViewportOwnership.resolveContext(store, packageName)

        assertFalse(RelativeViewportOwnership.hasPendingSystemServerDisplayResult(context, null))
        assertTrue(
            RelativeViewportOwnership.hasPendingSystemServerDisplayResult(
                context,
                configuration(379, 834, 456),
            ),
        )
        assertFalse(
            RelativeViewportOwnership.hasPendingSystemServerDisplayResult(
                context,
                configuration(540, 1188, 320),
            ),
        )
    }

    @Test
    fun compatModeDoesNotTreatSystemMetricsAsOwned() {
        val packageName = "com.example.target.metrics-compat"
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        store.setSystemServerHooksEnabled(true)
        installRoute(packageName, store, ViewportApplyMode.COMPAT)
        val target = ViewportTargetSpec.relativeScale(120000)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                540,
                ViewportSourceSnapshot.systemDisplayInfo(379, 834, 379, 456, 1080, 2376),
                ViewportOverride.Result(540, 1188, 540, 320),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )

        assertFalse(
            RelativeViewportOwnership.metricsCarryRelativeResult(
                store,
                packageName,
                320,
                1080,
                2376,
            ),
        )
    }

    @Test
    fun sameDensityOnAShorterWindowRemainsAppOwned() {
        val packageName = "com.example.target.metrics-window"
        val store = systemOwnedStore(packageName)
        publishSystemServerResult(packageName)

        assertFalse(
            RelativeViewportOwnership.metricsCarryRelativeResult(
                store,
                packageName,
                320,
                1080,
                2208,
            ),
        )
    }

    @Test
    fun displayResultCopiedOntoAShorterWindowStaysInTheAppProcess() {
        val packageName = "com.example.target"
        val store = systemOwnedStore(packageName)
        val target = ViewportTargetSpec.relativeScale(120000)
        publishDisplay(
            packageName,
            target,
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
        )
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        WindowBoundsState.record(packageName, 759, 144, 1839, 2064)

        assertFalse(
            RelativeViewportOwnership.configurationAlreadyCarriesTarget(
                store,
                packageName,
                null,
                configuration(432, 950, 400),
            ),
        )
    }

    @After
    fun tearDown() {
        routeGeneration = 0L
        VirtualDisplayState.resetForHotReload()
        WindowBoundsState.clearForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    /**
     * Freezes the route generation the ownership predicates key their lookups by.
     *
     * `RelativeViewportOwnership.relativeResult`, `retainPublishedDisplay` and
     * `publishedMetricsDensityDpi` resolve the generation from the installed snapshot, so
     * records published under a different generation are invisible to them.
     */
    private fun installRoute(
        packageName: String,
        store: DpisConfigStore,
        requestedViewportMode: String = ViewportApplyMode.AUTO,
    ) {
        routeGeneration = requireNotNull(
            ProcessRuntimeSnapshotRegistry.installLegacy(
                packageName,
                store.getTargetViewportSpec(packageName),
                requestedViewportMode,
                store.getTargetFontScalePercent(packageName),
                store.getTargetFontApplyMode(packageName),
                viewportEnabled = true,
                systemHooksEnabled = store.isSystemServerHooksEnabled(),
            ),
        ).generation
    }

    private fun publishDisplay(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        result: VirtualDisplayOverride.Result,
    ) {
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            result.widthDp,
            result.heightDp,
            result.smallestWidthDp,
            result.densityDpi,
            result.widthPx,
            result.heightPx,
        )
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            source,
            ViewportOverride.Result(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
            ),
            result,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            routeGeneration,
        )
    }

    private fun publishSystemServerResult(packageName: String) {
        val target = ViewportTargetSpec.relativeScale(120000)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                target,
                540,
                ViewportSourceSnapshot.systemDisplayInfo(379, 834, 379, 456, 1080, 2376),
                ViewportOverride.Result(540, 1188, 540, 320),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
    }

    /**
     * A package configured for the AUTO system route, with that route already frozen.
     *
     * Every predicate under test resolves the generation and target spec from the process
     * snapshot. A store alone leaves them with no route, so they answer "not owned" and
     * the installed marker result is never compared.
     */
    private fun systemOwnedStore(packageName: String): DpisConfigStore {
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)
        installRoute(packageName, store)
        return store
    }

    private fun configuration(widthDp: Int, heightDp: Int, densityDpi: Int = 480): Configuration {
        val config = Configuration()
        config.screenWidthDp = widthDp
        config.screenHeightDp = heightDp
        config.smallestScreenWidthDp = minOf(widthDp, heightDp)
        config.densityDpi = densityDpi
        config.fontScale = 1.0f
        return config
    }
}
