package com.dpis.module.viewport

import com.dpis.module.FakePrefs

import android.graphics.Point
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.Coordinator
import com.dpis.module.diagnostics.RuntimeEvents
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayPlan
import com.dpis.module.viewport.platform.display.DisplayHookInstaller
import com.dpis.module.viewport.platform.display.DisplayViewportFallback
import com.dpis.module.viewport.platform.display.DisplayViewportProjection
import com.dpis.module.viewport.state.VirtualDisplayState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Method

class VirtualDisplayOverrideTest {
    private var routeGeneration = 0L

    @Before
    fun setUp() {
        setTargetPackageName("com.max.xiaoheihe")
        setCurrentPackageResolver()
    }

    @After
    fun tearDown() {
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        DisplayHookInstaller.resetHotPathSamplerForTest()
        VirtualDisplayState.resetForHotReload()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        routeGeneration = 0L
        setTargetPackageName(null)
        DisplayHookInstaller.setTargetStoreForLegacy(null)
        clearCurrentPackageResolver()
    }

    @Test
    fun keepsWindowPixelSizeAtPhysicalBounds() {
        val result = requireNotNull(
            VirtualDisplayOverride.derive(360, 736, 360, 480, 1080, 2208, 300),
        )

        assertEquals(300, result.widthDp.toLong())
        assertEquals(613, result.heightDp.toLong())
        assertEquals(300, result.smallestWidthDp.toLong())
        assertEquals(576, result.densityDpi.toLong())
        assertEquals(1080, result.widthPx.toLong())
        assertEquals(2208, result.heightPx.toLong())
    }

    @Test
    fun appliesDisplayMetricsFromPackageScopedRecord() {
        publishTargetRecord()
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480

        DisplayHookInstaller.applyDisplayMetrics(metrics, "test")

        assertEquals(1080, metrics.widthPixels.toLong())
        assertEquals(2208, metrics.heightPixels.toLong())
        assertEquals(576, metrics.densityDpi.toLong())
    }

    @Test
    fun relativeDisplayMetricsRewritePhysicalDensityOnce() {
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec("com.max.xiaoheihe", ViewportTargetSpec.relativeScale(120000))
        store.setSystemServerHooksEnabled(true)
        DisplayHookInstaller.setTargetStoreForLegacy(store)
        // The Display fallback keys its derivation by the frozen route generation.
        installRoute(store, "com.max.xiaoheihe", ViewportApplyMode.SYSTEM)
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.scaledDensity = 3.0f

        DisplayHookInstaller.applyDisplayMetrics(metrics, "getRealMetrics")

        assertEquals(1080, metrics.widthPixels.toLong())
        assertEquals(2208, metrics.heightPixels.toLong())
        assertEquals(400, metrics.densityDpi.toLong())
    }

    @Test
    fun samePublishedDensityOnShortWindowStillRunsDisplayOverride() {
        val packageName = "com.max.xiaoheihe"
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        val store = DpisConfigStore(FakePrefs())
        store.setTargetViewportSpec(packageName, targetSpec)
        store.setSystemServerHooksEnabled(true)
        DisplayHookInstaller.setTargetStoreForLegacy(store)
        // An unresolved explicit SYSTEM route is the only one where the app-process
        // Display fallback still acts; it must exist before the marker is read.
        installRoute(store, packageName, ViewportApplyMode.SYSTEM)
        ViewportRuntimeMarkerBridge.publish(
            packageName,
            ViewportRuntimeMarkerBridge.createRecord(
                packageName,
                targetSpec,
                540,
                ViewportSourceSnapshot.systemDisplayInfo(379, 834, 379, 456, 1080, 2376),
                ViewportOverride.Result(540, 1188, 540, 320),
                ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
        RuntimeEvents.start(packageName, request())
        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2208
            densityDpi = 320
            density = 2.0f
            scaledDensity = 2.0f
        }

        DisplayHookInstaller.applyDisplayMetrics(metrics, "getMetrics")

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.any { event ->
                event.contains("route=viewport") &&
                        event.contains("stage=applied") &&
                        event.contains("display_metrics_override")
            },
        )
    }

    @Test
    fun displayMetricsOverrideRecordsViewportHotpathEvidence() {
        publishTargetRecord()
        RuntimeEvents.start("com.max.xiaoheihe", request())
        DisplayHookInstaller.resetHotPathSamplerForTest()
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480

        DisplayHookInstaller.applyDisplayMetrics(metrics, "diagnostic-test")

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.any { event ->
                event.contains("route=viewport") &&
                        event.contains("stage=applied") &&
                        event.contains("display_metrics_override")
            },
        )
    }


    @Test
    fun displayMetricsProbeEvidenceIsTimeRateLimited() {
        RuntimeEvents.start("com.max.xiaoheihe", request())
        DisplayHookInstaller.resetHotPathSamplerForTest()
        val metrics = DisplayMetrics()
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        metrics.densityDpi = 480

        repeat(50) {
            DisplayHookInstaller.applyDisplayMetrics(metrics, "diagnostic-count-test")
        }

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(events.any { event ->
            event.contains("route=viewport") &&
                    event.contains("stage=probe") &&
                    event.contains("display_metrics_override") &&
                    event.contains("hitCount=1")
        })
        assertTrue(events.none { event -> event.contains("hitCount=50") })
    }

    @Test
    fun realMetricsRestoreDisplayPixelsAndAlignScaledDensity() {
        publishRelativeDisplay()
        val metrics = displayMetrics(1080, 2376, 400, 3.0f)

        DisplayHookInstaller.applyDisplayMetrics(metrics, "getRealMetrics")

        assertEquals(1080, metrics.widthPixels.toLong())
        assertEquals(2376, metrics.heightPixels.toLong())
        assertEquals(400, metrics.densityDpi.toLong())
        assertEquals(2.5f, metrics.density, 0.001f)
        assertEquals(2.5f, metrics.scaledDensity, 0.001f)
    }

    @Test
    fun autoWithoutSystemHooksLeavesDisplayUntouched() {
        publishTargetRecord(ViewportApplyMode.AUTO, systemHooksEnabled = false)
        val metrics = displayMetrics(10, 10, 480, 3.0f)

        DisplayHookInstaller.applyDisplayMetrics(metrics, "getMetrics")

        assertEquals(10, metrics.widthPixels.toLong())
        assertEquals(10, metrics.heightPixels.toLong())
        assertEquals(480, metrics.densityDpi.toLong())
        assertEquals(3.0f, metrics.density, 0.001f)
    }

    @Test
    fun compatLegacyFallbackDoesNotDeriveFromAnUnknownDisplayCallback() {
        publishTargetRecord(ViewportApplyMode.COMPAT)
        val metrics = displayMetrics(10, 10, 480, 3.0f)

        DisplayHookInstaller.applyDisplayMetrics(metrics, "getMetrics")

        assertEquals(10, metrics.widthPixels.toLong())
        assertEquals(10, metrics.heightPixels.toLong())
        assertEquals(480, metrics.densityDpi.toLong())
        assertEquals(3.0f, metrics.density, 0.001f)

        val realMetrics = displayMetrics(1080, 2376, 480, 3.0f)
        DisplayHookInstaller.applyDisplayMetrics(realMetrics, "getRealMetrics")

        assertEquals(1080, realMetrics.widthPixels.toLong())
        assertEquals(2376, realMetrics.heightPixels.toLong())
        assertEquals(480, realMetrics.densityDpi.toLong())

        val point = Point()
        point.x = 10
        point.y = 10
        DisplayHookInstaller.applyPoint(point, "getSize")
        assertEquals(10, point.x.toLong())
        assertEquals(10, point.y.toLong())

        val displayInfo = CallbackDisplayInfo()
        DisplayHookInstaller.applyDisplayInfo(displayInfo, "getDisplayInfo")
        assertEquals(480, displayInfo.logicalDensityDpi.toLong())
        assertEquals(1080, displayInfo.logicalWidth.toLong())
        assertEquals(2376, displayInfo.logicalHeight.toLong())
        assertEquals(1080, displayInfo.appWidth.toLong())
        assertEquals(2208, displayInfo.appHeight.toLong())
    }

    @Test
    fun compatDisplayDensityUsesSettledTargetAndPreservesPhysicalGeometry() {
        publishTargetRecord(ViewportApplyMode.COMPAT)
        val metrics = displayMetrics(1080, 2376, 480, 3.0f)

        assertEquals(
            true,
            DisplayHookInstaller.applyCompatDisplayDensityForTest(
                metrics,
                VirtualDisplayOverride.Result(300, 613, 300, 576, 1080, 2208),
                0,
            ),
        )
        assertEquals(1080, metrics.widthPixels.toLong())
        assertEquals(2376, metrics.heightPixels.toLong())
        assertEquals(576, metrics.densityDpi.toLong())
        assertEquals(3.6f, metrics.density, 0.001f)
        assertEquals(3.6f, metrics.scaledDensity, 0.001f)

        val secondary = displayMetrics(1080, 2376, 480, 3.0f)
        assertEquals(
            false,
            DisplayHookInstaller.applyCompatDisplayDensityForTest(
                secondary,
                VirtualDisplayOverride.Result(300, 613, 300, 576, 1080, 2208),
                1,
            ),
        )
        assertEquals(480, secondary.densityDpi.toLong())

        val displayInfo = CallbackDisplayInfo()
        assertEquals(
            true,
            DisplayHookInstaller.applyCompatDisplayInfoDensityForTest(
                displayInfo,
                VirtualDisplayOverride.Result(300, 613, 300, 576, 1080, 2208),
                0,
            ),
        )
        assertEquals(576, displayInfo.logicalDensityDpi.toLong())
        assertEquals(1080, displayInfo.logicalWidth.toLong())
        assertEquals(2376, displayInfo.logicalHeight.toLong())
        assertEquals(1080, displayInfo.appWidth.toLong())
        assertEquals(2208, displayInfo.appHeight.toLong())
    }

    @Test
    fun compatDefaultDisplayDensityUsesSettledTargetAndKeepsPhysicalGeometry() {
        publishTargetRecord(ViewportApplyMode.COMPAT)
        val metrics = displayMetrics(1080, 2376, 480, 3.0f)
        val target = VirtualDisplayOverride.Result(300, 613, 300, 576, 1080, 2208)

        assertEquals(
            true,
            DisplayHookInstaller.applyCompatDisplayDensityForTest(metrics, target, 0),
        )
        assertEquals(1080, metrics.widthPixels.toLong())
        assertEquals(2376, metrics.heightPixels.toLong())
        assertEquals(576, metrics.densityDpi.toLong())
        assertEquals(3.6f, metrics.density, 0.001f)
        assertEquals(3.6f, metrics.scaledDensity, 0.001f)

        val secondaryMetrics = displayMetrics(1080, 2376, 480, 3.0f)
        assertEquals(
            false,
            DisplayHookInstaller.applyCompatDisplayDensityForTest(secondaryMetrics, target, 1),
        )
        assertEquals(480, secondaryMetrics.densityDpi.toLong())

        val displayInfo = CallbackDisplayInfo()
        assertEquals(
            true,
            DisplayHookInstaller.applyCompatDisplayInfoDensityForTest(displayInfo, target, 0),
        )
        assertEquals(576, displayInfo.logicalDensityDpi.toLong())
        assertEquals(1080, displayInfo.logicalWidth.toLong())
        assertEquals(2376, displayInfo.logicalHeight.toLong())
        assertEquals(1080, displayInfo.appWidth.toLong())
        assertEquals(2208, displayInfo.appHeight.toLong())
    }

    @Test
    fun realSizeKeepsPhysicalDisplayPixelsWhenWindowRecordIsCached() {
        publishTargetRecord()
        val point = Point()
        point.x = 1080
        point.y = 2376

        DisplayHookInstaller.applyPoint(point, "getRealSize")

        assertEquals(1080, point.x.toLong())
        assertEquals(2376, point.y.toLong())
    }

    @Test
    fun appMetricsKeepWindowPixelsAndAlignScaledDensity() {
        publishRelativeDisplay()
        val metrics = displayMetrics(1080, 1600, 400, 3.0f)

        DisplayHookInstaller.applyDisplayMetrics(metrics, "getMetrics")

        assertEquals(1080, metrics.widthPixels.toLong())
        assertEquals(1600, metrics.heightPixels.toLong())
        assertEquals(400, metrics.densityDpi.toLong())
        assertEquals(2.5f, metrics.density, 0.001f)
        assertEquals(2.5f, metrics.scaledDensity, 0.001f)
    }

    @Test
    fun windowMetricsKeepOwnPixelsAndUseDisplayDensity() {
        publishTargetRecord()
        val metrics = displayMetrics(1080, 1600, 480, 3.0f)

        DisplayHookInstaller.applyDisplayMetrics(metrics, "getMetrics")

        assertEquals(1080, metrics.widthPixels.toLong())
        assertEquals(1600, metrics.heightPixels.toLong())
        assertEquals(576, metrics.densityDpi.toLong())
    }

    @Test
    fun windowPointKeepsOwnSize() {
        publishTargetRecord()
        val point = Point()
        point.x = 900
        point.y = 1400

        DisplayHookInstaller.applyPoint(point, "getSize")

        assertEquals(900, point.x.toLong())
        assertEquals(1400, point.y.toLong())
    }

    @Test
    fun appliesPointFromPackageScopedRecord() {
        publishTargetRecord()
        val point = Point()
        point.x = 1
        point.y = 2

        DisplayHookInstaller.applyPoint(point, "test")

        assertEquals(1080, point.x.toLong())
        assertEquals(2208, point.y.toLong())
    }

    @Test
    fun keepsDensityStableAcrossOrientationForSameShortSideTarget() {
        val portrait = requireNotNull(
            VirtualDisplayOverride.derive(412, 915, 412, 420, 1080, 2400, 360),
        )
        val landscape = requireNotNull(
            VirtualDisplayOverride.derive(915, 412, 412, 420, 2400, 1080, 360),
        )

        assertEquals(481, portrait.densityDpi.toLong())
        assertEquals(481, landscape.densityDpi.toLong())
        assertEquals(360, portrait.widthDp.toLong())
        assertEquals(800, landscape.widthDp.toLong())
        assertEquals(360, landscape.heightDp.toLong())
    }

    @Test
    fun targetMatchingSmallestWidthKeepsDisplayEnvironmentIdentity() {
        val result = requireNotNull(
            VirtualDisplayOverride.derive(393, 800, 360, 480, 1080, 2208, 360),
        )

        assertEquals(393, result.widthDp.toLong())
        assertEquals(800, result.heightDp.toLong())
        assertEquals(360, result.smallestWidthDp.toLong())
        assertEquals(480, result.densityDpi.toLong())
        assertEquals(1080, result.widthPx.toLong())
        assertEquals(2208, result.heightPx.toLong())
    }

    @Test
    fun absolutePhysicalPixelPlanIgnoresDriftedSourceDensity() {
        val result = requireNotNull(
            VirtualDisplayPlan.deriveAbsoluteResultFromPhysicalPixels(
                360,
                736,
                360,
                1080,
                2208,
                500,
            ),
        )

        assertEquals(500, result.widthDp.toLong())
        assertEquals(1022, result.heightDp.toLong())
        assertEquals(500, result.smallestWidthDp.toLong())
        assertEquals(346, result.densityDpi.toLong())
        assertEquals(1080, result.widthPx.toLong())
        assertEquals(2208, result.heightPx.toLong())
    }

    private fun displayMetrics(
        width: Int,
        height: Int,
        densityDpi: Int,
        density: Float,
    ): DisplayMetrics {
        val metrics = DisplayMetrics()
        metrics.widthPixels = width
        metrics.heightPixels = height
        metrics.densityDpi = densityDpi
        metrics.density = density
        metrics.scaledDensity = density
        return metrics
    }

    private fun setTargetPackageName(packageName: String?) {
        DisplayViewportProjection.setTargetPackageName(packageName)
    }

    private fun setCurrentPackageResolver() {
        try {
            val method: Method = VirtualDisplayOverrideTest::class.java.getDeclaredMethod(
                "testCurrentPackageName",
            )
            method.isAccessible = true
            val resolverField = DisplayViewportFallback::class.java.getDeclaredField(
                "currentPackageNameMethod",
            )
            resolverField.isAccessible = true
            resolverField.set(null, method)
            val unavailableField = DisplayViewportFallback::class.java.getDeclaredField(
                "currentPackageNameUnavailable",
            )
            unavailableField.isAccessible = true
            unavailableField.setBoolean(null, false)
        } catch (exception: ReflectiveOperationException) {
            throw AssertionError(exception)
        }
    }

    private fun clearCurrentPackageResolver() {
        try {
            val resolverField = DisplayViewportFallback::class.java.getDeclaredField(
                "currentPackageNameMethod",
            )
            resolverField.isAccessible = true
            resolverField.set(null, null)
            val unavailableField = DisplayViewportFallback::class.java.getDeclaredField(
                "currentPackageNameUnavailable",
            )
            unavailableField.isAccessible = true
            unavailableField.setBoolean(null, false)
        } catch (exception: ReflectiveOperationException) {
            throw AssertionError(exception)
        }
    }

    private fun publishRelativeDisplay() {
        val store = DpisConfigStore(FakePrefs())
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        store.setTargetViewportSpec("com.max.xiaoheihe", targetSpec)
        store.setSystemServerHooksEnabled(true)
        DisplayHookInstaller.setTargetStoreForLegacy(store)
        installRoute(store, "com.max.xiaoheihe")
        VirtualDisplayState.publish(
            "com.max.xiaoheihe",
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
            ViewportOverride.Result(432, 950, 432, 400),
            VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            routeGeneration,
        )
        ViewportRuntimeMarkerBridge.publish(
            "com.max.xiaoheihe",
            ViewportRuntimeMarkerBridge.createRecord(
                "com.max.xiaoheihe",
                targetSpec,
                432,
                ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376),
                ViewportOverride.Result(432, 950, 432, 400),
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                RuntimeClock.crossProcessMarkerMillis(),
            ),
        )
    }
    private fun publishTargetRecord(
        applyMode: String? = null,
        systemHooksEnabled: Boolean = true,
    ) {
        val store = DpisConfigStore(FakePrefs())
        val targetSpec = ViewportTargetSpec.absoluteDp(300)
        store.setTargetViewportSpec("com.max.xiaoheihe", targetSpec)
        store.setSystemServerHooksEnabled(systemHooksEnabled)
        if (applyMode != null) {
            store.setTargetViewportApplyMode("com.max.xiaoheihe", applyMode)
        }
        DisplayHookInstaller.setTargetStoreForLegacy(store)
        installRoute(
            store,
            "com.max.xiaoheihe",
            applyMode ?: store.getTargetViewportApplyMode("com.max.xiaoheihe")
            ?: ViewportApplyMode.SYSTEM,
        )
        VirtualDisplayState.publish(
            "com.max.xiaoheihe",
            targetSpec,
            ViewportSourceSnapshot.systemDisplayInfo(360, 736, 360, 480, 1080, 2208),
            ViewportOverride.Result(300, 613, 300, 576),
            VirtualDisplayOverride.Result(300, 613, 300, 576, 1080, 2208),
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            routeGeneration,
        )
    }

    private fun request(): Coordinator.Request {
        return Coordinator.Request(
            "com.max.xiaoheihe",
            "Xiaoheihe",
            "1.2.3",
            true,
            true,
            true,
            false,
            ViewportTargetSpec.absoluteDp(300),
            ViewportApplyMode.COMPAT,
            100,
            FontApplyMode.OFF,
            null,
            null,
            null,
        )
    }

    private class CallbackDisplayInfo {
        @JvmField
        var logicalDensityDpi: Int = 480
        @JvmField
        var logicalWidth: Int = 1080
        @JvmField
        var logicalHeight: Int = 2376
        @JvmField
        var appWidth: Int = 1080
        @JvmField
        var appHeight: Int = 2208
    }

    /**
     * Freezes the process route the Display hooks read before publishing a record.
     *
     * `VirtualDisplayReuse`, `DisplayViewportFallback` and `DisplayViewportProjection`
     * all key their record lookups by the installed route's generation and target spec,
     * so publishing under a different generation is a no-op for them.
     *
     * These tests drive the legacy app-process Display path directly, which only runs
     * for an explicit SYSTEM route that is still waiting for system ownership. A COMPAT
     * or AUTO-fallback route owns the callback earlier and never reaches it.
     */
    private fun installRoute(
        store: DpisConfigStore,
        packageName: String,
        requestedViewportMode: String = ViewportApplyMode.SYSTEM,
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

    companion object {
        @JvmStatic
        private fun testCurrentPackageName(): String = "com.max.xiaoheihe"
    }
}
