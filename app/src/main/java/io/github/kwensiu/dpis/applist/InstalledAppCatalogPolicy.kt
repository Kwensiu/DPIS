package io.github.kwensiu.dpis.applist

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.drawable.Drawable
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageIdentity
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.SystemFrameworkScope
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import java.util.Locale

object InstalledAppCatalogPolicy {
        @JvmStatic
        fun unresolvedCatalogLabel(applicationInfo: ApplicationInfo?, packageName: String): String {
            val nonLocalized = applicationInfo?.nonLocalizedLabel?.toString()?.trim()
            return if (!nonLocalized.isNullOrEmpty()) nonLocalized else packageName
        }

        @JvmStatic
        fun catalogLocaleTag(locale: Locale?): String =
            (locale ?: Locale.getDefault()).toLanguageTag()

        @JvmStatic
        fun buildCatalogSnapshot(
            packages: List<PackageInfo>,
            selfPackageName: String,
            cachedLabels: CatalogLabelCacheSnapshot,
            localeTag: String,
        ): List<InstalledAppCatalogItem> =
            packages.mapNotNull { packageInfo ->
                val unresolved = unresolvedCatalogLabel(
                    packageInfo.applicationInfo,
                    packageInfo.packageName,
                )
                val cached = cachedLabels.resolvedLabel(
                    localeTag,
                    packageInfo.packageName,
                    packageInfo.lastUpdateTime,
                )
                createCatalogItem(
                    packageInfo,
                    selfPackageName,
                    cached ?: unresolved,
                    labelResolved = cached != null,
                )
            }.let(::sortedCatalog)

    @JvmStatic
    fun filterInstalledPackagesForUser(
        packages: List<PackageInfo>,
        userId: Int,
    ): List<PackageInfo> {
        if (userId < 0) return emptyList()
        return packages.filter { packageInfo ->
            val uid = packageInfo.applicationInfo?.uid ?: return@filter false
            uid >= 0 && uid / PER_USER_RANGE == userId
        }
    }

        @JvmStatic
        fun resolveCatalogItemLabels(
            items: List<InstalledAppCatalogItem>,
            loadLabel: (ApplicationInfo) -> String?,
        ): List<InstalledAppCatalogItem> =
            items.map { item ->
                if (item.labelResolved) {
                    item
                } else {
                    val label = loadLabel(item.applicationInfo)?.trim().orEmpty()
                    if (label.isEmpty()) item else item.withResolvedLabel(label)
                }
            }.let(::sortedCatalog)

    private const val PER_USER_RANGE = 100000

        private fun sortedCatalog(items: List<InstalledAppCatalogItem>): List<InstalledAppCatalogItem> =
            items.sortedWith(
                compareBy<InstalledAppCatalogItem> { it.label.lowercase(Locale.ROOT) }
                    .thenBy { it.packageName },
            )


        @JvmStatic
        fun persistableLabelRecords(
            catalog: List<InstalledAppCatalogItem>,
        ): Map<String, CatalogLabelRecord> {
            val records = LinkedHashMap<String, CatalogLabelRecord>()
            for (item in catalog) {
                if (!item.labelResolved) continue
                val label = item.label.trim()
                if (label.isEmpty()) continue
                records[item.packageName] = CatalogLabelRecord(label, item.lastUpdateTime)
            }
            return records
        }

        @JvmStatic
        fun mergePersistedLabelRecords(
            existing: CatalogLabelCacheSnapshot,
            localeTag: String,
            installedPackages: Set<String>,
            updates: Map<String, CatalogLabelRecord>,
        ): Map<String, CatalogLabelRecord> {
            val merged = LinkedHashMap<String, CatalogLabelRecord>()
            if (existing.localeTag == localeTag) {
                existing.records.forEach { (packageName, record) ->
                    if (packageName in installedPackages) {
                        merged[packageName] = record
                    }
                }
            }
            updates.forEach { (packageName, record) ->
                if (packageName in installedPackages) {
                    merged[packageName] = record
                }
            }
            return merged
        }

        @JvmStatic
        fun createCatalogItem(
            packageInfo: PackageInfo,
            selfPackageName: String,
            label: String,
            labelResolved: Boolean,
        ): InstalledAppCatalogItem? {
            val packageName = packageInfo.packageName
            if (packageName.isBlank() || packageName == selfPackageName) return null
            val applicationInfo = packageInfo.applicationInfo
                ?: ApplicationInfo().also { it.packageName = packageName }
            return InstalledAppCatalogItem(
                label,
                packageName,
                isSystemApp(applicationInfo),
                false,
                applicationInfo,
                null,
                packageInfo.firstInstallTime,
                packageInfo.lastUpdateTime,
                labelResolved,
            )
        }

        private fun configuredPackagesMissingFromCatalog(
            configuredPackages: Set<String>,
            catalog: List<InstalledAppCatalogItem>,
        ): List<String> {
            if (configuredPackages.isEmpty()) return emptyList()
            val installedPackages = catalog.mapTo(HashSet()) { it.packageName }
            return configuredPackages.filterNotTo(ArrayList()) { it in installedPackages }.sorted()
        }

        /**
         * Validates only candidates recovered from persistent state, avoiding store reads for
         * every ordinary installed application.
         */
        @JvmStatic
        fun userVisibleConfiguredPackages(store: DpisConfigStore?): Set<String> =
            collectUserVisibleConfiguredPackages(store, null, false, store?.getConfiguredPackages().orEmpty())

        /**
         * Keeps scope-only packages aligned with the home configured-app count.
         * A known scope is user-visible configured state even when no package
         * field has been persisted yet.
         */
        @JvmStatic
        fun userVisibleConfiguredPackages(
            store: DpisConfigStore?,
            scopePackages: Set<String>?,
            scopeKnown: Boolean,
        ): Set<String> = collectUserVisibleConfiguredPackages(
            store,
            scopePackages,
            scopeKnown,
            store?.getConfiguredPackages().orEmpty(),
        )

        private fun collectUserVisibleConfiguredPackages(
            store: DpisConfigStore?,
            scopePackages: Set<String>?,
            scopeKnown: Boolean,
            storedCandidates: Set<String?>,
        ): Set<String> {
            val configured = HashSet<String>()
            if (store != null) {
                for (packageName in storedCandidates) {
                    if (packageName != null &&
                        !SystemFrameworkScope.isFrameworkScopePackage(packageName) &&
                        store.hasUserVisiblePackageConfig(store.packageIdentity(packageName))
                    ) {
                        configured += packageName
                    }
                }
            }
            if (scopeKnown) {
                scopePackages.orEmpty()
                    .filterNotTo(configured) { SystemFrameworkScope.isFrameworkScopePackage(it) }
            }
            return configured
        }

        @JvmStatic
        fun countUserVisibleConfiguredPackages(
            store: DpisConfigStore?,
            scopeState: ScopeState?,
        ): Int {
            val safeScopeState = scopeState ?: ScopeState(emptySet(), false)
            return userVisibleConfiguredPackages(
                store,
                safeScopeState.packages,
                safeScopeState.known,
            ).size
        }

        /** An unconfigured row has no persisted package state to decode. */
        @JvmStatic
        fun createUnconfiguredAppListItem(
            label: String,
            packageName: String,
            inScope: Boolean,
            scopeKnown: Boolean,
            systemApp: Boolean,
            hyperOsNativeProxyCandidate: Boolean,
            installed: Boolean,
        ): AppListItem = AppListItem(
            label,
            packageName,
            inScope,
            scopeKnown,
            null,
            null,
            ViewportApplyMode.OFF,
            ViewportTargetType.OFF,
            ViewportTargetSpec.off(),
            null,
            FontApplyMode.OFF,
            null,
            false,
            null,
            true,
            isUserVisibleConfiguredPackage(
                null,
                packageName,
                scopeKnown,
                inScope,
            ),
            installed,
            systemApp,
            hyperOsNativeProxyCandidate,
            null,
        )

        @JvmStatic
        fun createAppListItem(
            store: DpisConfigStore?,
            scopePackages: Set<String>?,
            scopeKnown: Boolean,
            label: String,
            packageName: String,
            systemApp: Boolean,
            hyperOsNativeProxyCandidate: Boolean,
            installed: Boolean,
            icon: Drawable?,
        ): AppListItem {
            val identity = store?.packageIdentity(packageName)
            val viewportWidth = store?.getTargetViewportWidthDp(packageName)
            val viewportScale = store?.getTargetViewportScaleMilliPercent(packageName)
            val targetSpec = store?.getTargetViewportSpec(packageName) ?: ViewportTargetSpec.off()
            val targetType = store?.getTargetViewportType(packageName) ?: ViewportTargetType.OFF
            val viewportMode = store?.getTargetViewportApplyMode(packageName) ?: ViewportApplyMode.OFF
            val fontScale = store?.getTargetFontScalePercent(packageName)
            val fontMode = store?.getTargetFontApplyMode(packageName) ?: FontApplyMode.OFF
            val typefaceId = store?.getTargetTypefaceId(packageName)
            val fontHookDomainsRaw = store?.getPackageFontHookDomainsRaw(packageName)
            val appSpecificConfigActive = store?.hasTargetAppSpecificConfig(packageName) == true
            val wechatDpi = store?.getWechatDpi(packageName)
            val dpisEnabled = store?.isTargetDpisEnabled(packageName) != false
            val inScope = scopePackages?.contains(packageName) == true
            val configured = if (store != null && identity != null) {
                isUserVisibleConfiguredPackage(store, identity, scopeKnown, inScope)
            } else {
                isUserVisibleConfiguredPackage(null, packageName, scopeKnown, inScope)
            }
            return AppListItem(
                label,
                packageName,
                inScope,
                scopeKnown,
                viewportWidth,
                viewportScale,
                viewportMode,
                targetType,
                targetSpec,
                fontScale,
                fontMode,
                typefaceId,
                appSpecificConfigActive,
                wechatDpi,
                dpisEnabled,
                configured,
                installed,
                systemApp,
                hyperOsNativeProxyCandidate,
                fontHookDomainsRaw,
                icon,
            )
        }

        @JvmStatic
        fun toAppListItems(
            catalog: List<InstalledAppCatalogItem>,
            store: DpisConfigStore?,
            scopePackages: Set<String>?,
            scopeKnown: Boolean,
        ): List<AppListItem> {
            val storedCandidates = store?.getConfiguredPackages().orEmpty()
            val configuredPackages = collectUserVisibleConfiguredPackages(
                store,
                scopePackages,
                scopeKnown,
                storedCandidates,
            )
            val result = ArrayList<AppListItem>(catalog.size)
            for (item in catalog) {
                val inScope = scopePackages?.contains(item.packageName) == true
                // Disabled-only packages can still offer Enable on All Apps.
                val listItem =
                    if (item.packageName in configuredPackages ||
                        (item.packageName in storedCandidates &&
                            store?.hasRealPackageConfig(item.packageName) == true)
                    ) {
                    createAppListItem(
                        store,
                        scopePackages,
                        scopeKnown,
                        item.label,
                        item.packageName,
                        item.systemApp,
                        item.hyperOsNativeProxyCandidate,
                        true,
                        null,
                    )
                } else {
                    createUnconfiguredAppListItem(
                        item.label,
                        item.packageName,
                        inScope,
                        scopeKnown,
                        item.systemApp,
                        item.hyperOsNativeProxyCandidate,
                        true,
                    )
                }
                listItem.firstInstallTime = item.firstInstallTime
                listItem.lastUpdateTime = item.lastUpdateTime
                result += listItem
            }
            for (packageName in configuredPackagesMissingFromCatalog(configuredPackages, catalog)) {
                result += createAppListItem(
                    store,
                    scopePackages,
                    scopeKnown,
                    packageName,
                    packageName,
                    false,
                    false,
                    false,
                    null,
                )
            }
            return result
        }

    fun isUserVisibleConfiguredPackage(
        store: DpisConfigStore?,
        identity: PackageIdentity,
        scopeKnown: Boolean,
        inScope: Boolean,
    ): Boolean =
        !SystemFrameworkScope.isFrameworkScopePackage(identity.packageName) &&
                ((scopeKnown && inScope) || store?.hasUserVisiblePackageConfig(identity) == true)

        @JvmStatic
        fun isUserVisibleConfiguredPackage(
            store: DpisConfigStore?,
            packageName: String,
            scopeKnown: Boolean,
            inScope: Boolean,
        ): Boolean =
            !SystemFrameworkScope.isFrameworkScopePackage(packageName) &&
                ((scopeKnown && inScope) || store?.hasUserVisiblePackageConfig(packageName) == true)

        @JvmStatic
        fun shouldUseLauncherVisibilityFallback(
            packageNames: Collection<String>?,
            selfPackageName: String,
        ): Boolean = packageNames.isNullOrEmpty() || packageNames.none {
            it != selfPackageName
        }

        @JvmStatic
        fun isInstalledCatalogChangeAction(action: String?): Boolean = when (action) {
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_CHANGED,
            Intent.ACTION_PACKAGE_REPLACED,
            Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE,
            Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE,
            -> true
            else -> false
        }

        @JvmStatic
        fun shouldInvalidateInstalledCatalog(action: String?): Boolean =
            isInstalledCatalogChangeAction(action) || action == Intent.ACTION_LOCALE_CHANGED

        private fun isSystemApp(applicationInfo: ApplicationInfo): Boolean =
            applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
                applicationInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0
}
