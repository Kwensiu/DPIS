package io.github.kwensiu.dpis.appconfig

import android.content.Context
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.PackageConfigRepository
import io.github.kwensiu.dpis.templates.GlobalPrefillStore
import io.github.kwensiu.dpis.templates.TemplateConfigValue

/** Resolves the global prefill preview applied to an app editor without exposing its storage. */
object AppConfigPrefillPreview {
    @JvmStatic fun resolveForEditor(
        context: Context?,
        item: AppListItem?,
        store: DpisConfigStore?,
    ): AppListItem? {
        if (context == null) return item
        val globalPrefill = GlobalPrefillStore(
            context.getSharedPreferences(DpisConfigStore.GROUP, Context.MODE_PRIVATE),
        ).read()
        return applyIfEligible(item, store, globalPrefill)
    }

    @JvmStatic fun applyIfEligible(
        item: AppListItem?,
        store: DpisConfigStore?,
        globalPrefill: TemplateConfigValue?,
    ): AppListItem? = if (store == null) item else applyIfEligible(
        item,
        PackageConfigRepository(store),
        globalPrefill,
    )

    private fun applyIfEligible(
        item: AppListItem?,
        packageConfigRepository: PackageConfigRepository?,
        globalPrefill: TemplateConfigValue?,
    ): AppListItem? {
        if (item == null || packageConfigRepository == null || globalPrefill?.hasAnyValue() != true) {
            return item
        }
        return if (packageConfigRepository.hasRealPackageConfig(item.packageName)
            || packageConfigRepository.hasConfiguredPackage(item.packageName)
        ) {
            item
        } else {
            item.withGlobalPrefillPreview(globalPrefill)
        }
    }
}
