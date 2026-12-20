package io.github.kwensiu.dpis.fonts.ui

import android.content.Context
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.library.store.LibraryConfigStore
import io.github.kwensiu.dpis.fonts.library.store.LibraryStoreFactory
import io.github.kwensiu.dpis.runtime.ConfigStoreFactory
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery

/** Font-library actions that cross into shared runtime configuration and delivery. */
internal interface FontLibraryRuntimeActions {
    fun createLibraryConfigStore(): LibraryConfigStore

    fun publishFontLibraryChanges()

    fun synchronizeTypeface(packageName: String, onComplete: (Boolean) -> Unit)

    fun synchronizeTypefaces(packages: Collection<String>, onComplete: (Int) -> Unit)
}

internal class FontLibraryRuntimeCoordinator(context: Context) : FontLibraryRuntimeActions {
    // Keep local config-store creation after LibraryStore has performed legacy catalog migration.
    private val moduleConfigStore: DpisConfigStore by lazy {
        ConfigStoreFactory.createLocalModuleConfigStore(context)
    }

    override fun createLibraryConfigStore(): LibraryConfigStore =
        LibraryStoreFactory.createFontLibraryConfigStore(moduleConfigStore)

    override fun publishFontLibraryChanges() {
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
    }

    override fun synchronizeTypeface(packageName: String, onComplete: (Boolean) -> Unit) {
        PackageRuntimeProperties.shared.syncTypefaceAsync(packageName, moduleConfigStore, onComplete)
    }

    override fun synchronizeTypefaces(packages: Collection<String>, onComplete: (Int) -> Unit) {
        PackageRuntimeProperties.shared.syncTypefacesAsync(packages, moduleConfigStore, onComplete)
    }
}
