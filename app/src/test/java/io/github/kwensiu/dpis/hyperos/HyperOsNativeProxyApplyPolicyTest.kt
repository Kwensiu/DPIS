package io.github.kwensiu.dpis.hyperos

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.appconfig.WechatDpiConfig
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperOsNativeProxyApplyPolicyTest {
    @Test
    fun isCandidateUsesListFlagOrMetadataLookup() {
        assertFalse(HyperOsNativeProxyApplyPolicy.isCandidate(null) { true })
        assertTrue(HyperOsNativeProxyApplyPolicy.isCandidate(item(candidate = true)) { false })
        assertTrue(HyperOsNativeProxyApplyPolicy.isCandidate(item(candidate = false)) { true })
        assertFalse(HyperOsNativeProxyApplyPolicy.isCandidate(item(candidate = false)) { false })
    }

    @Test
    fun hasActiveStoredConfigUsesViewportFontOrWechatNotTypeface() {
        val store = DpisConfigStore(FakePrefs())
        val packageName = "com.example.app"

        assertFalse(HyperOsNativeProxyApplyPolicy.hasActiveStoredConfig(store, packageName))

        assertTrue(store.setTargetTypefaceId(packageName, "serif"))
        assertFalse(HyperOsNativeProxyApplyPolicy.hasActiveStoredConfig(store, packageName))

        assertTrue(store.setTargetViewportSpec(packageName, ViewportTargetSpec.relativeScale(90000)))
        assertTrue(HyperOsNativeProxyApplyPolicy.hasActiveStoredConfig(store, packageName))
        assertTrue(store.clearTargetViewportValue(packageName))

        assertTrue(store.setTargetFontScalePercent(packageName, 140))
        assertTrue(HyperOsNativeProxyApplyPolicy.hasActiveStoredConfig(store, packageName))
        assertTrue(store.clearTargetFontScalePercent(packageName))

        assertTrue(store.setWechatDpi(packageName, 480))
        assertFalse(HyperOsNativeProxyApplyPolicy.hasActiveStoredConfig(store, packageName))

        val wechatPackageName = WechatDpiConfig.PACKAGE_NAME
        assertTrue(store.setWechatDpi(wechatPackageName, 480))
        assertTrue(HyperOsNativeProxyApplyPolicy.hasActiveStoredConfig(store, wechatPackageName))
    }

    @Test
    fun shouldApplyRequiresEnabledDpisAndActiveStoredConfig() {
        val store = DpisConfigStore(FakePrefs())
        val packageName = "com.example.app"
        assertTrue(store.setTargetDpisEnabled(packageName, false))
        assertTrue(store.setTargetFontScalePercent(packageName, 140))

        assertFalse(HyperOsNativeProxyApplyPolicy.shouldApply(null, packageName))
        assertFalse(HyperOsNativeProxyApplyPolicy.shouldApply(store, null))
        assertFalse(HyperOsNativeProxyApplyPolicy.shouldApply(store, "  "))
        assertFalse(HyperOsNativeProxyApplyPolicy.shouldApply(store, packageName))

        assertTrue(store.setTargetDpisEnabled(packageName, true))
        assertTrue(HyperOsNativeProxyApplyPolicy.shouldApply(store, packageName))
    }

    @Test
    fun shouldPrepareForRestartPropagatesMetadataFailureOnlyWhenActiveConfigNeedsProbe() {
        val store = DpisConfigStore(FakePrefs())
        val packageName = "com.example.app"
        val candidate = item(candidate = false)
        var lookupCalls = 0
        val failingLookup: (String) -> Boolean = {
            lookupCalls++
            throw IllegalStateException("PackageManager unavailable")
        }

        assertFalse(
            HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(candidate, store, failingLookup),
        )
        assertEquals(0, lookupCalls)

        assertTrue(store.setTargetFontScalePercent(packageName, 140))
        assertTrue(store.setTargetDpisEnabled(packageName, true))
        try {
            HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(candidate, store, failingLookup)
            throw AssertionError("Expected metadata lookup failure")
        } catch (expected: IllegalStateException) {
            assertEquals("PackageManager unavailable", expected.message)
        }
        assertEquals(1, lookupCalls)
    }

    @Test
    fun shouldPrepareForRestartRequiresCandidateAndApply() {
        val store = DpisConfigStore(FakePrefs())
        val packageName = "com.example.app"
        assertTrue(store.setTargetFontScalePercent(packageName, 140))
        assertTrue(store.setTargetDpisEnabled(packageName, true))

        assertFalse(
            HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(
                null,
                store,
            ) { true },
        )
        assertFalse(
            HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(
                item(candidate = false),
                store,
            ) { false },
        )
        assertTrue(
            HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(
                item(candidate = true),
                store,
            ) { false },
        )
        assertTrue(
            HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(
                item(candidate = false),
                store,
            ) { true },
        )

        assertTrue(store.setTargetDpisEnabled(packageName, false))
        assertFalse(
            HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(
                item(candidate = true),
                store,
            ) { false },
        )
    }

    private fun item(candidate: Boolean) = AppListItem(
        "Example",
        "com.example.app",
        false,
        true,
        null,
        ViewportApplyMode.OFF,
        null,
        FontApplyMode.OFF,
        null,
        true,
        false,
        candidate,
        null,
    )
}
