package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.runtime.resources.manager.ResourcesManagerConfiguration
import io.github.kwensiu.dpis.runtime.resources.manager.ResourcesManagerHooker
import io.github.kwensiu.dpis.viewport.state.ConfigurationProjectionProvenance
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ResourcesManagerRelativeOwnershipTest {
    /**
     * Installs the frozen route a real process would have before its first Resources callback.
     *
     * WHY. Projection, publication and lookup are generation bound; a test that skips the
     * install observes rejected callbacks instead of the behavior it asserts on.
     */
    private fun installRoute(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        requestedMode: String,
        systemHooksEnabled: Boolean,
    ) {
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            targetSpec,
            requestedMode,
            null,
            null,
            viewportEnabled = true,
            systemHooksEnabled = systemHooksEnabled,
        )
    }

    private fun currentRouteGeneration(packageName: String): Long =
        requireNotNull(ProcessRuntimeSnapshotRegistry.forPackage(packageName)) {
            "install a process route for $packageName before publishing viewport state"
        }.generation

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
    fun createdCompatMetricsUseSettledTargetRegardlessOfResourceScope() {
        val packageName = "com.example.created.window"
        val generation = 7L
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            packageName,
            generation,
            ViewportOverride.Result(428, 760, 428, 404),
        )

        assertEquals(
            404,
            ResourcesManagerHooker.metricsDensityAfterCreation(
                packageName, 480, ViewportApplyMode.COMPAT, generation,
            ),
        )
        assertEquals(
            480,
            ResourcesManagerHooker.metricsDensityAfterCreation(
                packageName, 480, ViewportApplyMode.SYSTEM, generation,
            ),
        )
        AppProcessDensityProjection.resetForTest()
    }

    @Test
    fun compatManagerConfigUsesSettledTargetWithoutResourceIdentity() {
        val packageName = "com.example.compat.manager"
        val targetSpec = ViewportTargetSpec.relativeScale(110000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, targetSpec)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setSystemServerHooksEnabled(false)
        }
        installRoute(packageName, targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        val generation = currentRouteGeneration(packageName)
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            packageName,
            generation,
            ViewportOverride.Result(396, 810, 396, 436),
        )
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 736
            smallestScreenWidthDp = 360
            densityDpi = 480
            fontScale = 1.0f
        }

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            packageName,
            "ResourcesManagerCreate(getResources)",
            managerGeneration = generation,
        )

        assertEquals(396, config.screenWidthDp)
        assertEquals(810, config.screenHeightDp)
        assertEquals(396, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun systemRouteDoesNotAppWriteBeforeFrozenSystemResultExists() {
        val packageName = "com.example.target"
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
            fontScale = 1.0f
        }
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs).also {
            it.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(120000))
        }
        prefs.edit()
            .putString("viewport.$packageName.mode", ViewportApplyMode.AUTO)
            .putBoolean("system_server.hooks_enabled", true)
            .commit()

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            packageName,
            "ResourcesManager",
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(792, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            packageName,
            "ResourcesManager",
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(792, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
    }

    @Test
    fun compatProjectionObserverReportsOnlyAnActualConfigurationWrite() {
        val packageName = "com.example.compat.observer"
        val targetSpec = ViewportTargetSpec.relativeScale(110000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, targetSpec)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setSystemServerHooksEnabled(false)
        }
        installRoute(packageName, targetSpec, ViewportApplyMode.COMPAT, false)
        val generation = currentRouteGeneration(packageName)
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledTarget(
            packageName, generation, ViewportOverride.Result(396, 810, 396, 436),
        )
        val projected = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 736
            smallestScreenWidthDp = 360
            densityDpi = 480
        }
        val writes = mutableListOf<ConfigurationProjectionProvenance>()
        ResourcesManagerConfiguration.applyResourceOverrides(
            projected, store, packageName, "applyConfigurationToResources",
            managerGeneration = generation,
            projectionObserver = { writes += it },
        )
        assertEquals(396, projected.screenWidthDp)
        assertEquals(436, writes.single().conversionDensityDpi)

        val equivalentRaw = Configuration().apply {
            screenWidthDp = 396
            screenHeightDp = 810
            smallestScreenWidthDp = 396
            densityDpi = 480
        }
        ResourcesManagerConfiguration.applyResourceOverrides(
            equivalentRaw, store, packageName, "updateResourcesForActivity",
            managerGeneration = generation,
            projectionObserver = { error("An unchanged raw configuration cannot establish provenance") },
        )
        assertEquals(396, equivalentRaw.screenWidthDp)
    }

    @Test
    fun sourceWidthStillScalesOnceAfterTheResultIsPublished() {
        val packageName = "com.example.target"
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, targetSpec)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }
        // Explicit SYSTEM request: the app process does not claim ownership, so the
        // published system marker remains the projection source (one scaling pass).
        installRoute(packageName, targetSpec, ViewportApplyMode.SYSTEM, systemHooksEnabled = true)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                targetSpec,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        val config = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 792
            smallestScreenWidthDp = 360
            densityDpi = 480
            fontScale = 1.0f
        }

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            packageName,
            "ResourcesManagerCreate(createBaseTokenResources)",
        )

        assertEquals(432, config.screenWidthDp)
        assertEquals(950, config.screenHeightDp)
        assertEquals(432, config.smallestScreenWidthDp)
        assertEquals(400, config.densityDpi)
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            targetSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        assertEquals(ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER, marker.record?.provenance)
    }

    @Test
    fun frozenCompatActivitySeedIgnoresPublishedSystemMarkerAfterStoreChanges() {
        val packageName = "com.example.target.frozen-activity"
        val frozenTarget = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, frozenTarget)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
            it.setSystemServerHooksEnabled(true)
        }
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            frozenTarget,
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
                frozenTarget,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        val activity = Configuration()

        ResourcesManagerHooker.applyResourceOverrides(
            activity,
            store,
            packageName,
            "ResourcesManagerCreate(createResourcesForActivity)",
        )

        assertEquals(0, activity.screenWidthDp)
        assertEquals(0, activity.screenHeightDp)
        assertEquals(0, activity.densityDpi)
    }

    @Test
    fun publishedDimensionsReceiveThePublishedDensity() {
        val packageName = "com.example.target.density"
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, targetSpec)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }
        // Frozen SYSTEM route: the published system marker owns the result, so this
        // callback only tops up the density and must not republish app-owned state.
        installRoute(packageName, targetSpec, ViewportApplyMode.SYSTEM, systemHooksEnabled = true)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                targetSpec,
                540,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(540, 1188, 540, 320),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        val config = Configuration().apply {
            screenWidthDp = 540
            screenHeightDp = 1188
            smallestScreenWidthDp = 540
            densityDpi = 456
            fontScale = 1.0f
        }

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            packageName,
            "ResourcesManager",
        )

        assertEquals(540, config.screenWidthDp)
        assertEquals(1188, config.screenHeightDp)
        assertEquals(320, config.densityDpi)
        assertEquals(320, stateFor(packageName, targetSpec)!!.densityDpi)
        assertEquals(1080, stateFor(packageName, targetSpec)!!.widthPx)
        assertEquals(2376, stateFor(packageName, targetSpec)!!.heightPx)
    }

    @Test
    fun systemOwnedRelativeViewportStillScalesTheWindowConfiguration() {
        val packageName = "com.example.target.window"
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(packageName, targetSpec)
            it.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
            it.setSystemServerHooksEnabled(true)
        }
        // AUTO with no frozen system marker keeps the app-process fallback open, so this
        // window callback resolves and derives from the published display record.
        installRoute(packageName, targetSpec, ViewportApplyMode.AUTO, systemHooksEnabled = true)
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
        val window = Configuration().apply {
            screenWidthDp = 360
            screenHeightDp = 640
            smallestScreenWidthDp = 360
            densityDpi = 480
            fontScale = 1.0f
        }

        ResourcesManagerHooker.applyResourceOverrides(
            window,
            store,
            packageName,
            "ResourcesManager",
        )

        assertEquals(432, window.screenWidthDp)
        assertEquals(768, window.screenHeightDp)
        assertEquals(432, window.smallestScreenWidthDp)
        assertEquals(400, window.densityDpi)
    }

    @After
    fun tearDown() {
        io.github.kwensiu.dpis.viewport.state.SettledResourceState.clearForTest()
        VirtualDisplayState.resetForHotReload()
        WindowBoundsState.clearForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }
}
