package io.github.kwensiu.dpis.quirks

import io.github.kwensiu.dpis.FakePrefs

import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WechatDpiEditorTest {
    @Test
    fun saveLeavesNonWechatPackagesUntouched() {
        val store = DpisConfigStore(FakePrefs())
        assertTrue(WechatDpiEditor.save("360", "com.example.app", store))
        assertNull(store.getWechatDpi("com.example.app"))
    }

    @Test
    fun saveRejectsInvalidWechatDpi() {
        val store = DpisConfigStore(FakePrefs())
        assertFalse(WechatDpiEditor.save("12", WechatDpiConfig.PACKAGE_NAME, store))
        assertNull(store.getWechatDpi(WechatDpiConfig.PACKAGE_NAME))
    }

    @Test
    fun saveWritesValidWechatDpi() {
        val store = DpisConfigStore(FakePrefs())
        assertTrue(WechatDpiEditor.save("360", WechatDpiConfig.PACKAGE_NAME, store))
        assertEquals(360, store.getWechatDpi(WechatDpiConfig.PACKAGE_NAME))
    }

    @Test
    fun emptyInputIsValidAndClearsStoredDpi() {
        val store = DpisConfigStore(FakePrefs())
        assertTrue(WechatDpiEditor.save("360", WechatDpiConfig.PACKAGE_NAME, store))
        assertTrue(WechatDpiEditor.isInputValid(""))
        assertTrue(WechatDpiEditor.save("", WechatDpiConfig.PACKAGE_NAME, store))
        assertNull(store.getWechatDpi(WechatDpiConfig.PACKAGE_NAME))
    }

    @Test
    fun applyAfterPersistKeepsOriginalFailureAndMapsWechatErrors() {
        val store = DpisConfigStore(FakePrefs())
        val failed = AppConfigSaveHandler.Result.failure(R.string.system_settings_save_failed)
        assertSame(
            failed,
            WechatDpiEditor.applyAfterPersist(
                failed,
                "360",
                WechatDpiConfig.PACKAGE_NAME,
                store,
            ),
        )

        val success = AppConfigSaveHandler.Result.success(0)
        assertSame(
            success,
            WechatDpiEditor.applyAfterPersist(
                success,
                "360",
                "com.example.app",
                store,
            ),
        )
        assertEquals(
            R.string.status_save_invalid,
            WechatDpiEditor.applyAfterPersist(
                success,
                "12",
                WechatDpiConfig.PACKAGE_NAME,
                store,
            ).messageResId,
        )
        assertEquals(
            R.string.system_settings_save_failed,
            WechatDpiEditor.applyAfterPersist(
                success,
                "360",
                WechatDpiConfig.PACKAGE_NAME,
                null,
            ).messageResId,
        )
        assertTrue(
            WechatDpiEditor.applyAfterPersist(
                success,
                "360",
                WechatDpiConfig.PACKAGE_NAME,
                store,
            ).success,
        )
        assertEquals(360, store.getWechatDpi(WechatDpiConfig.PACKAGE_NAME))
    }
}
