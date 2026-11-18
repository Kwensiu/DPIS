package com.dpis.module

import android.content.res.Configuration
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.Coordinator
import com.dpis.module.diagnostics.RuntimeEvents
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.runtime.font.ResourcesFontScheduler
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.resources.ResourcesManagerHookInstaller
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.ViewportTargetType
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class ResourcesManagerHookInstallerTest {
    @Before
    fun setUp() {
        ResourcesManagerHookInstaller.resetHotPathSamplerForTest()
        WindowBoundsState.clearForTest()
    }

    @After
    fun tearDown() {
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ViewportConfigurationScope.resetReflectionCacheForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
        VirtualDisplayState.set(null)
        ProcessRuntimeSnapshotRegistry.clearForTest()
        WindowBoundsState.clearForTest()
        ResourcesFontScheduler.clearForTest()
    }

    @Test
    fun resourcesManagerViewportWriterFollowsFrozenOwner() {
        assertFalse(
            ResourcesManagerHookInstaller.managerConfigProjectionAllowed(
                true,
                RuntimeOwner.APP_PROCESS,
                ViewportApplyMode.COMPAT,
            ),
        )
        assertTrue(
            ResourcesManagerHookInstaller.managerConfigProjectionAllowed(
                true,
                RuntimeOwner.APP_PROCESS,
                ViewportApplyMode.SYSTEM,
            ),
        )
        assertFalse(
            ResourcesManagerHookInstaller.managerConfigProjectionAllowed(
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

        ResourcesManagerHookInstaller.applyResourceOverrides(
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
        ResourcesManagerHookInstaller.maybeApplyKeyOverride(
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

        ResourcesManagerHookInstaller.applyResourceOverrides(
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

        ResourcesManagerHookInstaller.applyResourceOverrides(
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
        VirtualDisplayState.publish(
            packageName,
            ViewportTargetSpec.absoluteDp(540),
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(540, 1188, 540, 320),
            VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2376),
            com.dpis.module.viewport.ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
        )
        val activity = Configuration()
        val other = Configuration()

        ResourcesManagerHookInstaller.applyResourceOverrides(
            activity,
            null,
            packageName,
            "ResourcesManagerCreate(createResourcesForActivity)",
        )
        ResourcesManagerHookInstaller.applyResourceOverrides(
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
        VirtualDisplayState.set(null)
        val activity = Configuration()

        ResourcesManagerHookInstaller.applyResourceOverrides(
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

        ResourcesManagerHookInstaller.applyResourceOverrides(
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
        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(432, 950, 432, 400),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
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

        ResourcesManagerHookInstaller.applyResourceOverrides(
            copied,
            store,
            packageName,
            "ResourcesManager",
        )

        assertEquals(432, copied.screenWidthDp)
        assertEquals(768, copied.screenHeightDp)
        assertEquals(432, copied.smallestScreenWidthDp)
        assertEquals(400, copied.densityDpi)
        assertEquals(1080, VirtualDisplayState.get()!!.widthPx)
        assertEquals(2376, VirtualDisplayState.get()!!.heightPx)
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

        ResourcesManagerHookInstaller.maybeApplyKeyOverride(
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
        )
        val windowConfig = baseConfiguration(540, 960, 540, 320)
        val key = FakeResourcesKey()
        key.mOverrideConfiguration.screenWidthDp = 540
        key.mOverrideConfiguration.screenHeightDp = 960
        key.mOverrideConfiguration.smallestScreenWidthDp = 540
        key.mOverrideConfiguration.densityDpi = 320

        ResourcesManagerHookInstaller.maybeApplyKeyOverride(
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
                Path.of("src/main/java/com/dpis/module/runtime/resources/ResourcesManagerHookInstaller.kt"),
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

        ResourcesManagerHookInstaller.applyResourceOverrides(
            config,
            store,
            PACKAGE_NAME,
            "ResourcesManager"
        )

        assertEquals(448, config.screenWidthDp)
        assertEquals(970, config.screenHeightDp)
        assertEquals(411, config.smallestScreenWidthDp)
        assertEquals(420, config.densityDpi)
        assertNull(VirtualDisplayState.get())
    }

    @Test
    fun unknownDensityDoesNotPublishMdpiVirtualDisplayState() {
        val config = baseConfiguration(360, 736, 360, 0)
        val prefs = FakePrefs()
        putCompatViewport(prefs, 360)
        val store = DpisConfigStore(prefs)

        ResourcesManagerHookInstaller.applyResourceOverrides(
            config,
            store,
            PACKAGE_NAME,
            "ResourcesManager"
        )

        assertEquals(360, config.screenWidthDp)
        assertEquals(736, config.screenHeightDp)
        assertEquals(360, config.smallestScreenWidthDp)
        assertEquals(0, config.densityDpi)
        assertNull(VirtualDisplayState.get())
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
