package com.dpis.module.fonts

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.dpis.module.config.DpisConfigStore
import java.io.File

internal object FontLibraryStoreFactory {
    private val PUBLIC_FONT_DIRECTORY = File("/data/local/tmp")
    private const val FONT_LIBRARY_GROUP = "font_library"

    fun createLocalFontLibraryStore(context: Context): FontLibraryStore {
        val fontLibraryPreferences =
            context.getSharedPreferences(FONT_LIBRARY_GROUP, Context.MODE_PRIVATE)
        val legacyPreferences =
            context.getSharedPreferences(DpisConfigStore.GROUP, Context.MODE_PRIVATE)
        return FontLibraryStore(
            fontLibraryPreferences,
            File(context.filesDir, "fonts"),
            PUBLIC_FONT_DIRECTORY,
            legacyPreferences,
        )
    }

    fun createFontLibraryConfigStore(store: DpisConfigStore): FontLibraryConfigStore {
        return FontLibraryConfigStore(
            object : FontLibraryConfigStore.Delegate {
                override fun clearTargetTypefaceId(packageName: String?): Boolean =
                    packageName?.let(store::clearTargetTypefaceId) == true

                override fun getConfiguredPackages(): Set<String> =
                    store.getConfiguredPackages().filterNotNull().toSet()

                override fun getTargetTypefaceId(packageName: String?): String? =
                    packageName?.let(store::getTargetTypefaceId)

                override fun setTargetTypefaceId(
                    packageName: String?,
                    typefaceId: String?,
                ): Boolean =
                    packageName != null && store.setTargetTypefaceId(
                        packageName,
                        typefaceId,
                    )
            },
        )
    }
}
