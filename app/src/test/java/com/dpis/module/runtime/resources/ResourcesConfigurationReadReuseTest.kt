package com.dpis.module.runtime.resources

import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.RuntimeEvents
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import com.dpis.module.runtime.resources.ResourcesReadHookTestSupport.request
import com.dpis.module.runtime.resources.ResourcesReadHookTestSupport.stableConfig
import com.dpis.module.viewport.ResourcesConfigurationReadReuse
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
import com.dpis.module.viewport.platform.resources.read.ResourcesReadHooker
import com.dpis.module.viewport.state.ResourcesMetricsReadReuse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ResourcesConfigurationReadReuseTest {
    private lateinit var store: DpisConfigStore

    @Before
    fun setUp() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
        store = DpisConfigStore(FakePrefs().also { prefs ->
            prefs.edit()
                .putInt("viewport.$PACKAGE_NAME.width_dp", 500)
                .putString("viewport.$PACKAGE_NAME.mode", ViewportApplyMode.COMPAT)
                .commit()
        })
        // The reuse cache and the resolver are generation bound: without a route
        // snapshot the read returns before any projection is applied.
        ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(500),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            viewportEnabled = true,
            systemHooksEnabled = false,
        )
        ResourcesConfigurationReadReuse.invalidate()
        RuntimeEvents.start(PACKAGE_NAME, request())
    }

    @After
    fun tearDown() {
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        ResourcesConfigurationReadReuse.invalidate()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @Test
    fun repeatedReadOnSameResourcesScopeReusesStableCompatConfiguration() {
        val resources = Any()
        val config = stableConfig()

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            resources,
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
            false,
        )
        ResourcesReadHooker.applyConfigurationOverrideForTest(
            resources,
            config,
            PACKAGE_NAME,
            store,
            "ResourcesRead(getConfiguration)",
            false,
        )

        val events = RuntimeEvents.stopSnapshot()
        assertEquals(500, config.screenWidthDp)
        assertTrue(
            events.toString(),
            events.any { it.contains("reason=stable_configuration_reused") },
        )
    }

    @Test
    fun viewportGenerationChangeInvalidatesStableConfigurationReuse() {
        val resources = Any()
        val config = stableConfig()

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            resources, config, PACKAGE_NAME, store, "ResourcesRead(getConfiguration)", false,
        )
        ResourcesMetricsReadReuse.bump()
        ResourcesReadHooker.applyConfigurationOverrideForTest(
            resources, config, PACKAGE_NAME, store, "ResourcesRead(getConfiguration)", false,
        )

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.toString(),
            events.none { it.contains("reason=stable_configuration_reused") },
        )
    }

    @Test
    fun targetChangeInvalidatesStableConfigurationReuse() {
        val resources = Any()
        val config = stableConfig()
        ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(500),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            true,
            false,
        )

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            resources, config, PACKAGE_NAME, store, "ResourcesRead(getConfiguration)", false,
        )
        ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(600),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            true,
            false,
        )
        ResourcesReadHooker.applyConfigurationOverrideForTest(
            resources, config, PACKAGE_NAME, store, "ResourcesRead(getConfiguration)", false,
        )

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.toString(),
            events.none { it.contains("reason=stable_configuration_reused") },
        )
    }

    @Test
    fun differentResourcesScopeDoesNotReusePreviousConfiguration() {
        val first = stableConfig()
        val second = stableConfig()

        ResourcesReadHooker.applyConfigurationOverrideForTest(
            Any(), first, PACKAGE_NAME, store, "ResourcesRead(getConfiguration)", false,
        )
        ResourcesReadHooker.applyConfigurationOverrideForTest(
            Any(), second, PACKAGE_NAME, store, "ResourcesRead(getConfiguration)", false,
        )

        val events = RuntimeEvents.stopSnapshot()
        assertTrue(
            events.toString(),
            events.none { it.contains("reason=stable_configuration_reused") },
        )
        assertEquals(500, first.screenWidthDp)
        assertEquals(500, second.screenWidthDp)
    }
}
