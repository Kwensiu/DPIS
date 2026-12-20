package io.github.kwensiu.dpis.runtime.hyperos

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.SourceSmokeTestPaths
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperOsNativeProxyRefreshCoordinatorTest {
    @Test
    fun coordinatorDocumentsDormantAutomaticRefreshState() {
        val source = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/runtime/hyperos/HyperOsNativeProxyRefreshCoordinator.kt",
        )

        assertTrue(source.contains("Dormant helper"))
        assertTrue(source.contains("automatic startup/package-update proxy refresh is intentionally disabled"))
        assertTrue(source.contains("do not wire it"))
    }

    @Test
    fun refreshesOnlyEnabledConfiguredFontTargetsWhenHookEnabled() {
        val store = DpisConfigStore(FakePrefs())
        assertTrue(store.setFlutterFontHookEnabled(true))
        assertTrue(store.setHyperOsFlutterFontHookEnabled(true))
        assertTrue(store.setTargetFontScalePercent("com.miui.gallery", 180))
        assertTrue(store.setTargetFontApplyMode("com.miui.gallery", FontApplyMode.SYSTEM_EMULATION))
        assertTrue(store.setTargetFontScalePercent("com.miui.weather2", 200))
        assertTrue(store.setTargetFontApplyMode("com.miui.weather2", FontApplyMode.FIELD_REWRITE))
        assertTrue(store.setTargetViewportWidthDp("com.example.viewport", 500))
        assertTrue(store.setTargetFontScalePercent("com.example.disabled", 160))
        assertTrue(store.setTargetFontApplyMode("com.example.disabled", FontApplyMode.FIELD_REWRITE))
        assertTrue(store.setTargetDpisEnabled("com.example.disabled", false))

        val packages = HyperOsNativeProxyRefreshCoordinator.collectRefreshPackagesForTest(store)

        assertTrue(packages.contains("com.miui.gallery"))
        assertTrue(packages.contains("com.miui.weather2"))
        assertFalse(packages.contains("com.example.viewport"))
        assertFalse(packages.contains("com.example.disabled"))
    }

    @Test
    fun refreshSkipsWhenHookDisabled() {
        val store = DpisConfigStore(FakePrefs())
        assertTrue(store.setFlutterFontHookEnabled(true))
        assertTrue(store.setTargetFontScalePercent("com.miui.gallery", 180))
        assertTrue(store.setTargetFontApplyMode("com.miui.gallery", FontApplyMode.SYSTEM_EMULATION))

        assertTrue(HyperOsNativeProxyRefreshCoordinator.collectRefreshPackagesForTest(store).isEmpty())
    }

    @Test
    fun refreshSkipsWhenFlutterMasterSwitchDisabled() {
        val store = DpisConfigStore(FakePrefs())
        assertTrue(store.setFlutterFontHookEnabled(false))
        assertTrue(store.setHyperOsFlutterFontHookEnabled(true))
        assertTrue(store.setTargetFontScalePercent("com.miui.gallery", 180))
        assertTrue(store.setTargetFontApplyMode("com.miui.gallery", FontApplyMode.SYSTEM_EMULATION))

        assertTrue(HyperOsNativeProxyRefreshCoordinator.collectRefreshPackagesForTest(store).isEmpty())
    }
}
