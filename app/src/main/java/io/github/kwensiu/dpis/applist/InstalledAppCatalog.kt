package io.github.kwensiu.dpis.applist

import android.content.Context
import android.content.pm.PackageManager
import io.github.kwensiu.dpis.diagnostics.DpisLog
import java.io.File

class InstalledAppCatalog(
    private val host: Host,
    private val labelStore: InstalledAppCatalogLabelStore? = null,
) {
    interface Host {
        fun getPackageManager(): PackageManager

        fun getInstalledAppSource(): InstalledAppSource

        fun getSelfPackageName(): String

        fun getCatalogLocaleTag(): String
    }

    class ContextHost(private val context: Context) : Host {
        override fun getPackageManager(): PackageManager = context.packageManager

        override fun getInstalledAppSource(): InstalledAppSource =
            RootPreferredInstalledAppSource.forContext(context)

        override fun getSelfPackageName(): String = context.packageName

        override fun getCatalogLocaleTag(): String {
            val locales = context.resources.configuration.locales
            return InstalledAppCatalogPolicy.catalogLocaleTag(
                if (locales.isEmpty) null else locales[0],
            )
        }
    }

    private val installedAppCatalogLock = Any()
    private val installedAppCatalogBuildLock = Any()

    private var installedAppCatalog: List<InstalledAppCatalogItem> = emptyList()
    private var catalogInvalidated = true

    fun invalidate() {
        synchronized(installedAppCatalogLock) {
            catalogInvalidated = true
        }
    }

    fun labelsResolved(): Boolean = synchronized(installedAppCatalogLock) {
        installedAppCatalog.isNotEmpty() && installedAppCatalog.all { it.labelResolved }
    }

    /** Returns the cached raw catalog; label resolution is a separate pass for the app list. */
    fun loadInstalledAppCatalog(forceInstalledAppCatalogReload: Boolean): List<InstalledAppCatalogItem> =
        getInstalledAppCatalog(forceInstalledAppCatalogReload)

    /** Complete catalog with resolved labels for consumers that display the whole list at once. */
    fun loadResolvedInstalledAppCatalog(
        forceInstalledAppCatalogReload: Boolean,
    ): List<InstalledAppCatalogItem> {
        getInstalledAppCatalog(forceInstalledAppCatalogReload)
        return resolveCatalogLabels(host.getPackageManager())
    }

    fun resolveInstalledAppLabels(): List<InstalledAppCatalogItem> =
        resolveCatalogLabels(host.getPackageManager())

    private fun getInstalledAppCatalog(
        forceReload: Boolean,
    ): List<InstalledAppCatalogItem> {
        synchronized(installedAppCatalogLock) {
            if (!forceReload && isCatalogCacheFresh()) {
                DpisLog.i("installed app catalog cache hit: size=${installedAppCatalog.size}")
                return installedAppCatalog
            }
        }
        synchronized(installedAppCatalogBuildLock) {
            synchronized(installedAppCatalogLock) {
                if (!forceReload && isCatalogCacheFresh()) {
                    return installedAppCatalog
                }
            }

            val installedPackages = host.getInstalledAppSource().load()
            DpisLog.i(
                "installed app catalog source returned: size=${installedPackages.size}, " +
                        "forceReload=$forceReload",
            )

            val cachedLabels = labelStore?.load() ?: CatalogLabelCacheSnapshot.EMPTY
            val snapshot = InstalledAppCatalogPolicy.buildCatalogSnapshot(
                installedPackages,
                host.getSelfPackageName(),
                cachedLabels,
                host.getCatalogLocaleTag(),
            )
            val reusedLabels = snapshot.count { it.labelResolved }
            DpisLog.i(
                "installed app catalog rebuilt: raw=${installedPackages.size}, " +
                    "catalog=${snapshot.size}, reusedLabels=$reusedLabels",
            )
            synchronized(installedAppCatalogLock) {
                installedAppCatalog = snapshot
                catalogInvalidated = false
                return installedAppCatalog
            }
        }
    }

    private fun resolveCatalogLabels(packageManager: PackageManager): List<InstalledAppCatalogItem> {
        synchronized(installedAppCatalogBuildLock) {
            val current = synchronized(installedAppCatalogLock) { installedAppCatalog }
            if (current.isEmpty() || current.all { it.labelResolved }) {
                return current
            }
            val resolved = InstalledAppCatalogPolicy.resolveCatalogItemLabels(
                current,
            ) { applicationInfo ->
                try {
                    packageManager.getApplicationLabel(applicationInfo).toString()
                } catch (_: RuntimeException) {
                    null
                }
            }
            synchronized(installedAppCatalogLock) {
                if (catalogInvalidated) {
                    return current
                }
                installedAppCatalog = resolved
            }
            persistResolvedLabels(resolved)
            return resolved
        }
    }

    private fun persistResolvedLabels(catalog: List<InstalledAppCatalogItem>) {
        val store = labelStore ?: return
        store.mergeReplace(
            host.getCatalogLocaleTag(),
            catalog.mapTo(HashSet()) { it.packageName },
            InstalledAppCatalogPolicy.persistableLabelRecords(catalog),
        )
    }

    private fun isCatalogCacheFresh(): Boolean =
        !catalogInvalidated && installedAppCatalog.isNotEmpty()

    companion object {
        @JvmStatic
        fun labelStore(context: Context): InstalledAppCatalogLabelStore {
            val filesDir = context.applicationContext?.filesDir ?: context.filesDir
            return InstalledAppCatalogLabelStore.shared(
                File(filesDir, InstalledAppCatalogLabelStore.FILE_NAME),
            )
        }
    }
}
