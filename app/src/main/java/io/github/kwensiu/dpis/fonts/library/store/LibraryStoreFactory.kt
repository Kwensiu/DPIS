package io.github.kwensiu.dpis.fonts.library.store

import android.content.Context
import io.github.kwensiu.dpis.config.DpisConfigStore
import java.io.File

internal object LibraryStoreFactory {
    private val PUBLIC_FONT_DIRECTORY = File("/data/local/tmp")
    private const val FONT_LIBRARY_GROUP = "font_library"

    fun createLocalFontLibraryStore(context: Context): LibraryStore {
        val fontLibraryPreferences =
            context.getSharedPreferences(FONT_LIBRARY_GROUP, Context.MODE_PRIVATE)
        val legacyPreferences =
            context.getSharedPreferences(DpisConfigStore.GROUP, Context.MODE_PRIVATE)
        return LibraryStore(
            fontLibraryPreferences,
            File(context.filesDir, "fonts"),
            PUBLIC_FONT_DIRECTORY,
            legacyPreferences,
        )
    }

    fun createFontLibraryConfigStore(store: DpisConfigStore): LibraryConfigStore {
        return LibraryConfigStore(
            object : LibraryConfigStore.Delegate {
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
