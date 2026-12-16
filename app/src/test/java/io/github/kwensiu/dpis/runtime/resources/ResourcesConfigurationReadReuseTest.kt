package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.PACKAGE_NAME
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.request
import io.github.kwensiu.dpis.runtime.resources.ResourcesReadHookTestSupport.stableConfig
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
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
