package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.readScaledDensity
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller
import io.github.kwensiu.dpis.runtime.resources.manager.ResourceCreationInputs
import io.github.kwensiu.dpis.runtime.resources.manager.ResourcesManagerHooker
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.state.ConfigurationProjectionProvenance
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionState
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import io.github.kwensiu.dpis.writeScaledDensity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class ResourcesManagerPixelGeometryTest {
    private val packageName = "com.example.manager.geometry"
    private val target = ViewportTargetSpec.relativeScale(120000)
    private val result = ViewportOverride.Result(432, 768, 432, 400)
    private val store = DpisConfigStore(FakePrefs())
    private var generation = 0L

    @Before
    fun installRoute() {
        reset()
        store.setTargetViewportSpec(packageName, target)
        store.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT)
        store.setSystemServerHooksEnabled(false)
        generation = requireNotNull(
            ProcessRuntimeSnapshotRegistry.installLegacy(
                packageName, target, ViewportApplyMode.COMPAT, null, null,
                viewportEnabled = true, systemHooksEnabled = false,
            ),
        ).generation
        SettledResourceState.recordSettledTarget(packageName, generation, result)
    }

    @After
    fun reset() {
        ResourceProjectionRegistry.clearForHotReload()
        AppProcessDensityProjection.resetForTest()
        VirtualDisplayState.resetForHotReload()
        WindowBoundsState.clearForTest()
        ViewportRuntimeMarkerBridge.clearForTest()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @Test
    fun matchingBaselineOutputDoesNotCreateIdentityConversionEvidence() {
        val implementation = Implementation(1080)
        implementation.mMetrics.heightPixels = 1920
        AppProcessDensityProjection.registerDisplayBaseline(
            packageName, generation, target, source(), implementation.mMetrics, implementation,
        )
        val output = projectedSize()
        SettledResourceState.clearForTest()
        AppProcessDensityProjection.applyConfiguration(
            output, packageName, store, scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
            scopeIdentity = implementation,
            frozenRoute = AppProcessDensityProjection.ViewportRouteContext(
                packageName, generation, RuntimeOwner.APP_PROCESS, ViewportApplyMode.COMPAT, target,
            ),
        )
        assertEquals(0, ResourceProjectionState.configurationProjectionByScope.size)
        SettledResourceState.recordSettledTarget(packageName, generation, result)
        implementation.mMetrics.heightPixels = 0
        update(implementation, output)
        assertEquals(2304, implementation.mMetrics.heightPixels)
        val unrelated = Implementation(1296)
        update(unrelated, projectedSize())
        assertEquals(2304, unrelated.mMetrics.heightPixels)
    }

    @Test
    fun copiedConfigurationKeepsManagerWindowConversionEvidenceWhenWindowScopeIsVerified() {
        val managerConfig = projectedSize()
        // The callback independently identifies this geometry as the active window lane.
        WindowBoundsState.record(packageName, 0, 0, 800, 1422)
        val provenance = ConfigurationProjectionProvenance(
            packageName = packageName,
            generation = generation,
            targetSpec = target,
            scope = ViewportSourceSnapshot.SCOPE_WINDOW,
            conversionDensityDpi = 400,
            outputWidthDp = managerConfig.screenWidthDp,
            outputHeightDp = managerConfig.screenHeightDp,
            outputSmallestWidthDp = managerConfig.smallestScreenWidthDp,
            outputConfigurationDensityDpi = managerConfig.densityDpi,
        )
        val resolved = ConfigurationPixelDensity.duringManagerCall(
            managerConfig, provenance, creating = false,
        ) {
            val copiedConfig = copyConfiguration(managerConfig)
            ConfigurationPixelDensity.resolve(
                Implementation(0), packageName, copiedConfig, created = false, missingPixels = true,
            )
        }
        assertEquals(400, resolved)
    }

    @Test
    fun copiedConfigurationWithSameOutputButDifferentScopeDoesNotReuseManagerEvidence() {
        val managerConfig = projectedSize()
        val provenance = ConfigurationProjectionProvenance(
            packageName = packageName,
            generation = generation,
            targetSpec = target,
            scope = ViewportSourceSnapshot.SCOPE_WINDOW,
            conversionDensityDpi = 400,
            outputWidthDp = managerConfig.screenWidthDp,
            outputHeightDp = managerConfig.screenHeightDp,
            outputSmallestWidthDp = managerConfig.smallestScreenWidthDp,
            outputConfigurationDensityDpi = managerConfig.densityDpi,
        )
        val resolved = ConfigurationPixelDensity.duringManagerCall(
            managerConfig, provenance, creating = false,
        ) {
            val sameGeometryFromDisplayLane = copyConfiguration(managerConfig)
            ConfigurationPixelDensity.resolve(
                Implementation(0), packageName, sameGeometryFromDisplayLane,
                created = false, missingPixels = true,
            )
        }
        assertEquals(480, resolved)
    }

    @Test
    fun copiedCreationWithMismatchedScopeDoesNotDeferTheSeed() {
        val managerConfig = projectedSize()
        val provenance = ConfigurationProjectionProvenance(
            packageName = packageName,
            generation = generation,
            targetSpec = target,
            scope = ViewportSourceSnapshot.SCOPE_WINDOW,
            conversionDensityDpi = 400,
            outputWidthDp = managerConfig.screenWidthDp,
            outputHeightDp = managerConfig.screenHeightDp,
            outputSmallestWidthDp = managerConfig.smallestScreenWidthDp,
            outputConfigurationDensityDpi = managerConfig.densityDpi,
        )

        val resolved = ConfigurationPixelDensity.duringManagerCall(
            managerConfig, provenance, creating = true,
        ) {
            ConfigurationPixelDensity.resolve(
                Implementation(0), packageName, copyConfiguration(managerConfig),
                created = false, missingPixels = true,
            )
        }

        assertEquals(managerConfig.densityDpi, resolved)
    }

    @Test
    fun copiedInsetConfigurationDoesNotInferWindowManagerConversion() {
        val publishedDisplay = VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376)
        requireNotNull(
            VirtualDisplayState.publish(
                packageName,
                target,
                ViewportSourceSnapshot.systemDisplayInfo(
                    432, 950, 432, 400, publishedDisplay.widthPx, publishedDisplay.heightPx,
                ),
                ViewportOverride.Result(432, 950, 432, 400),
                publishedDisplay,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                generation,
            ),
        )
        val managerConfig = Configuration().apply {
            screenWidthDp = 432
            screenHeightDp = 920
            smallestScreenWidthDp = 432
            densityDpi = 400
        }
        val provenance = ConfigurationProjectionProvenance(
            packageName = packageName,
            generation = generation,
            targetSpec = target,
            scope = ViewportSourceSnapshot.SCOPE_WINDOW,
            conversionDensityDpi = 480,
            outputWidthDp = managerConfig.screenWidthDp,
            outputHeightDp = managerConfig.screenHeightDp,
            outputSmallestWidthDp = managerConfig.smallestScreenWidthDp,
            outputConfigurationDensityDpi = managerConfig.densityDpi,
        )

        val resolved = ConfigurationPixelDensity.duringManagerCall(
            managerConfig, provenance, creating = false,
        ) {
            ConfigurationPixelDensity.resolve(
                Implementation(0), packageName, copyConfiguration(managerConfig),
                created = false, missingPixels = true,
            )
        }

        assertEquals(400, resolved)
    }

    @Test
    fun pendingFullscreenCallbackDoesNotReuseWindowConversionDensity() {
        val publishedDisplay = VirtualDisplayOverride.Result(432, 950, 432, 400, 1080, 2376)
        requireNotNull(
            VirtualDisplayState.publish(
                packageName,
                target,
                ViewportSourceSnapshot.systemDisplayInfo(
                    432, 950, 432, 400, publishedDisplay.widthPx, publishedDisplay.heightPx,
                ),
                ViewportOverride.Result(432, 950, 432, 400),
                publishedDisplay,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                generation,
            ),
        )
        WindowBoundsState.record(packageName, 0, 0, 1080, 1440)
        WindowBoundsState.record(packageName, 0, 0, 1080, 2376)
        val managerConfig = Configuration().apply {
            screenWidthDp = 432
            screenHeightDp = 950
            smallestScreenWidthDp = 432
            densityDpi = 400
        }
        val provenance = ConfigurationProjectionProvenance(
            packageName = packageName,
            generation = generation,
            targetSpec = target,
            scope = ViewportSourceSnapshot.SCOPE_WINDOW,
            conversionDensityDpi = 480,
            outputWidthDp = managerConfig.screenWidthDp,
            outputHeightDp = managerConfig.screenHeightDp,
            outputSmallestWidthDp = managerConfig.smallestScreenWidthDp,
            outputConfigurationDensityDpi = managerConfig.densityDpi,
        )

        val resolved = ConfigurationPixelDensity.duringManagerCall(
            managerConfig, provenance, creating = false,
        ) {
            ConfigurationPixelDensity.resolve(
                Implementation(0), packageName, copyConfiguration(managerConfig),
                created = false, missingPixels = true,
            )
        }

        assertEquals(400, resolved)
    }

    @Test
    fun unknownCallbackScopeDoesNotReuseDisplayManagerConversion() {
        val managerConfig = projectedSize().apply {
            screenWidthDp = 864
            screenHeightDp = 1536
            smallestScreenWidthDp = 864
        }
        val provenance = ConfigurationProjectionProvenance(
            packageName = packageName,
            generation = generation,
            targetSpec = target,
            scope = ViewportSourceSnapshot.SCOPE_DISPLAY,
            conversionDensityDpi = 400,
            outputWidthDp = managerConfig.screenWidthDp,
            outputHeightDp = managerConfig.screenHeightDp,
            outputSmallestWidthDp = managerConfig.smallestScreenWidthDp,
            outputConfigurationDensityDpi = managerConfig.densityDpi,
        )

        val resolved = ConfigurationPixelDensity.duringManagerCall(
            managerConfig, provenance, creating = false,
        ) {
            ConfigurationPixelDensity.resolve(
                Implementation(0), packageName, copyConfiguration(managerConfig),
                created = false, missingPixels = true,
            )
        }

        assertEquals(managerConfig.densityDpi, resolved)
    }

    @Test
    fun copiedConfigurationWithDifferentOutputDoesNotReuseManagerEvidence() {
        val managerConfig = projectedSize()
        WindowBoundsState.record(packageName, 0, 0, 800, 1422)
        val provenance = ConfigurationProjectionProvenance(
            packageName = packageName,
            generation = generation,
            targetSpec = target,
            scope = ViewportSourceSnapshot.SCOPE_WINDOW,
            conversionDensityDpi = 400,
            outputWidthDp = managerConfig.screenWidthDp,
            outputHeightDp = managerConfig.screenHeightDp,
            outputSmallestWidthDp = managerConfig.smallestScreenWidthDp,
            outputConfigurationDensityDpi = managerConfig.densityDpi,
        )
        val resolved = ConfigurationPixelDensity.duringManagerCall(
            managerConfig, provenance, creating = false,
        ) {
            val unrelatedConfig = copyConfiguration(managerConfig).apply { screenHeightDp++ }
            ConfigurationPixelDensity.resolve(
                Implementation(0), packageName, unrelatedConfig, created = false, missingPixels = true,
            )
        }
        assertEquals(480, resolved)
    }

    @Test
    fun settledTargetChangesDensityButDoesNotReinterpretSourceDp() {
        val implementation = Implementation(0)
        update(implementation, source())
        assertEquals(1080, implementation.mMetrics.widthPixels)
        assertEquals(1920, implementation.mMetrics.heightPixels)
        assertEquals(400, implementation.mMetrics.densityDpi)
    }

    @Test
    fun nestedUpdateUsesManagerConversionBeforeCreationSeedAndKeepsItForSameImplementation() {
        val config = source()
        val implementation = Implementation(1080)
        val wrapper = Wrapper(implementation)
        val created = create(config) {
            assertEquals(432, config.screenWidthDp)
            assertEquals(768, config.screenHeightDp)
            assertEquals(480, config.densityDpi)
            update(implementation, config)
            assertEquals(1920, implementation.mMetrics.heightPixels)
            wrapper
        }
        assertSame(wrapper, created)
        assertEquals(1080, implementation.mMetrics.widthPixels)
        assertEquals(400, implementation.mMetrics.densityDpi)
        implementation.mMetrics.heightPixels = 0
        update(implementation, projectedSize())
        assertEquals(1920, implementation.mMetrics.heightPixels)

        wrapper.mResourcesImpl = Implementation(1296)
        update(wrapper.mResourcesImpl, projectedSize())
        assertEquals(2304, wrapper.mResourcesImpl.mMetrics.heightPixels)
        ResourceProjectionRegistry.clearForHotReload()
        implementation.mMetrics.heightPixels = 0
        update(implementation, projectedSize())
        assertEquals(2304, implementation.mMetrics.heightPixels)
    }

    @Test
    fun copiedConfigurationWaitsForTheReturnedResourceBeforeFillingMissingPixels() {
        val implementation = Implementation(1080)
        create(source()) {
            update(implementation, projectedSize())
            assertEquals(0, implementation.mMetrics.heightPixels)
            implementation
        }
        assertEquals(1920, implementation.mMetrics.heightPixels)
    }

    @Test
    fun ordinaryManagerUpdatePassesActualProjectionToSettledWriter() {
        val config = source()
        val implementation = Implementation(1080)
        ResourcesManagerHooker.interceptConfiguration(
            config, store, packageName, "ResourcesManager", null, true,
        ) {
            update(implementation, copyConfiguration(config))
        }
        assertEquals(432, config.screenWidthDp)
        assertEquals(480, config.densityDpi)
        assertEquals(1920, implementation.mMetrics.heightPixels)
        assertEquals(400, implementation.mMetrics.densityDpi)
    }

    @Test
    fun activityUpdateKeepsConversionForLaterRepairButNotForUnrelatedResources() {
        val config = source()
        val implementation = Implementation(1080)
        implementation.mMetrics.heightPixels = 1920
        ResourcesManagerHooker.interceptConfiguration(
            config, store, packageName, "ResourcesManagerActivity", null, true,
        ) {
            update(implementation, config)
        }
        implementation.mMetrics.heightPixels = 0
        update(implementation, projectedSize())
        assertEquals(1920, implementation.mMetrics.heightPixels)
        val unrelated = Implementation(1296)
        update(unrelated, projectedSize())
        assertEquals(2304, unrelated.mMetrics.heightPixels)
    }

    @Test
    fun publishedDisplayWithSameDpDoesNotConvertAnotherResourcesRawConfiguration() {
        requireNotNull(
            VirtualDisplayState.publish(
                packageName, target,
                ViewportSourceSnapshot.systemDisplayInfo(360, 640, 360, 480, 1080, 1920),
                result, null, ViewportRuntimeRecord.PROVENANCE_APP_PROCESS, generation,
            ),
        )
        val implementation = Implementation(1296)
        create(projectedSize(), key = Any()) { implementation }
        assertEquals(1296, implementation.mMetrics.widthPixels)
        assertEquals(2304, implementation.mMetrics.heightPixels)
    }

    @Test
    fun emptyOverrideDoesNotReplaceFrameworkFontOrDensityWithSettledValues() {
        val implementation = Implementation(1080)
        val emptyOverride = Configuration().apply {
            fontScale = 0f
            densityDpi = 0
        }
        create(emptyOverride) { implementation }
        assertEquals(480, implementation.mMetrics.densityDpi)
        assertEquals(3.9f, implementation.mMetrics.readScaledDensity(), 0.0001f)
        assertEquals(0, implementation.mMetrics.heightPixels)
    }

    @Test
    fun managerEvidenceDoesNotEscapeToAnotherThreadOrSurviveExceptionalExit() {
        val config = source()
        val failure = IllegalStateException("framework update failed")
        val independent = Implementation(1296)
        val thrown = runCatching {
            create(config) {
                val worker = Thread { update(independent, config) }
                worker.start()
                worker.join()
                throw failure
            }
        }.exceptionOrNull()
        assertSame(failure, thrown)
        assertEquals(2304, independent.mMetrics.heightPixels)
        val later = Implementation(1296)
        update(later, config)
        assertEquals(2304, later.mMetrics.heightPixels)
    }

    @Test
    fun nestedFailureRestoresOuterProjectionAndDoesNotLeakIntoLaterCallbacks() {
        val outer = source()
        val inner = source()
        val failure = IllegalStateException("framework creation failed")
        val implementation = Implementation(1080)
        create(outer) {
            val thrown = runCatching { create(inner) { throw failure } }.exceptionOrNull()
            assertSame(failure, thrown)
            update(implementation, outer)
            assertEquals(1920, implementation.mMetrics.heightPixels)
            implementation
        }
        val unrelated = Implementation(1296)
        update(unrelated, inner)
        assertEquals(2304, unrelated.mMetrics.heightPixels)
    }

    private fun create(config: Configuration, key: Any? = null, proceed: () -> Any?) =
        ResourcesManagerHooker.interceptConfiguration(
            config, store, packageName, "ResourcesManagerCreate(getResources)", null, true,
            ResourceCreationInputs.ConfigurationArgument(config, key), proceed,
        )

    private fun update(implementation: Implementation, config: Configuration) =
        ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate(
            implementation, packageName, config, store, null, viewportHandlingEnabled = true,
        )

    private fun copyConfiguration(source: Configuration) = Configuration().apply {
        screenWidthDp = source.screenWidthDp
        screenHeightDp = source.screenHeightDp
        smallestScreenWidthDp = source.smallestScreenWidthDp
        densityDpi = source.densityDpi
        fontScale = source.fontScale
    }

    private fun source() = Configuration().apply {
        screenWidthDp = 360
        screenHeightDp = 640
        smallestScreenWidthDp = 360
        densityDpi = 480
        fontScale = 1f
    }

    private fun projectedSize() = source().apply {
        screenWidthDp = 432
        screenHeightDp = 768
        smallestScreenWidthDp = 432
    }

    private class Wrapper(@JvmField var mResourcesImpl: Implementation)

    private class Implementation(width: Int) {
        @JvmField
        val mMetrics = DisplayMetrics().apply {
            widthPixels = width
            densityDpi = 480
            density = 3f
            writeScaledDensity(3.9f)
        }
    }
}
