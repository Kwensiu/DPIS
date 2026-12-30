package io.github.kwensiu.dpis.applist

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.Process
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.root.RootInstalledPackageProvider
import io.github.kwensiu.dpis.root.RootInstalledPackageResolver
import io.github.kwensiu.dpis.root.RootShellInstalledPackageProvider
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

interface InstalledAppSource {
    fun load(): List<PackageInfo>
}

/**
 * Loads packages for the DPIS process user. Root supplies the authoritative user package set;
 * PackageManager remains a compatibility fallback for devices without root access.
 */
class RootPreferredInstalledAppSource(
    private val packageManager: PackageManager,
    private val selfPackageName: String,
    private val userId: Int,
    private val rootPackageProvider: RootInstalledPackageProvider =
        RootShellInstalledPackageProvider(),
) : InstalledAppSource {
    override fun load(): List<PackageInfo> {
        val rootPackageNames = FutureTask {
            traceAppList("DPIS.AppList.rootPackages") { rootPackageProvider.queryPackageNames(userId) }
        }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ROOT_QUERY_TIMEOUT_MILLIS)
        thread(isDaemon = true, name = "dpis-root-package-names-$userId") { rootPackageNames.run() }

        val packageManagerPackages: List<PackageInfo>
        val rootNames = try {
            packageManagerPackages = traceAppList("DPIS.AppList.packageManager") {
                queryPackageManager()
            }
            try {
                val remainingNanos = (deadline - System.nanoTime()).coerceAtLeast(0L)
                rootPackageNames.get(remainingNanos, TimeUnit.NANOSECONDS)
            } catch (_: TimeoutException) {
                DpisLog.w("installed package root provider timed out: user=$userId")
                null
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            } catch (exception: ExecutionException) {
                DpisLog.e("installed package root provider failed: user=$userId", exception.cause)
                null
            }
        } finally {
            rootPackageNames.cancel(true)
        }
        if (rootNames != null) {
            val packageMetadata = packageManagerPackages.associateBy(PackageInfo::packageName)
            val rootPackages = rootNames.mapNotNull(packageMetadata::get)
            DpisLog.i(
                "installed packages loaded from root provider: user=$userId, " +
                    "result=${rootPackages.size}",
            )
            return rootPackages
        }
        var packages = packageManagerPackages
        DpisLog.i("installed packages root user set unavailable: user=$userId")
        if (InstalledAppCatalogPolicy.shouldUseLauncherVisibilityFallback(
                packages.map { it.packageName },
                selfPackageName,
            )
        ) {
            packages = mergeLauncherPackages(packages)
            DpisLog.i("launcher visibility fallback returned: size=${packages.size}")
        }
        packages = InstalledAppCatalogPolicy.filterInstalledPackagesForUser(packages, userId)
        DpisLog.i(
            "installed packages loaded from PackageManager fallback: " +
                    "user=$userId, size=${packages.size}",
        )
        return packages
    }

    private fun queryPackageManager(): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getInstalledPackages(0)
        }

    private fun mergeLauncherPackages(installedPackages: List<PackageInfo>): List<PackageInfo> {
        val merged = LinkedHashMap<String, PackageInfo>()
        installedPackages.forEach { packageInfo ->
            merged[packageInfo.packageName] = packageInfo
        }
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launcherActivities: List<ResolveInfo> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    launcherIntent,
                    PackageManager.ResolveInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(launcherIntent, 0)
            }
        launcherActivities.forEach { resolveInfo ->
            val application = resolveInfo.activityInfo?.applicationInfo ?: return@forEach
            if (merged.containsKey(application.packageName)) return@forEach
            merged[application.packageName] = packageInfoForLauncherFallback(application)
        }
        return merged.values.toList()
    }

    private fun packageInfoForLauncherFallback(application: ApplicationInfo): PackageInfo {
        val queried = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    application.packageName,
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(application.packageName, 0)
            }
        }.getOrNull()
        if (queried != null) return queried
        return PackageInfo().also {
            it.packageName = application.packageName
            it.applicationInfo = application
        }
    }

    companion object {
        fun forContext(context: Context): RootPreferredInstalledAppSource =
            RootPreferredInstalledAppSource(
                context.packageManager,
                context.packageName,
                Process.myUid() / USER_ID_RANGE,
            )

        private const val ROOT_QUERY_TIMEOUT_MILLIS =
            RootInstalledPackageResolver.COMMAND_TIMEOUT_MILLIS + 250L
        private const val USER_ID_RANGE = 100000
    }
}
