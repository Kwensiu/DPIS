package io.github.kwensiu.dpis.templates

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageConfigRepository
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties

object QuickTemplateApplyAdapters {
    fun from(
        store: DpisConfigStore,
        xposedConfigReady: () -> Boolean,
    ): QuickTemplateApplyCoordinator<TemplateConfigValue> = from(store, xposedConfigReady, null)

    fun from(
        store: DpisConfigStore,
        xposedConfigReady: () -> Boolean,
        onRuntimeSyncFailure: (() -> Unit)?,
    ): QuickTemplateApplyCoordinator<TemplateConfigValue> =
        from(store, xposedConfigReady, onRuntimeSyncFailure, PackageRuntimeProperties.shared)

    internal fun from(
        store: DpisConfigStore,
        xposedConfigReady: () -> Boolean,
        onRuntimeSyncFailure: (() -> Unit)?,
        runtimeProperties: PackageRuntimeProperties,
    ): QuickTemplateApplyCoordinator<TemplateConfigValue> = QuickTemplateApplyCoordinator(
        StoreConfigWriter(store),
        object : QuickTemplateApplyCoordinator.RuntimePublisher {
            override fun publish(packageName: String?) {
                runtimeProperties.syncAfterSaveAsync(packageName, store)
            }

            override fun publishSuccessfulPackages(packages: Collection<String?>) {
                runtimeProperties.syncSavedPackagesAsync(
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
