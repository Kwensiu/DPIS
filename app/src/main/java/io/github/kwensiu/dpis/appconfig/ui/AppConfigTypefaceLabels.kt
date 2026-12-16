package io.github.kwensiu.dpis.appconfig.ui

import android.content.Context
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.fonts.library.model.LibraryEntry
import io.github.kwensiu.dpis.fonts.runtime.SystemFontRegistry
import io.github.kwensiu.dpis.fonts.library.store.LibraryStoreFactory

/** Formats the typeface selector label for Compose editors. */
object AppConfigTypefaceLabels {
    fun selectorText(context: Context, selectedTypefaceId: String?): String {
        return context.getString(
            R.string.dialog_typeface_selector_value,
            resolveDisplayText(context, selectedTypefaceId),
        )
    }

    private fun resolveDisplayText(context: Context, selectedTypefaceId: String?): String {
        if (selectedTypefaceId.isNullOrBlank()) {
            return context.getString(R.string.dialog_typeface_default)
        }
        for (entry in SystemFontRegistry.listRecommendedFonts()) {
            if (selectedTypefaceId == entry.id()) {
                return entry.displayName()
            }
        }
        for (entry in listFontLibraryEntries(context)) {
            if (selectedTypefaceId == entry.id) {
                return entry.displayName.orEmpty()
            }
        }
        return context.getString(R.string.dialog_typeface_missing_named, selectedTypefaceId)
    }

    private fun listFontLibraryEntries(context: Context): List<LibraryEntry> {
        return LibraryStoreFactory.createLocalFontLibraryStore(context).listFonts()
    }
}
