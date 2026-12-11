package com.dpis.module.templates

import com.dpis.module.config.DpisConfigStore
import com.dpis.module.config.PackageConfigRepository
import com.dpis.module.runtime.delivery.PackageRuntimeProperties

object QuickTemplateApplyAdapters {
    fun from(
        store: DpisConfigStore,
        xposedConfigReady: () -> Boolean,
    ): QuickTemplateApplyCoordinator<TemplateConfigValue> = QuickTemplateApplyCoordinator(
        StoreConfigWriter(store),
        { packageName ->
            PackageRuntimeProperties.shared.syncAsync(packageName, store, clearMissingFontScale = true)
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
