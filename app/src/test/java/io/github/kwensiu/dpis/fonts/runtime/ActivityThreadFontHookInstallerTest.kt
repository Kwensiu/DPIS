package io.github.kwensiu.dpis.fonts.runtime

import android.content.res.Configuration
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsReporter
import io.github.kwensiu.dpis.runtime.font.ActivityThreadFontHookInstaller
import java.nio.file.Files
import java.nio.file.Path
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ActivityThreadFontHookInstallerTest {
    private var savedLoggingEnabled = false

    @Before
    fun setUp() {
        savedLoggingEnabled = DpisLog.isLoggingEnabled()
        DpisLog.setLoggingEnabled(true)
        DebugStatsReporter.resetForTest()
    }

    @After
    fun tearDown() {
        DpisLog.setLoggingEnabled(savedLoggingEnabled)
        DebugStatsReporter.resetForTest()
    }

    @Test
    fun applyFontScaleToBindDataUsesPerAppFontPercent() {
        val store = DpisConfigStore(FakePrefs()).apply {
            setTargetFontScalePercent("com.max.xiaoheihe", 150)
        }
        val bindData = FakeBindData().apply { config.fontScale = 1.0f }

        val changed = ActivityThreadFontHookInstaller.applyFontScaleToBindData(
            bindData, "com.max.xiaoheihe", store,
        )

        assertTrue(changed)
        assertEquals(1.5f, bindData.config.fontScale, 0.0001f)
        assertEquals(0, DebugStatsReporter.debugTotalEvents())
    }

    @Test
    fun applyFontScaleToBindDataReturnsFalseWhenNoFontConfig() {
        val store = DpisConfigStore(FakePrefs())
        val bindData = FakeBindData().apply { config.fontScale = 1.0f }

        val changed = ActivityThreadFontHookInstaller.applyFontScaleToBindData(
            bindData, "com.max.xiaoheihe", store,
        )

        assertFalse(changed)
        assertEquals(1.0f, bindData.config.fontScale, 0.0001f)
    }

    @Test
    fun bindOverrideIsReportedOnlyAfterApplicationBindCompletes() {
        val source = Files.readString(Path.of("src/main/java/io/github/kwensiu/dpis/runtime/font/ActivityThreadFontHookInstaller.java"))
        val proceed = source.indexOf("Object result = chain.proceed();")
        val report = source.indexOf("DebugStatsReporter.record(", proceed)

        assertTrue(proceed >= 0 && report > proceed)
    }

    private class FakeBindData {
        @Suppress("unused")
        @JvmField
        val config = Configuration()
    }
}
