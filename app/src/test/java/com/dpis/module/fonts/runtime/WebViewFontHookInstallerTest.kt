package com.dpis.module.fonts.runtime

import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.runtime.font.WebViewFontHookInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebViewFontHookInstallerTest {
    @Test
    fun explicitDefaultZoomIsAnOverrideForWebViewAndX5ButOffKeepsTheirZoom() {
        val prefs = FakePrefs()
        prefs.edit().putString("package_config.$PACKAGE.font.mode", FontApplyMode.FIELD_REWRITE).commit()
        val store = DpisConfigStore(prefs).apply { setTargetFontScalePercent(PACKAGE, DEFAULT_ZOOM_PERCENT) }

        assertEquals(
            DEFAULT_ZOOM_PERCENT,
            WebViewFontHookInstaller.resolveTargetTextZoom(store, PACKAGE) ?: INCOMING_ZOOM_PERCENT,
        )

        prefs.edit().putString("package_config.$PACKAGE.font.mode", FontApplyMode.OFF).commit()
        assertEquals(
            INCOMING_ZOOM_PERCENT,
            WebViewFontHookInstaller.resolveTargetTextZoom(store, PACKAGE) ?: INCOMING_ZOOM_PERCENT,
        )
    }

    @Test
    fun emulationDoesNotOverrideZoomIfSystemHooksAreOff() {
        val store =
            DpisConfigStore(FakePrefs()).apply {
                setTargetFontScalePercent(PACKAGE, DEFAULT_ZOOM_PERCENT)
                setTargetFontApplyMode(PACKAGE, FontApplyMode.SYSTEM_EMULATION)
                setSystemServerHooksEnabled(false)
            }

        assertNull(WebViewFontHookInstaller.resolveTargetTextZoom(store, PACKAGE))
    }

    private companion object {
        const val PACKAGE = "com.example.browser"
        const val DEFAULT_ZOOM_PERCENT = 100
        const val INCOMING_ZOOM_PERCENT = 130
    }
}
