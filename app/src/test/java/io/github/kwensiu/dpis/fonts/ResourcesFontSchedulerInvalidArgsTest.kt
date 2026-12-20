package io.github.kwensiu.dpis.fonts

import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ResourcesFontSchedulerInvalidArgsTest {
    @Before
    fun setUp() {
        resetCaptureFixture()
    }

    @After
    fun tearDown() {
        RuntimeTransport.cancel { ShellResult(0, "") }
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
    }

    @Test
    fun invalidArgsBaselineCountEqualsSum() {
        val resources = Any()

        // All valid → no invalid_args
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example", 1.0f, 1.4f)

        // packageName null
        ResourcesFontScheduler.observeResourcesFontScale(resources, null, 1.0f, 1.4f)

        // resourceScope null
        ResourcesFontScheduler.observeResourcesFontScale(null, "com.example", 1.0f, 1.4f)

        // observedFontScale <= 0
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example", 0f, 1.4f)

        // targetFactor <= 0
        ResourcesFontScheduler.observeResourcesFontScale(resources, "com.example", 1.0f, 0f)

        val counters = RuntimeHotPathEvents.counterSnapshot()

        val invalidArgs = counters["font.scheduler.observe/invalid_args"] ?: 0
        val invalidPackageName = counters["font.scheduler.observe/invalid_packageName"] ?: 0
        val invalidResourceScope = counters["font.scheduler.observe/invalid_resourceScope"] ?: 0
        val invalidObservedFontScale = counters["font.scheduler.observe/invalid_observedFontScale"] ?: 0
        val invalidTargetFactor = counters["font.scheduler.observe/invalid_targetFactor"] ?: 0

        assertEquals("invalid_args baseline should equal sum of categories",
            invalidArgs,
            invalidPackageName + invalidResourceScope + invalidObservedFontScale + invalidTargetFactor)

        // Verify individual counts
        assertEquals(1L, invalidPackageName)
        assertEquals(1L, invalidResourceScope)
        assertEquals(1L, invalidObservedFontScale)
        assertEquals(1L, invalidTargetFactor)
        assertEquals(4L, invalidArgs)
    }

    @Test
    fun blankPackageNameUsesOnlyPackageCategory() {
        ResourcesFontScheduler.observeResourcesFontScale(Any(), "", 1.0f, 1.4f)
        val counters = RuntimeHotPathEvents.counterSnapshot()
        assertEquals(1L, counters["font.scheduler.observe/invalid_args"])
        assertEquals(1L, counters["font.scheduler.observe/invalid_packageName"])
        assertEquals(0L, counters["font.scheduler.observe/invalid_resourceScope"] ?: 0L)
        assertEquals(0L, counters["font.scheduler.observe/invalid_observedFontScale"] ?: 0L)
        assertEquals(0L, counters["font.scheduler.observe/invalid_targetFactor"] ?: 0L)
    }

    @Test
    fun nullResourceScopeUsesOnlyResourceScopeCategory() {
        ResourcesFontScheduler.observeResourcesFontScale(null, "com.example", 1.0f, 1.4f)
        val counters = RuntimeHotPathEvents.counterSnapshot()
        assertEquals(1L, counters["font.scheduler.observe/invalid_args"])
        assertEquals(1L, counters["font.scheduler.observe/invalid_resourceScope"])
        assertEquals(0L, counters["font.scheduler.observe/invalid_packageName"] ?: 0L)
        assertEquals(0L, counters["font.scheduler.observe/invalid_observedFontScale"] ?: 0L)
        assertEquals(0L, counters["font.scheduler.observe/invalid_targetFactor"] ?: 0L)
    }

    private fun resetCaptureFixture() {
        RuntimeTransport.cancel { ShellResult(0, "") }
        RuntimeEvents.cancel()
        RuntimeHotPathEvents.resetForTest()
        RuntimeTransport.installLocalSessionForTest("")
        RuntimeEvents.start("com.example", request())
    }

    private fun request() = Coordinator.Request(
        "com.example",
        "Example",
        "1.0",
        scopeKnown = true,
        inScope = true,
        dpisEnabled = true,
        previewFromGlobalPrefill = false,
        viewportTargetSpec = ViewportTargetSpec.relativeScale(90000),
        viewportApplyMode = ViewportApplyMode.COMPAT,
        fontScalePercent = null,
        fontApplyMode = FontApplyMode.OFF,
        typefaceId = null,
        fontHookDomainsRaw = null,
        wechatDpi = null,
    )
}
