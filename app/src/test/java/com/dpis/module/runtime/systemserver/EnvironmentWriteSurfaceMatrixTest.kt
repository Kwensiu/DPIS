package com.dpis.module.runtime.systemserver

import android.content.res.Configuration
import android.graphics.Rect
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.HookDomainOverride
import com.dpis.module.runtime.systemserver.mutation.EnvironmentWrite
import com.dpis.module.viewport.PerAppDisplayEnvironment
import com.dpis.module.viewport.diagnostics.ViewportRuntimeAudit
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvironmentWriteSurfaceMatrixTest {
    /** Relayout and display-policy entries update frame geometry, while other entries leave the frame alone. */
    @Test
    fun frameOwnershipFollowsEntryRouteAndIsIdempotent() {
        val environment = environment()
        val config = systemViewportConfig()
        val relayoutFrame = Rect().apply { right = 640; bottom = 1200 }
        val policyFrame = Rect().apply { left = 10; top = 20; right = 650; bottom = 1220 }
        val activityFrame = Rect().apply { right = 640; bottom = 1200 }
        val configuration = configuration()

        assertTrue(
            EnvironmentWrite.apply(
                "relayout-dispatch",
                configuration,
                relayoutFrame,
                null,
                environment,
                config,
                0,
            ),
        )
        assertEquals(environment.widthPx, relayoutFrame.right - relayoutFrame.left)
        assertEquals(environment.heightPx, relayoutFrame.bottom - relayoutFrame.top)
        assertFalse(
            EnvironmentWrite.apply(
                "relayout-dispatch",
                configuration,
                relayoutFrame,
                null,
                environment,
                config,
                0,
            ),
        )

        assertTrue(
            EnvironmentWrite.apply(
                "display-policy-layout",
                configuration,
                policyFrame,
                null,
                environment,
                config,
                0,
            ),
        )
        assertEquals(environment.widthPx, policyFrame.right - policyFrame.left)
        assertEquals(environment.heightPx, policyFrame.bottom - policyFrame.top)

        assertFalse(
            EnvironmentWrite.apply(
                "activity-start",
                configuration,
                activityFrame,
                null,
                environment,
                config,
                0,
            ),
        )
        assertEquals(640, activityFrame.right - activityFrame.left)
        assertEquals(1200, activityFrame.bottom - activityFrame.top)
    }

    /** Display-content configuration owns DisplayInfo dimensions and density, but not ordinary relayout frames. */
    @Test
    fun displayInfoOwnershipFollowsDisplayContentEntry() {
        val environment = environment()
        val config = systemViewportConfig()
        val displayInfo = FakeDisplayInfo(640, 1200, 320)
        val frame = Rect().apply { right = 640; bottom = 1200 }
        val configuration = configuration()

        assertTrue(
            EnvironmentWrite.apply(
                "display-content-config",
                configuration,
                frame,
                displayInfo,
                environment,
                config,
                10,
            ),
        )
        assertEquals(environment.widthPx, displayInfo.logicalWidth)
        assertEquals(environment.heightPx, displayInfo.logicalHeight)
        assertEquals(environment.densityDpi, displayInfo.logicalDensityDpi)
        assertEquals(640, frame.right - frame.left)
        assertEquals(1200, frame.bottom - frame.top)

        assertFalse(
            EnvironmentWrite.apply(
                "display-content-config",
                configuration,
                frame,
                displayInfo,
                environment,
                config,
                10,
            ),
        )
    }

    /** Unknown lifecycle entries do not mutate viewport configuration or display surfaces. */
    @Test
    fun unknownEntryFailsClosedForViewportMutation() {
        val environment = environment()
        val config = systemViewportConfig()
        val configuration = configuration()
        val displayInfo = FakeDisplayInfo(640, 1200, 320)
        val frame = Rect().apply { right = 640; bottom = 1200 }

        assertFalse(
            EnvironmentWrite.apply(
                "activity-start",
                configuration,
                frame,
                displayInfo,
                environment,
                config,
                0,
            ),
        )
        assertEquals(360, configuration.smallestScreenWidthDp)
        assertEquals(480, configuration.densityDpi)
        assertEquals(640, displayInfo.logicalWidth)
        assertEquals(1200, displayInfo.logicalHeight)
        assertEquals(640, frame.right - frame.left)
        assertEquals(1200, frame.bottom - frame.top)
    }

    /** Config dispatch replaces every direct and merged Configuration field exposed by the target container. */
    @Test
    fun configDispatchPropagatesViewportToNestedConfigurationFields() {
        val environment = environment()
        val target = FakeConfigurationContainer()

        assertTrue(EnvironmentWrite.applyConfigDispatch("config-dispatch", target, environment, ViewportRuntimeAudit.SCOPE_DISPLAY))
        assertConfiguration(environment, target.mFullConfiguration)
        assertConfiguration(environment, target.mResolvedOverrideConfiguration)
        assertConfiguration(environment, target.mMergedOverrideConfiguration)
        assertConfiguration(environment, target.mTmpConfig)
        assertConfiguration(environment, target.mConfiguration)
        assertConfiguration(environment, target.configuration)
        assertNestedConfiguration(environment, target.mergedConfiguration)
        assertNestedConfiguration(environment, target.mLastReportedConfiguration)

        assertFalse(EnvironmentWrite.applyConfigDispatch("config-dispatch", target, environment))
        assertFalse(EnvironmentWrite.applyConfigDispatch("activity-start", target, environment))
    }

    @Test
    fun windowScopeConfigDispatchFailsClosedWithoutNestedMutation() {
        val environment = environment()
        val target = FakeConfigurationContainer()
        val before = target.mFullConfiguration.screenWidthDp
        val beforeConfiguration = target.mConfiguration.screenWidthDp

        assertFalse(
            EnvironmentWrite.applyConfigDispatch(
                "config-dispatch", target, environment, ViewportRuntimeAudit.SCOPE_WINDOW,
            ),
        )
        assertEquals(before, target.mFullConfiguration.screenWidthDp)
        assertEquals(beforeConfiguration, target.mConfiguration.screenWidthDp)
    }

    @Test
    fun unknownScopeConfigDispatchFailsClosedWithoutNestedMutation() {
        val environment = environment()
        val target = FakeConfigurationContainer()
        val beforeWidth = target.mFullConfiguration.screenWidthDp
        val beforeDensity = target.mergedConfiguration.mMergedConfig.densityDpi

        assertFalse(
            EnvironmentWrite.applyConfigDispatch(
                "config-dispatch", target, environment, ViewportRuntimeAudit.SCOPE_UNKNOWN,
            ),
        )
        assertEquals(beforeWidth, target.mFullConfiguration.screenWidthDp)
        assertEquals(beforeDensity, target.mergedConfiguration.mMergedConfig.densityDpi)
    }

    private fun systemViewportConfig(): PerAppDisplayConfig = PerAppDisplayConfig(
        "com.example.environment.surface",
        ViewportTargetSpec.relativeScale(150_000),
        ViewportApplyMode.SYSTEM,
        0,
        FontApplyMode.OFF,
        true,
        HookDomainOverride.automatic(),
    )

    private fun configuration(): Configuration = Configuration().apply {
        screenWidthDp = 360
        screenHeightDp = 792
        smallestScreenWidthDp = 360
        densityDpi = 480
    }

    private fun environment() = PerAppDisplayEnvironment(
        widthDp = 540,
        heightDp = 1188,
        smallestWidthDp = 540,
        densityDpi = 320,
        widthPx = 1080,
        heightPx = 2376,
    )

    private fun assertConfiguration(environment: PerAppDisplayEnvironment, actual: Configuration) {
        assertEquals(environment.widthDp, actual.screenWidthDp)
        assertEquals(environment.heightDp, actual.screenHeightDp)
        assertEquals(environment.smallestWidthDp, actual.smallestScreenWidthDp)
        assertEquals(environment.densityDpi, actual.densityDpi)
    }

    private fun assertNestedConfiguration(
        environment: PerAppDisplayEnvironment,
        actual: NestedConfiguration,
    ) {
        assertConfiguration(environment, actual.mGlobalConfig)
        assertConfiguration(environment, actual.mOverrideConfig)
        assertConfiguration(environment, actual.mMergedConfig)
    }

    private class FakeDisplayInfo(
        @JvmField var logicalWidth: Int,
        @JvmField var logicalHeight: Int,
        @JvmField var logicalDensityDpi: Int,
    )

    private class NestedConfiguration {
        @JvmField val mGlobalConfig = Configuration()
        @JvmField val mOverrideConfig = Configuration()
        @JvmField val mMergedConfig = Configuration()
    }

    private class FakeConfigurationContainer {
        @JvmField val mFullConfiguration = Configuration()
        @JvmField val mResolvedOverrideConfiguration = Configuration()
        @JvmField val mMergedOverrideConfiguration = Configuration()
        @JvmField val mTmpConfig = Configuration()
        @JvmField val mConfiguration = Configuration()
        @JvmField val configuration = Configuration()
        @JvmField val mergedConfiguration = NestedConfiguration()
        @JvmField val mLastReportedConfiguration = NestedConfiguration()
    }
}
