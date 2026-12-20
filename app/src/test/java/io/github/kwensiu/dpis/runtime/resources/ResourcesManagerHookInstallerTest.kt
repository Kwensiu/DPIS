package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.FakePrefs
import android.content.res.Configuration
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.runtime.resources.manager.ResourcesManagerHooker
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class ResourcesManagerHookerTest {
    /**
     * Installs the frozen route a real process has before its first Resources callback.
     *
     * WHY. Projection, publication and lookup are generation bound; a test that skips the
     * install observes rejected callbacks instead of the behavior it asserts on.
     */
    private fun installRoute(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        requestedMode: String,
        systemHooksEnabled: Boolean,
        fontScalePercent: Int? = null,
        fontMode: String? = null,
    ) {
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            targetSpec,
            requestedMode,
            fontScalePercent,
            fontMode,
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
    ): VirtualDisplayOverride.Result? {
        // Display records are generation bound. With no installed route no record of this
        // package can exist, so the honest answer is "no state" rather than generation 0.
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            ?: return null
        return VirtualDisplayState.getForTarget(packageName, targetSpec, null, generation)
    }
    @Before
    fun setUp() {
        ResourcesManagerHooker.resetHotPathSamplerForTest()
        WindowBoundsState.clearForTest()
    }

    @After
    fun tearDown() {
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ViewportConfigurationScope.resetReflectionCacheForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
        VirtualDisplayState.resetForHotReload()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        WindowBoundsState.clearForTest()
        ResourcesFontScheduler.clearForTest()
    }

    @Test
    fun resourcesManagerViewportWriterFollowsFrozenOwner() {
        assertFalse(
            ResourcesManagerHooker.managerConfigProjectionAllowed(
                true,
                RuntimeOwner.APP_PROCESS,
                ViewportApplyMode.COMPAT,
            ),
        )
        assertTrue(
            ResourcesManagerHooker.managerConfigProjectionAllowed(
                true,
                RuntimeOwner.APP_PROCESS,
                ViewportApplyMode.SYSTEM,
            ),
        )
        assertFalse(
            ResourcesManagerHooker.managerConfigProjectionAllowed(
                false,
                RuntimeOwner.SYSTEM_SERVER,
                ViewportApplyMode.SYSTEM,
            ),
        )
    }

    @Test
    fun compatManagerCallbacksLeaveViewportProjectionToAppProcessOwner() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetViewportSpec(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(800))
            it.setTargetViewportApplyMode(PACKAGE_NAME, ViewportApplyMode.COMPAT)
            it.setTargetFontScalePercent(PACKAGE_NAME, 115)
            it.setTargetFontApplyMode(PACKAGE_NAME, FontApplyMode.FIELD_REWRITE)
        }
        val config = baseConfiguration(360, 736, 360, 480)

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            PACKAGE_NAME,
            "ResourcesManager",
            viewportHandlingEnabled = true,
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(736, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
        assertEquals(1.15f, config.fontScale, 0.0001f)

        val key = FakeResourcesKey()
        key.mOverrideConfiguration.fontScale = 0.5f
        ResourcesManagerHooker.maybeApplyKeyOverride(
            FakeResourcesManager(config),
            key,
            store,
            PACKAGE_NAME,
            "createResourcesImpl",
        )

        assertEquals(0, key.mOverrideConfiguration.screenWidthDp)
        assertEquals(0, key.mOverrideConfiguration.screenHeightDp)
        assertEquals(0, key.mOverrideConfiguration.smallestScreenWidthDp)
        assertEquals(0, key.mOverrideConfiguration.densityDpi)
        assertEquals(0.5f, key.mOverrideConfiguration.fontScale, 0.0001f)
    }

    @Test
    fun fontOnlyResourcesManagerRouteLeavesViewportFieldsUntouched() {
        val packageName = "com.example.fontonly"
        val prefs = FakePrefs()
        prefs.edit().putInt("font.$packageName.scale_percent", 115).commit()
        prefs.edit().putString("font.$packageName.mode", FontApplyMode.FIELD_REWRITE).commit()
        val store = DpisConfigStore(prefs)
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 600
        config.screenHeightDp = 1000
        config.smallestScreenWidthDp = 600
        config.fontScale = 1.0f

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            packageName,
            "ResourcesManager",
            viewportHandlingEnabled = false,
        )

        assertEquals(600, config.screenWidthDp)
        assertEquals(1000, config.screenHeightDp)
        assertEquals(600, config.smallestScreenWidthDp)
        assertEquals(480, config.densityDpi)
        assertEquals(1.15f, config.fontScale, 0.0001f)
    }

    @Test
    fun systemFontOnlyResourcesManagerRouteAppliesConfiguredFontScale() {
        val packageName = "com.example.systemfontonly"
        val prefs = FakePrefs()
        prefs.edit().putInt("font.$packageName.scale_percent", 115).commit()
        prefs.edit().putString("font.$packageName.mode", FontApplyMode.SYSTEM_EMULATION).commit()
        val store = DpisConfigStore(prefs)
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 600
        config.screenHeightDp = 1000
        config.smallestScreenWidthDp = 600
        config.fontScale = 1.0f

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            packageName,
            "ResourcesManager",
            viewportHandlingEnabled = false,
        )

        assertEquals(1.15f, config.fontScale, 0.0001f)
    }

    @Test
    fun emptyActivityConfigurationReceivesThePublishedViewport() {
        val packageName = "com.example.activity"
        val spec = ViewportTargetSpec.absoluteDp(540)
        // The activity seed only reads a published record when the frozen route is not an
        // app-process projection candidate; an explicit SYSTEM route is that state.
        installRoute(packageName, spec, ViewportApplyMode.SYSTEM, systemHooksEnabled = true)
        VirtualDisplayState.publish(
            packageName,
            spec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(540, 1188, 540, 320),
            VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            currentRouteGeneration(packageName),
        )
        val activity = Configuration()
        val other = Configuration()

        ResourcesManagerHooker.applyResourceOverrides(
            activity,
            null,
            packageName,
            "ResourcesManagerCreate(createResourcesForActivity)",
        )
        ResourcesManagerHooker.applyResourceOverrides(
            other,
            null,
            packageName,
            "ResourcesManagerCreate(createBaseTokenResources)",
        )

        assertEquals(540, activity.screenWidthDp)
        assertEquals(1188, activity.screenHeightDp)
        assertEquals(320, activity.densityDpi)
        assertEquals(0, other.screenWidthDp)
        assertEquals(0, other.densityDpi)
    }

    @Test
    fun emptyActivityConfigurationUsesThePublishedMarkerWhenVirtualDisplayStateIsMissing() {
        val packageName = "com.example.activity.marker"
        val spec = ViewportTargetSpec.relativeScale(150000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, spec)
        // SYSTEM route without a frozen system marker: the app process still seeds the empty
        // activity configuration from the cross-process marker.
        installRoute(packageName, spec, ViewportApplyMode.SYSTEM, systemHooksEnabled = true)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                spec,
                540,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(540, 1188, 540, 320),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        VirtualDisplayState.resetForHotReload()
        val activity = Configuration()

        ResourcesManagerHooker.applyResourceOverrides(
            activity,
            store,
            packageName,
            "ResourcesManagerCreate(createResourcesForActivity)",
        )

        assertEquals(540, activity.screenWidthDp)
        assertEquals(1188, activity.screenHeightDp)
        assertEquals(320, activity.densityDpi)
    }

    @Test
    fun nullConfigurationRecordsFeedbackDiagnosticSkip() {
        RuntimeEvents.start(PACKAGE_NAME, request())

        ResourcesManagerHooker.applyResourceOverrides(
            null,
            DpisConfigStore(FakePrefs()),
            PACKAGE_NAME,
            "ResourcesManager",
        )

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.any { event ->
                event.contains("route=viewport") &&
                        event.contains("stage=skipped") &&
                        event.contains("resources_manager_config_override") &&
                        event.contains("null_configuration")
            },
        )
    }

    @Test
    fun displayResultCopiedOntoAShorterWindowUsesTheWindowHeight() {
        val packageName = "com.example.resources-manager.copied-display"
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, targetSpec)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.AUTO)
        store.setSystemServerHooksEnabled(true)
        // AUTO with an app-published display record keeps the compat fallback open; the
        // frozen route is what lets the callback resolve and re-derive the window height.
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
        WindowBoundsState.record(packageName, 759, 144, 1839, 2064)
        val copied = Configuration()
        copied.screenWidthDp = 432
        copied.screenHeightDp = 950
        copied.smallestScreenWidthDp = 432
        copied.densityDpi = 400
        copied.fontScale = 1.0f

        ResourcesManagerHooker.applyResourceOverrides(
            copied,
            store,
            packageName,
            "ResourcesManager",
        )

        assertEquals(432, copied.screenWidthDp)
        assertEquals(768, copied.screenHeightDp)
        assertEquals(432, copied.smallestScreenWidthDp)
        assertEquals(400, copied.densityDpi)
        assertEquals(1080, stateFor(packageName, targetSpec)!!.widthPx)
        assertEquals(2376, stateFor(packageName, targetSpec)!!.heightPx)
    }

    @Test
    fun keepsExistingResourcesKeyOverride() {
        val prefs = FakePrefs()
        putCompatViewport(prefs, 800)
        val store = DpisConfigStore(prefs)
        val globalConfig = baseConfiguration(360, 736, 360, 480)
        val key = FakeResourcesKey()
        key.mOverrideConfiguration.screenWidthDp = 500
        key.mOverrideConfiguration.screenHeightDp = 1000
        key.mOverrideConfiguration.smallestScreenWidthDp = 500
        key.mOverrideConfiguration.densityDpi = 320

        ResourcesManagerHooker.maybeApplyKeyOverride(
            FakeResourcesManager(globalConfig),
            key,
            store,
            PACKAGE_NAME,
            "createResourcesImpl",
        )

        assertEquals(500, key.mOverrideConfiguration.screenWidthDp)
        assertEquals(1000, key.mOverrideConfiguration.screenHeightDp)
        assertEquals(500, key.mOverrideConfiguration.smallestScreenWidthDp)
        assertEquals(320, key.mOverrideConfiguration.densityDpi)
    }

    @Test
    fun preservesWindowLikeResourcesKeyOverrideWhenDisplayRecordIsTaller() {
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        val prefs = FakePrefs()
        prefs.edit()
            .putInt("viewport.$PACKAGE_NAME.scale_milli_percent", 150000)
            .putString("viewport.$PACKAGE_NAME.type", ViewportTargetType.RELATIVE_SCALE)
            .putString("viewport.$PACKAGE_NAME.mode", ViewportApplyMode.COMPAT)
            .commit()
        val store = DpisConfigStore(prefs)
        // COMPAT route: the app process owns the projection, so the imported marker record
        // belongs to a generation this callback can look up.
        installRoute(PACKAGE_NAME, targetSpec, ViewportApplyMode.COMPAT, systemHooksEnabled = false)
        val marker = ViewportRuntimeMarkerBridge.MarkerRecord(
            PACKAGE_NAME,
            targetSpec.fingerprint(),
            "source",
            540,
            "result",
            540,
            1188,
            540,
            320,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            1000L,
        )
        VirtualDisplayState.importMarker(
            PACKAGE_NAME,
            targetSpec,
            ViewportRuntimeMarkerBridge.ParseResult.hit(marker, 0L),
            currentRouteGeneration(PACKAGE_NAME),
        )
        val windowConfig = baseConfiguration(540, 960, 540, 320)
        val key = FakeResourcesKey()
        key.mOverrideConfiguration.screenWidthDp = 540
        key.mOverrideConfiguration.screenHeightDp = 960
        key.mOverrideConfiguration.smallestScreenWidthDp = 540
        key.mOverrideConfiguration.densityDpi = 320

        ResourcesManagerHooker.maybeApplyKeyOverride(
            FakeResourcesManager(windowConfig),
            key,
            store,
            PACKAGE_NAME,
            "createResourcesImpl",
        )

        assertEquals(540, key.mOverrideConfiguration.screenWidthDp)
        assertEquals(960, key.mOverrideConfiguration.screenHeightDp)
        assertEquals(540, key.mOverrideConfiguration.smallestScreenWidthDp)
        assertEquals(320, key.mOverrideConfiguration.densityDpi)
    }

    @Test
    fun debugResourcesManagerKeyDisablePropertyIsPackageScoped() {
        val source = String(
            Files.readAllBytes(
                Path.of("src/main/java/io/github/kwensiu/dpis/runtime/resources/manager/ResourcesKeyOverrides.kt"),
            ),
            StandardCharsets.UTF_8,
        )

        assertTrue(source.contains("debug.dpis.viewport.disable_resources_manager_key_package"))
        assertTrue(source.contains("DebugPackageOverride.matches("))
    }

    @Test
    fun targetMatchingSmallestWidthDoesNotRewriteWindowConfiguration() {
        val config = Configuration()
        config.screenWidthDp = 448
        config.screenHeightDp = 970
        config.smallestScreenWidthDp = 411
        config.densityDpi = 420
        config.fontScale = 1.0f
        val prefs = FakePrefs()
        putCompatViewport(prefs, 411)
        val store = DpisConfigStore(prefs)
        // A compat route is installed but manager projection is app-process owned, so the
        // window configuration must stay untouched and nothing may be published.
        installRoute(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(411),
            ViewportApplyMode.COMPAT,
            false
        )

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            PACKAGE_NAME,
            "ResourcesManager"
        )

        assertEquals(448, config.screenWidthDp)
        assertEquals(970, config.screenHeightDp)
        assertEquals(411, config.smallestScreenWidthDp)
        assertEquals(420, config.densityDpi)
        assertNull(stateFor(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(411)))
    }

    @Test
    fun unknownDensityDoesNotPublishMdpiVirtualDisplayState() {
        val config = baseConfiguration(360, 736, 360, 0)
        val prefs = FakePrefs()
        putCompatViewport(prefs, 360)
        val store = DpisConfigStore(prefs)
        installRoute(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(360),
            ViewportApplyMode.COMPAT,
            false
        )

        ResourcesManagerHooker.applyResourceOverrides(
            config,
            store,
            PACKAGE_NAME,
            "ResourcesManager"
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(736, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(0, config.densityDpi)
        assertNull(stateFor(PACKAGE_NAME, ViewportTargetSpec.absoluteDp(360)))
    }

    private class FakeResourcesManager(private val storedConfiguration: Configuration) {
        fun configuration(): Configuration = storedConfiguration

        fun getConfiguration(): Configuration = storedConfiguration
    }

    private class FakeResourcesKey {
        @JvmField
        val mOverrideConfiguration = Configuration()
    }

    private fun putCompatViewport(prefs: FakePrefs, widthDp: Int) {
        prefs.edit()
            .putInt("viewport.$PACKAGE_NAME.width_dp", widthDp)
            .putString("viewport.$PACKAGE_NAME.mode", ViewportApplyMode.COMPAT)
            .commit()
    }

    private fun baseConfiguration(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int
    ): Configuration {
        val config = Configuration()
        config.screenWidthDp = widthDp
        config.screenHeightDp = heightDp
        config.smallestScreenWidthDp = smallestWidthDp
        config.densityDpi = densityDpi
        config.fontScale = 1.0f
        return config
    }

    private fun request(): Coordinator.Request {
        return Coordinator.Request(
            PACKAGE_NAME,
            "Target",
            "1",
            true,
            true,
            true,
            false,
            ViewportTargetSpec.relativeScale(90000),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            null,
            null,
            null,
        )
    }

    companion object {
        private const val PACKAGE_NAME = "com.example.target"
    }
}
