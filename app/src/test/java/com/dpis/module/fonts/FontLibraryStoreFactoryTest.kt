package com.dpis.module.fonts

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FontLibraryStoreFactoryTest {
    @Test
    fun localStoreMigratesCatalogFromLegacySharedPreferences() {
        val fontPreferences = FakePrefs()
        val legacyPreferences = FakePrefs()
        assertTrue(legacyPreferences.edit().putString("font.library.entries", "[]").commit())
        val store = FontLibraryStoreFactory.createLocalFontLibraryStore(
            StoreContext(File("/tmp/dpis-font-store"), fontPreferences, legacyPreferences),
        )

        assertTrue(store.listFonts().isEmpty())
        assertEquals("[]", fontPreferences.getString("font.library.entries", null))
        assertFalse(legacyPreferences.contains("font.library.entries"))
    }

    @Test
    fun configStoreAdapterDelegatesTypefaceOperationsToInjectedModuleStore() {
        val moduleStore = DpisConfigStore(FakePrefs())
        val fontStore = FontLibraryStoreFactory.createFontLibraryConfigStore(moduleStore)
        val packageName = "com.example.target"

        assertTrue(fontStore.setTargetTypefaceId(packageName, "font_example"))
        assertEquals("font_example", fontStore.getTargetTypefaceId(packageName))
        assertEquals(
            moduleStore.getConfiguredPackages().filterNotNull().toSet(),
            fontStore.configuredPackages,
        )
        assertTrue(fontStore.clearTargetTypefaceId(packageName))
        assertEquals(null, fontStore.getTargetTypefaceId(packageName))
    }
}

private class StoreContext(
    private val fileDirectory: File,
    private val fontPreferences: SharedPreferences,
    private val legacyPreferences: SharedPreferences,
) : ContextWrapper(null) {
    override fun getFilesDir(): File = fileDirectory

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        when (name) {
            "font_library" -> fontPreferences
            DpisConfigStore.GROUP -> legacyPreferences
            else -> error("Unexpected preferences group: $name")
        }
}
