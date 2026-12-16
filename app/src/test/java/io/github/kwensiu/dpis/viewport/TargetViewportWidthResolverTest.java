package io.github.kwensiu.dpis.viewport;

import io.github.kwensiu.dpis.FakePrefs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import io.github.kwensiu.dpis.config.DpisConfigStore;
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry;
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock;
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver;
import io.github.kwensiu.dpis.viewport.ViewportApplyMode;
import io.github.kwensiu.dpis.viewport.ViewportOverride;
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge;
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord;
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot;
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution;
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec;
import io.github.kwensiu.dpis.viewport.state.SettledResourceState;
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState;

import org.junit.After;
import org.junit.Test;

public class TargetViewportWidthResolverTest {
    @After
    public void tearDown() {
        ViewportRuntimeMarkerBridge.clearForTest();
        VirtualDisplayState.resetForHotReload();
        SettledResourceState.clearForTest();
        TargetViewportWidthResolver.resetResolveCacheForTest();
        ProcessRuntimeSnapshotRegistry.clearForTest();
    }

    @Test
    public void returnsNullWhenEmulationModeAndSystemHookOff() {
        FakePrefs prefs = new FakePrefs();
        DpisConfigStore store = new DpisConfigStore(prefs);
        store.setSystemServerHooksEnabled(false);
        store.setTargetViewportWidthDp("com.example.target", 360);
        store.setTargetViewportApplyMode("com.example.target", ViewportApplyMode.SYSTEM_EMULATION);

        Integer value = TargetViewportWidthResolver.resolve(store, "com.example.target");

        assertNull(value);
    }

    @Test
    public void keepsWidthWhenReplaceModeAndSystemHookOff() {
        FakePrefs prefs = new FakePrefs();
        DpisConfigStore store = new DpisConfigStore(prefs);
        store.setSystemServerHooksEnabled(false);
        store.setTargetViewportWidthDp("com.example.target", 360);
        store.setTargetViewportApplyMode("com.example.target", ViewportApplyMode.FIELD_REWRITE);

        Integer value = TargetViewportWidthResolver.resolve(store, "com.example.target");

        assertEquals(Integer.valueOf(360), value);
    }

    @Test
    public void explicitRuntimeClearDoesNotShadowReplaceModeStoreWidth() {
        FakePrefs prefs = new FakePrefs();
        DpisConfigStore store = new DpisConfigStore(prefs);
        store.setTargetViewportWidthDp("com.example.target", 360);
        store.setTargetViewportApplyMode("com.example.target", ViewportApplyMode.FIELD_REWRITE);

        Integer value = TargetViewportWidthResolver.resolveForTest(
                store, "com.example.target", 0);

        assertEquals(Integer.valueOf(360), value);
    }

    @Test
    public void explicitRuntimeClearDisablesSystemEmulationStoreWidth() {
        FakePrefs prefs = new FakePrefs();
        DpisConfigStore store = new DpisConfigStore(prefs);
        store.setTargetViewportWidthDp("com.example.target", 360);
        store.setTargetViewportApplyMode("com.example.target", ViewportApplyMode.SYSTEM_EMULATION);

        Integer value = TargetViewportWidthResolver.resolveForTest(
                store, "com.example.target", 0);

        assertNull(value);
    }

    @Test
    public void absoluteDpUsesRuntimeRecordBeforeReDerivingTargetConfiguration() {
        String packageName = "com.example.viewport";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.absoluteDp(500);
        long routeGeneration = installRoute(
                packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                500,
                1022,
                500,
                432,
                1080,
                2208);
        ViewportSourceSnapshot systemSource = ViewportSourceSnapshot.systemDisplayInfo(
                360,
                736,
                360,
                480,
                1080,
                2208);
        VirtualDisplayState.publish(
                packageName,
                targetSpec,
                systemSource,
                new ViewportOverride.Result(500, 1022, 500, 346),
                null,
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER, routeGeneration);
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertNotNull(resolution.record);
        assertEquals(500, resolution.effectiveSmallestWidthDp);
        assertEquals(346, resolution.record.viewportResult.densityDpi);
    }

    @Test
    public void resourcesImplReentryReusesSettledTargetInsteadOfCompoundingRelativeScale() {
        String packageName = "com.example.viewport.reentry";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(110000);
        long routeGeneration = installRoute(
                packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);
        SettledResourceState.recordSettledTarget(
                packageName,
                routeGeneration,
                new ViewportOverride.Result(396, 810, 396, 480));

        ViewportSourceSnapshot projectedConfiguration = ViewportSourceSnapshot.displayInfo(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL,
                396, 810, 396, 480, 1080, 2208);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, projectedConfiguration);

        assertEquals("settled-target", resolution.reason);
        assertEquals(396, resolution.effectiveSmallestWidthDp);
    }

    @Test
    public void resourcesReadRelativeScaleDoesNotDeriveTargetWithoutDisplayRecord() {
        String packageName = "com.example.viewport";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(150000);
        installRoute(packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_READ,
                configuration(360, 640, 360, 480),
                null);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertEquals("relative-scale-no-display-baseline", resolution.reason);
        assertEquals(0, resolution.effectiveSmallestWidthDp);
        assertNull(resolution.record);
    }

    @Test
    public void resourcesReadRelativeScaleDoesNotCompoundAlreadyScaledTarget() {
        String packageName = "com.example.viewport";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(83333);
        installRoute(packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_READ,
                configuration(480, 900, 480, 480),
                null);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertEquals("relative-scale-no-display-baseline", resolution.reason);
        assertEquals(0, resolution.effectiveSmallestWidthDp);
        assertNull(resolution.record);
    }

    @Test
    public void appProcessRelativeScaleBorrowKeepsDisplayRecordForStableDensity() {
        String packageName = "com.example.viewport";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(150000);
        long routeGeneration = installRoute(
                packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        android.content.res.Configuration displayConfig = configuration(360, 792, 360, 480);
        VirtualDisplayState.publish(
                packageName,
                targetSpec,
                ViewportSourceSnapshot.displayInfo(
                        ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER,
                        360, 792, 360, 480, 1080, 2376),
                new ViewportOverride.Result(540, 1188, 540, 320),
                null,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, routeGeneration);
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.displayInfo(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_READ,
                360, 640, 360, 320, 1080, 1920);
        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertEquals(540, resolution.effectiveSmallestWidthDp);
        assertNotNull(resolution.record);
        assertEquals(320, resolution.record.viewportResult.densityDpi);
    }

    @Test
    public void systemServerRecordIsReusedBeforeAppProcessBorrow() {
        String packageName = "com.example.viewport.system";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(128000);
        long routeGeneration = installRoute(
                packageName, targetSpec, ViewportApplyMode.SYSTEM, true);
        android.content.res.Configuration sourceConfiguration =
                configuration(360, 792, 360, 480);
        ViewportSourceSnapshot systemSource = ViewportSourceSnapshot.systemDisplayInfo(
                360, 792, 360, 480, 1080, 2376);
        VirtualDisplayState.publish(
                packageName,
                targetSpec,
                systemSource,
                new ViewportOverride.Result(461, 1014, 461, 375),
                null,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, routeGeneration);
        ViewportRuntimeMarkerBridge.publish(
                packageName,
                ViewportRuntimeMarkerBridge.createRecord(
                        packageName,
                        targetSpec,
                        461,
                        systemSource,
                        new ViewportOverride.Result(461, 1014, 461, 375),
                        ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                        RuntimeClock.crossProcessMarkerMillis()));
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL,
                sourceConfiguration,
                null);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertEquals(461, resolution.effectiveSmallestWidthDp);
        assertNotNull(resolution.record);
        assertEquals(ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                resolution.record.provenance);
    }

    @Test
    public void frozenSystemRouteDoesNotFallBackWhenMarkerIsMissing() {
        String packageName = "com.example.viewport.frozen-system";
        ViewportTargetSpec frozenTarget = ViewportTargetSpec.relativeScale(150000);
        ProcessRuntimeSnapshotRegistry.installLegacy(
                packageName,
                frozenTarget,
                ViewportApplyMode.SYSTEM,
                null,
                null,
                true,
                true);

        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, ViewportTargetSpec.absoluteDp(600));
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                360, 792, 360, 480, 1080, 2376);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertEquals("system-route-no-compat-fallback", resolution.reason);
        assertEquals(0, resolution.effectiveSmallestWidthDp);
        assertNull(resolution.record);
    }

    @Test
    public void compatModeIgnoresPreviousSystemServerMarker() {
        String packageName = "com.example.viewport.compat-marker";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(128000);
        installRoute(packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                360, 792, 360, 480, 1080, 2376);
        ViewportRuntimeMarkerBridge.publish(
                packageName,
                ViewportRuntimeMarkerBridge.createRecord(
                        packageName,
                        targetSpec,
                        461,
                        source,
                        new ViewportOverride.Result(461, 1014, 461, 375),
                        ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                        RuntimeClock.crossProcessMarkerMillis()));
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertEquals("relative-scale", resolution.reason);
        assertEquals(461, resolution.effectiveSmallestWidthDp);
        assertNull(resolution.record);
    }

    @Test
    public void compatModeDoesNotImportStaleSystemServerMarker() {
        String packageName = "com.example.viewport.compat-stale-marker";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(128000);
        installRoute(packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                360, 792, 360, 480, 1080, 2376);
        ViewportRuntimeMarkerBridge.publish(
                packageName,
                ViewportRuntimeMarkerBridge.createRecord(
                        packageName,
                        targetSpec,
                        461,
                        source,
                        new ViewportOverride.Result(461, 1014, 461, 375),
                        ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                        1L));
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertEquals("relative-scale", resolution.reason);
        assertEquals(461, resolution.effectiveSmallestWidthDp);
        assertNull(resolution.record);
    }

    @Test
    public void compatModeDoesNotBorrowOldSystemDisplayRecord() {
        String packageName = "com.example.viewport.compat-old-record";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(128000);
        long routeGeneration = installRoute(
                packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot systemSource = ViewportSourceSnapshot.systemDisplayInfo(
                360, 792, 360, 480, 1080, 2376);
        VirtualDisplayState.publish(
                packageName,
                targetSpec,
                systemSource,
                new ViewportOverride.Result(461, 1014, 461, 375),
                new io.github.kwensiu.dpis.viewport.VirtualDisplayOverride.Result(
                        461, 1014, 461, 375, 1080, 2376),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER, routeGeneration);
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_READ,
                configuration(360, 640, 360, 480),
                null);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, source);

        assertEquals("relative-scale-no-display-baseline", resolution.reason);
        assertNull(resolution.record);
    }

    @Test
    public void appProcessRelativeScaleTreatsMixedTargetSmallestWidthAsBorrowedRecord() {
        String packageName = "com.example.viewport";
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(150000);
        long routeGeneration = installRoute(
                packageName, targetSpec, ViewportApplyMode.COMPAT, false);
        VirtualDisplayState.publish(
                packageName,
                targetSpec,
                ViewportSourceSnapshot.fromConfiguration(
                        ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER,
                        configuration(360, 792, 360, 480),
                        null),
                new ViewportOverride.Result(540, 1188, 540, 320),
                null,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, routeGeneration);
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        store.setTargetViewportSpec(packageName, targetSpec);
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT);
        ViewportSourceSnapshot mixedWindowSource = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_READ,
                configuration(360, 640, 540, 480),
                null);

        ViewportTargetResolution resolution =
                TargetViewportWidthResolver.resolve(store, packageName, mixedWindowSource);

        assertEquals(540, resolution.effectiveSmallestWidthDp);
        assertNotNull(resolution.record);
        assertEquals(320, resolution.record.viewportResult.densityDpi);
    }

    private static long installRoute(
            String packageName,
            ViewportTargetSpec targetSpec,
            String requestedMode,
            boolean systemHooksEnabled) {
        return ProcessRuntimeSnapshotRegistry.installLegacy(
                packageName,
                targetSpec,
                requestedMode,
                null,
                null,
                true,
                systemHooksEnabled).getGeneration();
    }

    private static android.content.res.Configuration configuration(
            int widthDp, int heightDp, int smallestWidthDp, int densityDpi) {
        android.content.res.Configuration config = new android.content.res.Configuration();
        config.screenWidthDp = widthDp;
        config.screenHeightDp = heightDp;
        config.smallestScreenWidthDp = smallestWidthDp;
        config.densityDpi = densityDpi;
        return config;
    }
}

