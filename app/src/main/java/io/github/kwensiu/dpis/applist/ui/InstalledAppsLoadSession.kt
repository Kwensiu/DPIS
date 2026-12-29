package io.github.kwensiu.dpis.applist.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.applist.AppListLoadResult
import io.github.kwensiu.dpis.applist.InstalledAppCatalog
import io.github.kwensiu.dpis.applist.InstalledAppCatalogItem
import io.github.kwensiu.dpis.applist.InstalledAppCatalogPolicy
import io.github.kwensiu.dpis.applist.ScopeState
import io.github.kwensiu.dpis.applist.markAppListTrace
import io.github.kwensiu.dpis.applist.traceAppList
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.ui.MainUiState
import io.github.kwensiu.dpis.ui.MainViewModel

/**
 * Owns Xiaomi installed-apps permission gating, catalog load, and Xposed
 * scope snapshot.
 */
class InstalledAppsLoadSession(
    private val activity: MainActivity,
    private val dispatchInstalledAppsLoad: (Boolean) -> Unit,
    private val dispatchInstalledAppsLoadSnapshot: (Int, AppListLoadResult?) -> Unit,
    private val dispatchInstalledAppsLoadFinished: (Int, AppListLoadResult?) -> Unit,
) {
    private val catalog by lazy {
        InstalledAppCatalog(
            InstalledAppCatalog.ContextHost(activity),
            InstalledAppCatalog.labelStore(activity),
        )
    }

    private var permissionRequestInFlight = false
    private var pendingLoadAfterPermission = false
    private var pendingLoadAfterWorkspace = false
    private var permissionRequestCompleted = false
    private var packageChangesRegistered = false

    private val packageCatalogReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!InstalledAppCatalogPolicy.shouldInvalidateInstalledCatalog(intent?.action)) {
                return
            }
            catalog.invalidate()
            requestLoad(true)
        }
    }

    fun attachPackageCatalogMonitor() {
        if (packageChangesRegistered) return
        val applicationContext = activity.applicationContext
        ContextCompat.registerReceiver(
            applicationContext,
            packageCatalogReceiver,
            packageCatalogFilter(),
            ContextCompat.RECEIVER_EXPORTED,
        )
        ContextCompat.registerReceiver(
            applicationContext,
            packageCatalogReceiver,
            externalCatalogFilter(),
            ContextCompat.RECEIVER_EXPORTED,
        )
        packageChangesRegistered = true
    }

    fun requestLoad(forceInstalledAppCatalogReload: Boolean) {
        if (!canLoadInstalledApps()) {
            if (DpisApplication.isOnboardingCompleted()) {
                pendingLoadAfterWorkspace = true
            }
            DpisLog.i("app list load deferred before onboarding or outside app workspace")
            return
        }
        val loadRequestedWhileOutsideWorkspace = pendingLoadAfterWorkspace
        pendingLoadAfterWorkspace = false
        val permissionReady = ensurePermissionBeforeLoad()
        DpisLog.i(
            "app list load permission gate: ready=" + permissionReady
                + ", forceReload=" + forceInstalledAppCatalogReload,
        )
        if (!permissionReady) {
            pendingLoadAfterPermission = true
            return
        }
        dispatchInstalledAppsLoad(forceInstalledAppCatalogReload || loadRequestedWhileOutsideWorkspace)
    }

    fun onRequestPermissionsResult(requestCode: Int): Boolean {
        if (requestCode != REQUEST_XIAOMI_GET_INSTALLED_APPS) {
            return false
        }
        permissionRequestInFlight = false
        val shouldReload = pendingLoadAfterPermission
        pendingLoadAfterPermission = false
        permissionRequestCompleted = true
        if (shouldReload && canLoadInstalledApps()) {
            dispatchInstalledAppsLoad(true)
        } else if (shouldReload) {
            pendingLoadAfterWorkspace = true
        }
        return true
    }

    fun start(request: MainViewModel.AppsLoadRequest) {
        markAppListTrace("DPIS.AppList.request")
        val requestId = request.requestId
        val forceInstalledAppCatalogReload = request.forceInstalledAppCatalogReload
        Thread({
            var settled: AppListLoadResult? = null
            try {
                val snapshot = loadInstalledApps(request)
                if (catalog.labelsResolved()) {
                    settled = snapshot
                } else {
                    activity.runOnUiThread {
                        traceAppList("DPIS.AppList.deliver") {
                            dispatchInstalledAppsLoadSnapshot(requestId, snapshot)
                        }
                    }
                    settled = resolveInstalledAppLabels(request)
                }
            } catch (throwable: Throwable) {
                DpisLog.e("list load failed", throwable)
            }
            val finalLoaded = settled
            DpisLog.i(
                "app list load finished: requestId=" + requestId
                    + ", loaded=" + (finalLoaded?.apps?.size ?: "null")
                    + ", forceReload=" + forceInstalledAppCatalogReload,
            )
            activity.runOnUiThread {
                traceAppList("DPIS.AppList.deliver") {
                    dispatchInstalledAppsLoadFinished(requestId, finalLoaded)
                }
            }
        }, "dpis-load-apps-$requestId").start()
    }

    fun loadScopeState(): ScopeState {
        val scopePackages = HashSet<String>()
        val service = DpisApplication.xposedService ?: return ScopeState(scopePackages, false)
        return try {
            scopePackages.addAll(service.scope)
            ScopeState(scopePackages, true)
        } catch (_: RuntimeException) {
            scopePackages.clear()
            ScopeState(scopePackages, false)
        }
    }

    fun shutdown() {
        if (packageChangesRegistered) {
            try {
                activity.applicationContext.unregisterReceiver(packageCatalogReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered with the application context.
            }
            packageChangesRegistered = false
        }
    }

    private fun canLoadInstalledApps(): Boolean =
        DpisApplication.isOnboardingCompleted() &&
                activity.startupSession.requireUiState().workspaceMode ==
                MainUiState.WorkspaceMode.APP

    private fun loadInstalledApps(request: MainViewModel.AppsLoadRequest): AppListLoadResult {
        val scopeState = traceAppList("DPIS.AppList.scope") { loadScopeState() }
        val loadedCatalog = traceAppList("DPIS.AppList.catalog") {
            catalog.loadInstalledAppCatalog(request.forceInstalledAppCatalogReload)
        }
        return prepareRows(loadedCatalog, scopeState, request)
    }

    private fun resolveInstalledAppLabels(request: MainViewModel.AppsLoadRequest): AppListLoadResult {
        val scopeState = traceAppList("DPIS.AppList.scope") { loadScopeState() }
        val loadedCatalog = traceAppList("DPIS.AppList.labels") { catalog.resolveInstalledAppLabels() }
        return prepareRows(loadedCatalog, scopeState, request)
    }

    private fun prepareRows(
        loadedCatalog: List<InstalledAppCatalogItem>,
        scopeState: ScopeState,
        request: MainViewModel.AppsLoadRequest,
    ): AppListLoadResult {
        val rows = traceAppList("DPIS.AppList.configRows") {
            InstalledAppCatalogPolicy.toAppListItems(
                loadedCatalog,
                activity.hookConfigStore,
                scopeState.packages,
                scopeState.known,
            )
        }
        return traceAppList("DPIS.AppList.sections") {
            AppListLoadResult.from(rows, request.appQuery, request.filterState)
        }
    }

    internal fun hasXiaomiInstalledAppsAccess(): Boolean {
        if (!isXiaomiPermissionDeclared()) return true
        return activity.checkPermission(
            XIAOMI_GET_INSTALLED_APPS_PERMISSION,
            Process.myPid(),
            Process.myUid(),
        ) == PackageManager.PERMISSION_GRANTED
    }

    internal fun requestXiaomiInstalledAppsAccessIfNeeded() {
        if (hasXiaomiInstalledAppsAccess() || permissionRequestInFlight) return
        permissionRequestInFlight = true
        DpisLog.i("installed apps permission request started")
        activity.requestXiaomiInstalledAppsPermission()
    }

    private fun ensurePermissionBeforeLoad(): Boolean {
        val xiaomiPermissionDeclared = isXiaomiPermissionDeclared()
        DpisLog.i(
            "installed apps permission state: sdk=" + Build.VERSION.SDK_INT
                + ", requestCompleted=" + permissionRequestCompleted
                + ", requestInFlight=" + permissionRequestInFlight
                + ", xiaomiPermissionDeclared=" + xiaomiPermissionDeclared,
        )
        if (permissionRequestCompleted || !xiaomiPermissionDeclared) {
            return true
        }
        return try {
            val permissionState = activity.checkPermission(
                XIAOMI_GET_INSTALLED_APPS_PERMISSION,
                Process.myPid(),
                Process.myUid(),
            )
            DpisLog.i(
                "installed apps permission check: granted="
                    + (permissionState == PackageManager.PERMISSION_GRANTED),
            )
            if (permissionState == PackageManager.PERMISSION_GRANTED) {
                return true
            }
            if (!permissionRequestInFlight) {
                permissionRequestInFlight = true
                DpisLog.i("installed apps permission request started")
                activity.requestXiaomiInstalledAppsPermission()
            }
            false
        } catch (_: RuntimeException) {
            true
        }
    }

    private fun isXiaomiPermissionDeclared(): Boolean {
        return try {
            activity.packageManager.getPermissionInfo(
                XIAOMI_GET_INSTALLED_APPS_PERMISSION,
                0,
            )
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    companion object {
        const val XIAOMI_GET_INSTALLED_APPS_PERMISSION =
            "com.android.permission.GET_INSTALLED_APPS"
        const val REQUEST_XIAOMI_GET_INSTALLED_APPS = 10022

        private fun packageCatalogFilter(): IntentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }

        private fun externalCatalogFilter(): IntentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE)
            addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
    }
}
