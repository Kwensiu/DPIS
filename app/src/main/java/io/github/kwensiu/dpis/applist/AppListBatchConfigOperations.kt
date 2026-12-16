package io.github.kwensiu.dpis.applist

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery

/** Owns persisted app-list batch changes and their runtime property follow-up. */
internal class AppListBatchConfigOperations(
    private val runtimeProperties: PackageRuntimeProperties = PackageRuntimeProperties.shared,
    private val publishRuntimeConfig: () -> Unit = RuntimeConfigDelivery::publishLocalSnapshotAfterSave,
) {
    fun resetPackages(packages: Collection<String>, store: DpisConfigStore, onSyncComplete: (Int) -> Unit): Boolean {
        if (!store.clearTargetPackageConfigs(packages)) return false
        runtimeProperties.syncAfterPackageClearAsync(packages, store, onSyncComplete)
        publishRuntimeConfig()
        return true
    }

    fun setPackagesEnabled(
        packages: Collection<String>,
        enabled: Boolean,
        store: DpisConfigStore,
        onSyncComplete: (Int) -> Unit,
    ): Set<String> {
        val updatedPackages = LinkedHashSet<String>()
        packages.forEach { packageName ->
            if (store.setTargetDpisEnabled(packageName, enabled)) updatedPackages += packageName
        }
        runtimeProperties.syncSavedPackagesAsync(updatedPackages, store, onSyncComplete)
        publishRuntimeConfig()
        return updatedPackages
    }
}
