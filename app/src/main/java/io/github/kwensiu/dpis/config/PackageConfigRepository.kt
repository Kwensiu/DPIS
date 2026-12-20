package io.github.kwensiu.dpis.config

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.templates.TemplateConfigValue

class PackageConfigRepository(private val store: DpisConfigStore?) {
    fun hasRealPackageConfig(packageName: String?): Boolean =
        store?.hasRealPackageConfig(packageName) == true

    fun hasConfiguredPackage(packageName: String?): Boolean =
        packageName != null && store?.getConfiguredPackages()?.contains(packageName) == true

    fun writePackageTemplateConfigValue(
        packageName: String?,
        value: TemplateConfigValue?,
    ): Boolean = store?.writePackageTemplateConfigValue(packageName, value) == true
}
