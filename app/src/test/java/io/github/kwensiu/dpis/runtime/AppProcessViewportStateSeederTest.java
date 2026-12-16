package io.github.kwensiu.dpis.runtime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.content.res.Configuration;
import android.util.DisplayMetrics;

import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection;
import io.github.kwensiu.dpis.viewport.AppProcessViewportStateSeeder;
import io.github.kwensiu.dpis.viewport.ViewportApplyMode;
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord;
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec;
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState;

import org.junit.After;
import org.junit.Test;

public class AppProcessViewportStateSeederTest {
    private static final String PACKAGE_NAME = "com.example.app";

    @Test
    public void seedsAbsoluteDisplayBaselineFromPhysicalMetrics() {
        Configuration config = new Configuration();
        config.screenWidthDp = 360;
        config.screenHeightDp = 792;
        config.smallestScreenWidthDp = 360;
        config.densityDpi = 480;
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.widthPixels = 1080;
        metrics.heightPixels = 2376;
        metrics.densityDpi = 480;

        ViewportRuntimeRecord record = AppProcessViewportStateSeeder.seedDisplayBaseline(
                PACKAGE_NAME,
                ViewportTargetSpec.absoluteDp(300),
                ViewportApplyMode.SYSTEM,
                true,
                config,
                metrics,
                1L);

        assertNotNull(record);
        assertEquals(300, record.viewportResult.widthDp);
        assertEquals(660, record.viewportResult.heightDp);
        assertEquals(300, record.viewportResult.smallestWidthDp);
        assertEquals(576, record.viewportResult.densityDpi);
        assertEquals(ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, record.provenance);
    }

    @Test
    public void seedsRelativeScaleDisplayBaselineFromPhysicalMetrics() {
        Configuration config = new Configuration();
        config.screenWidthDp = 360;
        config.screenHeightDp = 792;
        config.smallestScreenWidthDp = 360;
        config.densityDpi = 480;
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.widthPixels = 1080;
        metrics.heightPixels = 2376;
        metrics.densityDpi = 480;

        ViewportRuntimeRecord record = AppProcessViewportStateSeeder.seedDisplayBaseline(
                PACKAGE_NAME,
                ViewportTargetSpec.relativeScale(150000),
                ViewportApplyMode.SYSTEM,
                true,
                config,
                metrics,
                1L);

        assertNotNull(record);
        assertEquals(540, record.viewportResult.widthDp);
        assertEquals(1188, record.viewportResult.heightDp);
        assertEquals(540, record.viewportResult.smallestWidthDp);
        assertEquals(320, record.viewportResult.densityDpi);
        assertEquals(ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, record.provenance);
    }

    @Test
    public void doesNotCompoundRelativeScaleWhenResourcesAlreadyCarryTarget() {
        Configuration config = new Configuration();
        config.screenWidthDp = 396;
        config.screenHeightDp = 810;
        config.smallestScreenWidthDp = 396;
        config.densityDpi = 480;
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.widthPixels = 1080;
        metrics.heightPixels = 2208;
        metrics.densityDpi = 436;

        ViewportRuntimeRecord record = AppProcessViewportStateSeeder.seedDisplayBaseline(
                "com.example.projected",
                ViewportTargetSpec.relativeScale(110000),
                ViewportApplyMode.COMPAT,
                true,
                config,
                metrics,
                1L);

        assertNotNull(record);
        assertEquals(396, record.viewportResult.widthDp);
        assertEquals(810, record.viewportResult.heightDp);
        assertEquals(396, record.viewportResult.smallestWidthDp);
        assertEquals(436, record.viewportResult.densityDpi);
    }

    @After
    public void tearDown() {
        AppProcessDensityProjection.resetForTest();
        VirtualDisplayState.resetForHotReload();
    }

    @Test
    public void ignoresRelativeScaleTargetsWithoutSourceSmallestWidth() {
        Configuration config = new Configuration();
        DisplayMetrics metrics = new DisplayMetrics();

        ViewportRuntimeRecord record = AppProcessViewportStateSeeder.seedDisplayBaseline(
                PACKAGE_NAME,
                ViewportTargetSpec.relativeScale(120000),
                ViewportApplyMode.SYSTEM,
                true,
                config,
                metrics,
                1L);

        assertNull(record);
    }
}

