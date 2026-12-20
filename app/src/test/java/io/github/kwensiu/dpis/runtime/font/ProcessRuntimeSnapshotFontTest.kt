package io.github.kwensiu.dpis.runtime.font

import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessRuntimeSnapshotFontTest {
    private val packageName = "com.example.font.snapshot"

    @After
    fun tearDown() {
        ResourcesFontScheduler.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @Test
    fun resourcesResolutionUsesProcessSnapshotAfterStoreChanges() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetFontScalePercent(packageName, 150)
            it.setTargetFontApplyMode(packageName, "field_rewrite")
        }
        ProcessRuntimeSnapshotRegistry.installFontOnly(packageName, 110, "system_emulation")

        store.setTargetFontScalePercent(packageName, 150)
        store.setTargetFontApplyMode(packageName, "field_rewrite")

        val result = FontScaleOverride.resolveForResources(
            null,
            store,
            packageName,
            1.0f,
        )

        assertEquals(1.1f, result.effective, 0.0001f)
        assertEquals(110, result.targetPercent)
        assertTrue(result.changed)
    }

    @Test
    fun disabledSnapshotLeavesIncomingFontScaleUntouched() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetFontScalePercent(packageName, 150)
            it.setTargetFontApplyMode(packageName, "system_emulation")
        }
        ProcessRuntimeSnapshotRegistry.installFontOnly(packageName, 150, "off")

        val result = FontScaleOverride.resolveForResources(
            null,
            store,
            packageName,
            1.1f,
        )

        assertEquals(1.1f, result.effective, 0.0001f)
        assertFalse(result.changed)
        assertEquals(0f, FontScaleOverride.targetFactorForResources(store, packageName), 0.0001f)
        assertEquals(
            0f,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)!!.font.targetFactor,
            0.0001f,
        )
    }

    @Test
    fun ownerScopedResolutionReusesResultUntilSchedulerStateChanges() {
        val owner = Any()
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            ViewportTargetSpec.off(),
            ViewportApplyMode.OFF,
            110,
            "system_emulation",
            viewportEnabled = false,
            systemHooksEnabled = false,
        )
        val store = DpisConfigStore(FakePrefs())

        val first = FontScaleOverride.resolveForResourcesWithOwnerReuse(
            owner, store, packageName, 1.0f,
        )
        val cached = FontScaleOverride.resolveForResourcesWithOwnerReuse(
            owner, store, packageName, 1.0f,
        )

        assertTrue(first === cached)
        assertEquals(1.1f, cached.effective, 0.0001f)
    }

    @Test
    fun observedBaseToTargetTransitionInvalidatesOwnerResolutionCache() {
        val owner = Any()
        ProcessRuntimeSnapshotRegistry.installLegacy(
            packageName,
            ViewportTargetSpec.off(),
            ViewportApplyMode.OFF,
            110,
            "system_emulation",
            viewportEnabled = false,
            systemHooksEnabled = false,
        )
        val store = DpisConfigStore(FakePrefs())

        val base = FontScaleOverride.resolveForResourcesWithOwnerReuse(
            owner, store, packageName, 1.0f,
        )
        val transitioned = FontScaleOverride.resolveForResourcesWithOwnerReuse(
            owner, store, packageName, 1.1f,
        )
        val stable = FontScaleOverride.resolveForResourcesWithOwnerReuse(
            owner, store, packageName, 1.1f,
        )

        assertTrue(base !== transitioned)
        assertTrue(transitioned === stable)
        assertEquals(1.1f, transitioned.effective, 0.0001f)
        assertEquals(1.1f, transitioned.original, 0.0001f)
        assertTrue(ResourcesFontScheduler.isPackageSuppressed(packageName, 1.1f))
    }

    @Test
    fun newRouteGenerationInvalidatesOwnerResolutionCache() {
        val owner = Any()
        val store = DpisConfigStore(FakePrefs())
        ProcessRuntimeSnapshotRegistry.installFontOnly(packageName, 110, "system_emulation")
        val first = FontScaleOverride.resolveForResourcesWithOwnerReuse(
            owner, store, packageName, 1.0f,
        )
        ProcessRuntimeSnapshotRegistry.installFontOnly(packageName, 120, "system_emulation")
        val changed = FontScaleOverride.resolveForResourcesWithOwnerReuse(
            owner, store, packageName, 1.0f,
        )

        assertTrue(first !== changed)
        assertEquals(1.2f, changed.effective, 0.0001f)
    }

    @Test
    fun ordinaryOwnerResolutionDoesNotPublishOwnerReuseReceipt() {
        val owner = Any()
        val store = DpisConfigStore(FakePrefs())
        val route = ProcessRuntimeSnapshotRegistry.installFontOnly(
            packageName, 110, "system_emulation",
        )!!

        val ordinary = FontScaleOverride.resolveForResources(owner, store, packageName, 1.0f)

        assertNull(
            ResourcesFontScheduler.cachedResolution(
                owner, packageName, route.generation, 1.0f, 1.1f,
            ),
        )
        val optedIn = FontScaleOverride.resolveForResourcesWithOwnerReuse(
            owner, store, packageName, 1.0f,
        )
        val cached = ResourcesFontScheduler.cachedResolution(
            owner, packageName, route.generation, 1.0f, 1.1f,
        )

        assertTrue(ordinary === optedIn)
        assertTrue(optedIn === cached)
    }

    @Test
    fun stateTransitionBeforeReceiptPublicationDoesNotCacheResult() {
        val owner = Any()
        val route = ProcessRuntimeSnapshotRegistry.installFontOnly(
            packageName, 110, "system_emulation",
        )!!
        val expectedVersion = ResourcesFontScheduler.stateVersion()
        val result = FontScaleOverride.Result(1.0f, 1.1f, 110, true)

        ResourcesFontScheduler.observeResourcesFontScale(owner, packageName, 1.0f, 1.1f)
        ResourcesFontScheduler.rememberResolution(
            owner,
            packageName,
            route.generation,
            1.0f,
            1.1f,
            expectedVersion,
            result,
        )

        assertNull(
            ResourcesFontScheduler.cachedResolution(
                owner, packageName, route.generation, 1.0f, 1.1f,
            ),
        )
    }

}

