package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.FakePrefs

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHookInstaller
import io.github.kwensiu.dpis.viewport.platform.display.DisplayViewportFallback
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayHookInstallerTest {
    @After
    fun tearDown() {
        VirtualDisplayState.resetForHotReload()
        ViewportRuntimeMarkerBridge.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        DisplayHookInstaller.resetForHotReload()
    }

    @Test
    fun enablesDisplayOverrideForConfiguredPackage() {
        assertEquals(
            true,
            DisplayHookInstaller.shouldApplyOverrideForPackage(
                "com.max.xiaoheihe",
                "com.max.xiaoheihe"
            ),
        )
    }

    @Test
    fun skipsDisplayOverrideForMissingPackage() {
        assertEquals(
            false,
            DisplayHookInstaller.shouldApplyOverrideForPackage(null, "com.max.xiaoheihe")
        )
    }

    @Test
    fun skipsDisplayOverrideForDifferentCurrentPackage() {
        assertEquals(
            false,
            DisplayHookInstaller.shouldApplyOverrideForPackage(
                "com.max.xiaoheihe",
                "com.example.other"
            ),
        )
    }

    @Test
    fun skipsDisplayOverrideForBlankTargetPackage() {
        assertEquals(
            false,
            DisplayHookInstaller.shouldApplyOverrideForPackage("  ", "com.max.xiaoheihe")
        )
    }

    @Test
    fun skipsWhenCurrentPackageCannotBeResolved() {
        assertEquals(
            false,
            DisplayHookInstaller.shouldApplyOverrideForPackage("com.max.xiaoheihe", null)
        )
    }

    @Test
    fun legacyCanInitializeDisplayTarget() {
        DisplayHookInstaller.setTargetPackageNameForLegacy("com.max.xiaoheihe")
        DisplayHookInstaller.setTargetStoreForLegacy(DpisConfigStore(FakePrefs()))
        setCurrentPackageResolver()

        assertEquals(true, DisplayHookInstaller.shouldApplyOverrideForPackage("com.max.xiaoheihe"))

        DisplayHookInstaller.setTargetPackageNameForLegacy(null)
        DisplayHookInstaller.setTargetStoreForLegacy(null)
        clearCurrentPackageResolver()
    }

    @Test
    fun skipsGlobalDisplayStateWithoutPackageScopedRecord() {
        val store = DpisConfigStore(FakePrefs())
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        store.setTargetViewportSpec("com.tencent.mm", targetSpec)
        installRoute("com.tencent.mm", targetSpec)
        publishDisplay(
            "com.other.package",
            targetSpec,
            VirtualDisplayOverride.Result(900, 1800, 900, 240, 1080, 2160),
        )

        assertNull(
            DisplayHookInstaller.resolvePackageScopedOverrideForTest(
                "com.tencent.mm",
                store
            )
        )

        VirtualDisplayState.resetForHotReload()
    }

    @Test
    fun usesPackageScopedDisplayRecordForCurrentTarget() {
        val store = DpisConfigStore(FakePrefs())
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        store.setTargetViewportSpec("com.tencent.mm", targetSpec)
        val source = ViewportSourceSnapshot.systemDisplayInfo(360, 736, 360, 480, 1080, 2208)
        val virtualDisplay = VirtualDisplayOverride.Result(540, 1104, 540, 320, 1080, 2208)
        val routeGeneration = installRoute("com.tencent.mm", targetSpec)

        VirtualDisplayState.publish(
            "com.tencent.mm",
            targetSpec,
            source,
            ViewportOverride.Result(540, 1104, 540, 320),
            virtualDisplay,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            routeGeneration,
        )

        assertEquals(
            320,
            DisplayHookInstaller.resolvePackageScopedOverrideForTest(
                "com.tencent.mm",
                store
            )!!.densityDpi,
        )

        VirtualDisplayState.resetForHotReload()
    }

    @Test
    fun completeMarkerWinsOverStaleDisplayRecord() {
        val packageName = "com.example.display-marker-boundary"
        val store = DpisConfigStore(FakePrefs())
        val targetSpec = ViewportTargetSpec.relativeScale(120000)
        store.setTargetViewportSpec(packageName, targetSpec)
        publishDisplay(
            packageName,
            targetSpec,
            VirtualDisplayOverride.Result(518, 1139, 518, 334, 1080, 2376),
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

        val result = DisplayHookInstaller.resolvePackageScopedOverrideForTest(packageName, store)

        assertNotNull(result)
        assertEquals(432, result!!.smallestWidthDp)
        assertEquals(400, result.densityDpi)
        assertEquals(1080, result.widthPx)
        assertEquals(2376, result.heightPx)
        VirtualDisplayState.resetForHotReload()
    }

    @Test
    fun usesPackageScopedDisplayRecordForWebApkOwner() {
        val store = DpisConfigStore(FakePrefs())
        val packageName = "org.chromium.webapk.ac19cf34f94565db5_v2"
        val targetSpec = ViewportTargetSpec.relativeScale(150000)
        store.setTargetDpisEnabled(packageName, true)
        store.setTargetViewportSpec(packageName, targetSpec)
        val source = ViewportSourceSnapshot.systemDisplayInfo(360, 792, 360, 480, 1080, 2376)
        val virtualDisplay = VirtualDisplayOverride.Result(540, 1188, 540, 320, 1080, 2376)
        val routeGeneration = installRoute(packageName, targetSpec)

        VirtualDisplayState.publish(
            packageName,
            targetSpec,
            source,
            ViewportOverride.Result(540, 1188, 540, 320),
            virtualDisplay,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            routeGeneration,
        )

        assertEquals(
            320,
            DisplayHookInstaller.resolvePackageScopedOverrideForTest(
                packageName,
                store
            )!!.densityDpi,
        )

        VirtualDisplayState.resetForHotReload()
    }

    private fun setCurrentPackageResolver() {
        try {
            val method =
                DisplayHookInstallerTest::class.java.getDeclaredMethod("testCurrentPackageName")
            method.isAccessible = true
            val resolverField =
                DisplayViewportFallback::class.java.getDeclaredField("currentPackageNameMethod")
            resolverField.isAccessible = true
            resolverField.set(DisplayViewportFallback, method)
            val unavailableField =
                DisplayViewportFallback::class.java.getDeclaredField("currentPackageNameUnavailable")
            unavailableField.isAccessible = true
            unavailableField.setBoolean(DisplayViewportFallback, false)
        } catch (e: ReflectiveOperationException) {
            throw AssertionError(e)
        }
    }

    private fun clearCurrentPackageResolver() {
        try {
            val resolverField =
                DisplayViewportFallback::class.java.getDeclaredField("currentPackageNameMethod")
            resolverField.isAccessible = true
            resolverField.set(DisplayViewportFallback, null)
            val unavailableField =
                DisplayViewportFallback::class.java.getDeclaredField("currentPackageNameUnavailable")
            unavailableField.isAccessible = true
            unavailableField.setBoolean(DisplayViewportFallback, false)
        } catch (e: ReflectiveOperationException) {
            throw AssertionError(e)
        }
    }

    private fun publishDisplay(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        result: VirtualDisplayOverride.Result,
    ) {
        val routeGeneration = installRoute(packageName, targetSpec)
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

    private fun installRoute(packageName: String, targetSpec: ViewportTargetSpec): Long =
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            targetSpec,
            ViewportApplyMode.COMPAT,
            null,
            null,
            true,
            false,
        )!!.generation

    companion object {
        @JvmStatic
        private fun testCurrentPackageName(): String = "com.max.xiaoheihe"
    }
}
