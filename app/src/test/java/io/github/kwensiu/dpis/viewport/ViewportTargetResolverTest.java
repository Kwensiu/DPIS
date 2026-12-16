package io.github.kwensiu.dpis.viewport;

import io.github.kwensiu.dpis.FakePrefs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import io.github.kwensiu.dpis.config.DpisConfigStore;
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry;
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver;
import io.github.kwensiu.dpis.viewport.ViewportApplyMode;
import io.github.kwensiu.dpis.viewport.ViewportOverride;
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord;
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot;
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution;
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec;
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride;
import io.github.kwensiu.dpis.viewport.state.SettledResourceState;
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState;

import org.junit.After;
import org.junit.Test;

public class ViewportTargetResolverTest {
    @After
    public void tearDown() {
        TargetViewportWidthResolver.resetResolveCacheForTest();
        VirtualDisplayState.resetForHotReload();
        SettledResourceState.clearForTest();
        ProcessRuntimeSnapshotRegistry.clearForTest();
    }

    @Test
    public void relativeScaleUsesCurrentDisplaySmallestWidth() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(106000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        installRoute("com.example", targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot inner = ViewportSourceSnapshot.systemDisplayInfo(
                850, 1100, 850, 320, 1700, 2200);
        ViewportSourceSnapshot outer = ViewportSourceSnapshot.systemDisplayInfo(
                411, 900, 411, 420, 1176, 2546);

        ViewportTargetResolution innerResult =
                TargetViewportWidthResolver.resolve(store, "com.example", inner);
        ViewportTargetResolution outerResult =
                TargetViewportWidthResolver.resolve(store, "com.example", outer);

        assertTrue(innerResult.hasTarget());
        assertTrue(outerResult.hasTarget());
        assertEquals(901, innerResult.effectiveSmallestWidthDp);
        assertEquals(436, outerResult.effectiveSmallestWidthDp);
    }

    @Test
    public void absoluteDpPreservesLegacyTarget() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.absoluteDp(900);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        installRoute("com.example", targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot outer = ViewportSourceSnapshot.systemDisplayInfo(
                411, 900, 411, 420, 1176, 2546);

        ViewportTargetResolution result =
                TargetViewportWidthResolver.resolve(store, "com.example", outer);

        assertTrue(result.hasTarget());
        assertEquals(900, result.effectiveSmallestWidthDp);
    }

    @Test
    public void resourcesReadDoesNotDeriveRelativeTargetWithoutDisplayBaseline() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(106000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        installRoute("com.example", targetSpec, ViewportApplyMode.COMPAT, false);
        android.content.res.Configuration config = new android.content.res.Configuration();
        config.screenWidthDp = 411;
        config.screenHeightDp = 900;
        config.smallestScreenWidthDp = 411;
        config.densityDpi = 420;
        ViewportSourceSnapshot readSource = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_READ, config, null);

        ViewportTargetResolution result =
                TargetViewportWidthResolver.resolve(store, "com.example", readSource);

        assertFalse(result.hasTarget());
        assertEquals("relative-scale-no-display-baseline", result.reason);
        assertEquals(0, VirtualDisplayState.recordCountForTest());
    }

    // Regression test for the resolve-cache origin key (issue #54 item 6 stage 2/3).
    // RESOURCES_READ and RESOURCES_IMPL share the same dp/density/scope but
    // diverge: RESOURCES_READ cannot publish a fresh relative baseline
    // (canPublishFreshRelativeBaseline() == false) while RESOURCES_IMPL can.
    // The single-entry cache must key on origin so the two origins never reuse
    // each other's resolution within the TTL window.
    @Test
    public void resolveCacheDoesNotLeakAcrossOriginsWithSameConfig() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(106000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        installRoute("com.example", targetSpec, ViewportApplyMode.COMPAT, false);
        android.content.res.Configuration config = new android.content.res.Configuration();
        config.screenWidthDp = 411;
        config.screenHeightDp = 900;
        config.smallestScreenWidthDp = 411;
        config.densityDpi = 420;
        ViewportSourceSnapshot readSource = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_READ, config, null);
        ViewportSourceSnapshot implSource = ViewportSourceSnapshot.displayInfo(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL,
                config.screenWidthDp, config.screenHeightDp, config.smallestScreenWidthDp,
                config.densityDpi, 1080, 2376);

        // RESOURCES_READ: cannot publish fresh baseline -> no target.
        ViewportTargetResolution readResult =
                TargetViewportWidthResolver.resolve(store, "com.example", readSource);
        assertFalse("resources_read should not derive a relative target",
                readResult.hasTarget());
        assertEquals("relative-scale-no-display-baseline", readResult.reason);

        // RESOURCES_IMPL: same config, can publish fresh baseline -> derives target.
        ViewportTargetResolution implResult =
                TargetViewportWidthResolver.resolve(store, "com.example", implSource);
        assertTrue("resources_impl should derive a relative target",
                implResult.hasTarget());
        assertEquals(ViewportTargetResolution.REASON_APP_PROCESS_RELATIVE_SCALE,
                implResult.reason);

        // RESOURCES_READ again: must still be no-target. If the cache leaked the
        // RESOURCES_IMPL result across origins, this would wrongly return a target.
        ViewportTargetResolution readResultAfterImpl =
                TargetViewportWidthResolver.resolve(store, "com.example", readSource);
        assertFalse("resources_read must not inherit the resources_impl resolution "
                        + "from the cache (origin key regression)",
                readResultAfterImpl.hasTarget());
        assertEquals("relative-scale-no-display-baseline", readResultAfterImpl.reason);
    }

    @Test
    public void relativeScaleReusesRecordWhenSourceAlreadyMatchesTargetWidth() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(120000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        long routeGeneration = installRoute(
                "com.example", targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                432, 883, 432, 410, 1080, 2208);
        ViewportOverride.Result viewportResult = new ViewportOverride.Result(
                518, 1059, 518, 342);
        VirtualDisplayOverride.Result virtualDisplayResult = new VirtualDisplayOverride.Result(
                518, 1059, 518, 342, 1080, 2208);
        VirtualDisplayState.publish(
                "com.example",
                targetSpec,
                source,
                viewportResult,
                virtualDisplayResult,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, routeGeneration);
        ViewportSourceSnapshot alreadyTarget = ViewportSourceSnapshot.systemDisplayInfo(
                518, 1059, 518, 410, 1080, 2208);

        ViewportTargetResolution result =
                TargetViewportWidthResolver.resolve(store, "com.example", alreadyTarget);

        assertTrue(result.hasTarget());
        assertEquals(518, result.effectiveSmallestWidthDp);
    }

    @Test
    public void resourcesManagerReusesPublishedRelativeTargetInsteadOfScalingAgain() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(120000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        long routeGeneration = installRoute(
                "com.example", targetSpec, ViewportApplyMode.COMPAT, false);

        android.content.res.Configuration baseline = new android.content.res.Configuration();
        baseline.screenWidthDp = 360;
        baseline.screenHeightDp = 792;
        baseline.smallestScreenWidthDp = 360;
        baseline.densityDpi = 480;
        ViewportSourceSnapshot baselineSource = ViewportSourceSnapshot.displayInfo(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER,
                baseline.screenWidthDp, baseline.screenHeightDp, baseline.smallestScreenWidthDp,
                baseline.densityDpi, 1080, 2376);
        ViewportOverride.Result viewportResult = new ViewportOverride.Result(
                432, 950, 432, 400);
        VirtualDisplayState.publish(
                "com.example",
                targetSpec,
                baselineSource,
                viewportResult,
                new VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, routeGeneration);

        android.content.res.Configuration transformed = new android.content.res.Configuration();
        transformed.screenWidthDp = 432;
        transformed.screenHeightDp = 950;
        transformed.smallestScreenWidthDp = 432;
        transformed.densityDpi = 400;
        ViewportSourceSnapshot transformedSource = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_MANAGER, transformed, null);

        ViewportTargetResolution result = TargetViewportWidthResolver.resolve(
                store, "com.example", transformedSource);

        assertTrue(result.hasTarget());
        assertEquals(432, result.effectiveSmallestWidthDp);
    }

    @Test
    public void relativeScaleDoesNotReusePrePublishResolutionForSameConfiguration() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(120000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        long routeGeneration = installRoute(
                "com.example", targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot transformed = ViewportSourceSnapshot.systemDisplayInfo(
                432, 950, 432, 400, 1080, 2376);

        ViewportTargetResolution beforePublish = TargetViewportWidthResolver.resolve(
                store, "com.example", transformed);
        assertEquals(518, beforePublish.effectiveSmallestWidthDp);

        VirtualDisplayState.publish(
                "com.example",
                targetSpec,
                ViewportSourceSnapshot.systemDisplayInfo(
                        360, 792, 360, 480, 1080, 2376),
                new ViewportOverride.Result(432, 950, 432, 400),
                new VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, routeGeneration);

        ViewportTargetResolution afterPublish = TargetViewportWidthResolver.resolve(
                store, "com.example", transformed);
        assertEquals(432, afterPublish.effectiveSmallestWidthDp);
    }

    @Test
    public void relativeScaleReusesBaselineAcrossDisplayScopedResourceReads() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(120000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        installRoute("com.example", targetSpec, ViewportApplyMode.COMPAT, false);

        ViewportTargetResolution first = TargetViewportWidthResolver.resolve(
                store,
                "com.example",
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376));
        ViewportTargetResolution repeated = TargetViewportWidthResolver.resolve(
                store,
                "com.example",
                ViewportSourceSnapshot.systemDisplayInfo(432, 950, 432, 400, 1080, 2376));

        assertEquals(432, first.effectiveSmallestWidthDp);
        assertEquals(432, repeated.effectiveSmallestWidthDp);
        assertEquals("already-applied-relative-scale", repeated.reason);
    }

    @Test
    public void canonicalRelativeBaselineWinsOverACompoundingPublishedRecord() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(120000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        long routeGeneration = installRoute(
                "com.example", targetSpec, ViewportApplyMode.COMPAT, false);
        ViewportSourceSnapshot physical =
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376);
        ViewportTargetResolution first =
                TargetViewportWidthResolver.resolve(store, "com.example", physical);
        ViewportSourceSnapshot projected =
                ViewportSourceSnapshot.systemDisplayInfo(432, 950, 432, 480, 1080, 2376);
        VirtualDisplayState.publish(
                "com.example",
                targetSpec,
                projected,
                new ViewportOverride.Result(518, 1140, 518, 480),
                new VirtualDisplayOverride.Result(518, 1140, 518, 480, 1080, 2376),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, routeGeneration);

        ViewportTargetResolution repeated =
                TargetViewportWidthResolver.resolve(store, "com.example", projected);

        assertEquals(432, first.effectiveSmallestWidthDp);
        assertEquals(432, repeated.effectiveSmallestWidthDp);
        assertEquals("already-applied-relative-scale", repeated.reason);
    }

    @Test
    public void relativeScaleUsesCurrentVirtualDisplayForSystemResourceConfiguration() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(120000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        long routeGeneration = installRoute(
                "com.example", targetSpec, ViewportApplyMode.COMPAT, false);
        publishState(
                "com.example",
                targetSpec,
                new VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
                routeGeneration);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                432, 950, 432, 400, 0, 0);
        ViewportTargetResolution result = TargetViewportWidthResolver.resolve(
                store, "com.example", source);

        assertEquals(432, result.effectiveSmallestWidthDp);
    }

    /**
     * A window that already carries the display's dp values but a smaller pixel
     * rectangle is a window, not a display read. Taking the display shortcut for it
     * made the projection recompute a height from those window pixels.
     */
    @Test
    public void mixedPhysicalSourceDoesNotCompoundProjectedAppProcessConfiguration() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(110000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.COMPAT);
        installRoute("com.example", targetSpec, ViewportApplyMode.COMPAT, false);

        ViewportTargetResolution first = TargetViewportWidthResolver.resolve(
                store,
                "com.example",
                ViewportSourceSnapshot.systemDisplayInfo(
                        1080, 2376, 360, 480, 1080, 2376));
        android.content.res.Configuration projected = new android.content.res.Configuration();
        projected.screenWidthDp = 396;
        projected.screenHeightDp = 810;
        projected.smallestScreenWidthDp = 396;
        projected.densityDpi = 480;
        ViewportSourceSnapshot projectedSource = ViewportSourceSnapshot.fromConfiguration(
                ViewportSourceSnapshot.ORIGIN_RESOURCES_IMPL,
                projected,
                new android.util.DisplayMetrics());

        ViewportTargetResolution repeated = TargetViewportWidthResolver.resolve(
                store, "com.example", projectedSource);

        assertEquals(396, first.effectiveSmallestWidthDp);
        assertEquals(396, repeated.effectiveSmallestWidthDp);
    }

    @Test
    public void windowPixelsSmallerThanVirtualDisplayDoNotTakeDisplayShortcut() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(120000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.SYSTEM);
        store.setSystemServerHooksEnabled(true);
        long routeGeneration = installRoute(
                "com.example", targetSpec, ViewportApplyMode.SYSTEM, true);
        publishState(
                "com.example",
                targetSpec,
                new VirtualDisplayOverride.Result(432, 942, 432, 404, 1081, 2379),
                routeGeneration);
        // Same dp/density as the published display, but the content area is 171px shorter.
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                432, 942, 432, 404, 1080, 2208);
        ViewportTargetResolution result = TargetViewportWidthResolver.resolve(
                store, "com.example", source);

        assertNotEquals("current-virtual-display-target", result.reason);
    }

    @Test
    public void explicitSystemDoesNotDeriveCompatTargetWithoutSystemRecord() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(150000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.SYSTEM);
        installRoute("com.example", targetSpec, ViewportApplyMode.SYSTEM, true);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                411, 900, 411, 420, 1176, 2546);

        ViewportTargetResolution result =
                TargetViewportWidthResolver.resolve(store, "com.example", source);

        assertFalse(result.hasTarget());
        assertEquals("system-route-no-compat-fallback", result.reason);
    }

    @Test
    public void explicitSystemAbsoluteDpDoesNotDeriveCompatTargetWithoutSystemRecord() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.absoluteDp(300);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.SYSTEM);
        installRoute("com.example", targetSpec, ViewportApplyMode.SYSTEM, true);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                360, 792, 360, 480, 1080, 2376);

        ViewportTargetResolution result =
                TargetViewportWidthResolver.resolve(store, "com.example", source);

        assertFalse(result.hasTarget());
        assertEquals("system-route-no-compat-fallback", result.reason);
    }

    @Test
    public void autoSystemFallsBackToCompatForEmptyMarker() {
        DpisConfigStore store = new DpisConfigStore(new FakePrefs());
        ViewportTargetSpec targetSpec = ViewportTargetSpec.relativeScale(150000);
        store.setTargetViewportSpec("com.example", targetSpec);
        store.setTargetViewportApplyMode("com.example", ViewportApplyMode.AUTO);
        installRoute("com.example", targetSpec, ViewportApplyMode.AUTO, true);
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                411, 900, 411, 420, 1176, 2546);

        ViewportTargetResolution result =
                TargetViewportWidthResolver.resolve(store, "com.example", source);

        assertTrue(result.hasTarget());
        assertEquals(617, result.effectiveSmallestWidthDp);
        assertEquals("relative-scale", result.reason);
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

    private static void publishState(
            String packageName,
            ViewportTargetSpec targetSpec,
            VirtualDisplayOverride.Result result,
            long routeGeneration) {
        ViewportSourceSnapshot source = ViewportSourceSnapshot.systemDisplayInfo(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
                result.widthPx,
                result.heightPx);
        VirtualDisplayState.publish(
                packageName,
                targetSpec,
                source,
                new ViewportOverride.Result(
                        result.widthDp,
                        result.heightDp,
                        result.smallestWidthDp,
                        result.densityDpi),
                result,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                routeGeneration);
    }

}
