package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VirtualDisplayReuseTest {
    private var routeGeneration = 0L

    @After
    fun tearDown() {
        VirtualDisplayState.resetForHotReload()
        WindowBoundsState.clearForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        routeGeneration = 0L
    }

    @Test
    fun noCachedDisplayCannotBeReused() {
        val config = displayConfiguration()

        assertNull(
            VirtualDisplayReuse.forMetrics(
                PACKAGE_NAME,
                config,
                false,
                1080,
                2376,
            ),
        )
    }

    @Test
    fun windowScopedCallbackCannotReuseDisplayBaseline() {
        val cached = cachedDisplay()
        publishDisplay(cached)

        assertNull(
            VirtualDisplayReuse.forMetrics(
                PACKAGE_NAME,
                displayConfiguration(),
                true,
                1080,
                2376,
            ),
        )
    }

    @Test
    fun activeWindowCannotReuseDisplayBaseline() {
        val cached = cachedDisplay()
        publishDisplay(cached)
        WindowBoundsState.record(PACKAGE_NAME, 0, 0, 1080, 1920)

        assertNull(
            VirtualDisplayReuse.forMetrics(
                PACKAGE_NAME,
                displayConfiguration(),
                false,
                1080,
                2376,
            ),
        )
    }

    @Test
    fun differentTargetWidthCannotReuseCachedDisplay() {
        publishDisplay(cachedDisplay())
        val config = displayConfiguration().apply {
            smallestScreenWidthDp = 600
        }

        assertNull(
            VirtualDisplayReuse.forMetrics(
                PACKAGE_NAME,
                config,
                false,
                1080,
                2376,
            ),
        )
    }

    @Test
    fun cachedDisplayDoesNotReplaceConfigurationMatchedShortWindow() {
        publishDisplay(VirtualDisplayOverride.Result(720, 1584, 720, 240, 1080, 2376))
        val config = Configuration().apply {
            screenWidthDp = 720
            screenHeightDp = 1584
            smallestScreenWidthDp = 720
            densityDpi = 240
        }

        assertNull(
            VirtualDisplayReuse.forMetrics(
                "com.max.xiaoheihe",
                config,
                false,
                1080,
                2208,
            ),
        )
    }

    @Test
    fun cachedDisplayDoesNotReplaceConfigurationMatchedWindowHeight() {
        publishDisplay(VirtualDisplayOverride.Result(720, 1584, 720, 240, 1080, 2376))
        val config = Configuration().apply {
            screenWidthDp = 720
            screenHeightDp = 1584
            smallestScreenWidthDp = 720
            densityDpi = 240
        }

        assertNull(
            VirtualDisplayReuse.forMetrics(
                "com.max.xiaoheihe",
                config,
                false,
                1080,
                1440,
            ),
        )
    }
    @Test
    fun matchingDisplayConfigurationCanReuseCachedDisplay() {
        val cached = VirtualDisplayOverride.Result(720, 1584, 720, 240, 1080, 2376)
        publishDisplay(cached)
        val config = Configuration().apply {
            screenWidthDp = 720
            screenHeightDp = 1584
            smallestScreenWidthDp = 720
            densityDpi = 240
        }

        assertEquals(
            cached,
            VirtualDisplayReuse.forMetrics(
                PACKAGE_NAME,
                config,
                false,
                1080,
                2376,
            ),
        )
    }

    private fun publishDisplay(
        result: VirtualDisplayOverride.Result,
        packageName: String = PACKAGE_NAME,
    ) {
        val targetSpec = ViewportTargetSpec.absoluteDp(result.smallestWidthDp)
        installRoute(targetSpec, packageName)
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

    /**
     * Freezes the route [VirtualDisplayReuse] reads before it looks any record up.
     *
     * The reuse query resolves its target spec and generation from the installed process
     * snapshot, so a record published under another generation can never be found.
     */
    private fun installRoute(
        targetSpec: ViewportTargetSpec,
        routePackageName: String = PACKAGE_NAME,
    ) {
        routeGeneration = requireNotNull(
            ProcessRuntimeSnapshotRegistry.installLegacy(
                routePackageName,
                targetSpec,
                ViewportApplyMode.SYSTEM,
                null,
                null,
                viewportEnabled = true,
                systemHooksEnabled = true,
            ),
        ).generation
    }

    private fun cachedDisplay() =
        VirtualDisplayOverride.Result(720, 1584, 720, 240, 1080, 2376)

    private fun displayConfiguration() = Configuration().apply {
        screenWidthDp = 720
        screenHeightDp = 1584
        smallestScreenWidthDp = 720
        densityDpi = 240
    }

    private companion object {
        const val PACKAGE_NAME = "com.max.xiaoheihe"
    }
}
