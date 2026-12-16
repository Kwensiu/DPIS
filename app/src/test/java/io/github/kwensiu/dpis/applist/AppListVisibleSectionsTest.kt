package io.github.kwensiu.dpis.applist

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Test

class AppListVisibleSectionsTest {
    @Test
    fun filter_returnsConfiguredSubsetWithoutDroppingSearch() {
        val configured = AppListItem(
            "123云盘",
            "com.mfcloudcalculate.networkdisk",
            true,
            true,
            null,
            null,
            ViewportApplyMode.OFF,
            ViewportTargetType.OFF,
            ViewportTargetSpec.off(),
            null,
            FontApplyMode.OFF,
            null,
            false,
            true,
            true,
            true,
            false,
            false,
            null,
        )
        val plain = AppListItem(
            "Android System WebView",
            "com.google.android.webview",
            false,
            true,
            null,
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            true,
            true,
            false,
            null,
        )

        val configuredItems = AppListVisibleSections.filter(
            listOf(configured, plain),
            "",
            AppListPage.CONFIGURED_APPS,
        )
        val searchedItems = AppListVisibleSections.filter(
            listOf(configured, plain),
            "android",
            AppListPage.ALL_APPS,
        )

        assertEquals(1, configuredItems.size)
        assertEquals("123云盘", configuredItems[0].label)
        assertEquals(1, searchedItems.size)
        assertEquals("com.google.android.webview", searchedItems[0].packageName)
    }

    @Test
    fun configuredButUninstalledAppearsOnlyInConfiguredApps() {
        val configuredUninstalled = AppListItem(
            "com.example.removed",
            "com.example.removed",
            false,
            true,
            null,
            null,
            ViewportApplyMode.SYSTEM_EMULATION,
            ViewportTargetType.OFF,
            ViewportTargetSpec.off(),
            null,
            FontApplyMode.SYSTEM_EMULATION,
            null,
            false,
            true,
            true,
            false,
            false,
            false,
            null,
        )

        val configuredItems = AppListVisibleSections.filter(
            listOf(configuredUninstalled),
            "",
            AppListPage.CONFIGURED_APPS,
        )
        val allAppsItems = AppListVisibleSections.filter(
            listOf(configuredUninstalled),
            "",
            AppListPage.ALL_APPS,
        )

        assertEquals(1, configuredItems.size)
        assertEquals("com.example.removed", configuredItems[0].packageName)
        assertEquals(0, allAppsItems.size)
    }

    @Test
    fun configuredTabUsesSameConfiguredFlagAsCountSource() {
        val modeOnly = AppListItem(
            "Mode Only",
            "com.example.mode",
            false,
            true,
            null,
            null,
            ViewportApplyMode.SYSTEM_EMULATION,
            ViewportTargetType.OFF,
            ViewportTargetSpec.off(),
            null,
            FontApplyMode.OFF,
            null,
            false,
            true,
            true,
            true,
            false,
            false,
            null,
        )
        val plain = AppListItem(
            "Plain",
            "com.example.plain",
            false,
            true,
            null,
            null,
            ViewportApplyMode.OFF,
            ViewportTargetType.OFF,
            ViewportTargetSpec.off(),
            null,
            FontApplyMode.OFF,
            null,
            false,
            true,
            false,
            true,
            false,
            false,
            null,
        )

        val items = listOf(modeOnly, plain)
        val configuredCount = items.count { it.configured }
        val configuredItems = AppListVisibleSections.filter(
            items,
            "",
            AppListPage.CONFIGURED_APPS,
        )

        assertEquals(configuredCount, configuredItems.size)
        assertEquals("com.example.mode", configuredItems[0].packageName)
    }
}
