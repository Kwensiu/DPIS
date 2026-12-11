package com.dpis.module.templates

import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.PackageConfigRepository
import com.dpis.module.runtime.delivery.PackageRuntimeProperties

object QuickTemplateApplyAdapters {
    fun from(
        store: DpisConfigStore,
        xposedConfigReady: () -> Boolean,
    ): QuickTemplateApplyCoordinator<TemplateConfigValue> = from(store, xposedConfigReady, null)

    fun from(
        store: DpisConfigStore,
        xposedConfigReady: () -> Boolean,
        onRuntimeSyncFailure: (() -> Unit)?,
    ): QuickTemplateApplyCoordinator<TemplateConfigValue> = QuickTemplateApplyCoordinator(
        StoreConfigWriter(store),
        object : QuickTemplateApplyCoordinator.RuntimePublisher {
            override fun publish(packageName: String?) {
                PackageRuntimeProperties.shared.syncAfterSaveAsync(packageName, store)
            }

            override fun publishSuccessfulPackages(packages: Collection<String?>) {
                PackageRuntimeProperties.shared.syncSavedPackagesAsync(
                    packages.filterNotNull(),
                    store,
                ) { failures ->
                    if (failures > 0) onRuntimeSyncFailure?.invoke()
                }
            }
        },
        xposedConfigReady,
    )

    private class StoreConfigWriter(store: DpisConfigStore) :
        QuickTemplateApplyCoordinator.ConfigWriter<TemplateConfigValue?> {
        private val packageConfigRepository = PackageConfigRepository(store)

        override fun hasRealPackageConfig(packageName: String?): Boolean =
            packageConfigRepository.hasRealPackageConfig(packageName)

        override fun writePackageTemplateConfigValue(
            packageName: String?,
            value: TemplateConfigValue?,
        ): Boolean = packageConfigRepository.writePackageTemplateConfigValue(packageName, value)
    }
}
