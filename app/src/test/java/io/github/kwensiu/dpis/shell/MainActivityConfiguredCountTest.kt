package io.github.kwensiu.dpis.shell

import io.github.kwensiu.dpis.FakePrefs

import io.github.kwensiu.dpis.applist.InstalledAppCatalogPolicy
import io.github.kwensiu.dpis.applist.ScopeState
import io.github.kwensiu.dpis.config.DpisConfigStore
import org.junit.Assert.assertEquals
import org.junit.Test

class MainActivityConfiguredCountTest {
    @Test
    fun configuredCountIncludesSavedConfigAndKnownScopeOnly() {
        val prefs = FakePrefs()
        prefs.edit()
            .putInt("viewport.com.example.saved.width_dp", 360)
            .commit()
        val store = DpisConfigStore(prefs)

        assertEquals(
            2,
            InstalledAppCatalogPolicy.countUserVisibleConfiguredPackages(
                store,
                ScopeState(
                    setOf("com.example.injected", "com.example.saved"),
                    true,
                ),
            ),
        )
    }

    @Test
    fun configuredCountDoesNotInferUnknownLegacyScope() {
        assertEquals(
            0,
            InstalledAppCatalogPolicy.countUserVisibleConfiguredPackages(
                null,
                ScopeState(setOf("com.example.legacy"), false),
            ),
        )
    }

    @Test
    fun configuredCountExcludesSystemFrameworkScopeAliases() {
        assertEquals(
            1,
            InstalledAppCatalogPolicy.countUserVisibleConfiguredPackages(
                null,
                ScopeState(
                    setOf("system", "android", "com.example.injected"),
                    true,
                ),
            ),
        )
    }

    @Test
    fun configuredCountMatchesKnownScopeOnlyPackage() {
        assertEquals(
            1,
            InstalledAppCatalogPolicy.countUserVisibleConfiguredPackages(
                null,
                ScopeState(setOf("com.example.injected"), true),
            ),
        )
    }
}
