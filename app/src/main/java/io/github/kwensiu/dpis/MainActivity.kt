package io.github.kwensiu.dpis

import android.content.Intent
import android.Manifest
import android.app.ActivityManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.backup.ui.ConfigBackupHost
import io.github.kwensiu.dpis.applist.ui.AppListScrollStateStore
import io.github.kwensiu.dpis.applist.ui.InstalledAppsLoadSession
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.ui.FeedbackDiagnosticActivitySession
import io.github.kwensiu.dpis.home.ui.HomeWorkspaceSession
import io.github.kwensiu.dpis.hooks.SystemScopeCoordinator
import io.github.kwensiu.dpis.quirks.ui.WechatDpiHelp
import io.github.kwensiu.dpis.process.ui.ProcessActionHost
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.ui.ModuleRuntimeReloadNoticeCoordinator
import io.github.kwensiu.dpis.runtime.ui.RuntimeLaunchSession
import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.ui.MainHostWiringSession
import io.github.kwensiu.dpis.ui.MainStartupSession
import io.github.kwensiu.dpis.ui.MainWorkspaceSession
import io.github.kwensiu.dpis.templates.ui.TemplateWorkspaceCoordinator
import io.github.kwensiu.dpis.ui.SecondaryActivityNavigator
import io.github.kwensiu.dpis.updates.ui.MainUpdateSession

class MainActivity :
    LocalizedActivity(),
    DpisApplication.ServiceStateListener {

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                showToast(R.string.feedback_diagnostic_notification_permission_denied)
            }
        }
    private val xiaomiPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            installedAppsLoadSession.onRequestPermissionsResult(
                InstalledAppsLoadSession.REQUEST_XIAOMI_GET_INSTALLED_APPS,
            )
        }
    private val activityResultLaunchers = registerActivityResultLaunchers()

    private val diagnosticPermissionPreferences by lazy {
        getSharedPreferences("diagnostic_permissions", MODE_PRIVATE)
    }

    internal val updateSession: MainUpdateSession = MainUpdateSession(
        this,
        isInstalledAppsPermissionAvailable = {
            installedAppsLoadSession.hasXiaomiInstalledAppsAccess()
        },
        requestInstalledAppsPermission = {
            installedAppsLoadSession.requestXiaomiInstalledAppsAccessIfNeeded()
        },
        onHomeUpdateStateChanged = { startupSession.bindHomeWorkspaceIfVisible() },
        onAppearanceChanged = { mainWorkspaceSession.composeShell()?.applyAppearanceInPlace() },
        onConfigurationChanged = {
            mainWorkspaceSession.composeShell()?.applyConfigurationInPlace()
        },
    )
    internal val wechatHelp = WechatDpiHelp(this) { mainWorkspaceSession.composeShell() }
    internal val saveHandler = AppConfigSaveHandler()
    internal val systemScopeCoordinator: SystemScopeCoordinator = SystemScopeCoordinator(
        object : SystemScopeCoordinator.Host {
            override fun showToast(messageResId: Int, vararg formatArgs: Any?) {
                this@MainActivity.showToast(messageResId, *formatArgs)
            }

            override fun requestAppsLoad() {
                startupSession.requestAppsLoad()
            }

            override fun runOnUiThread(runnable: Runnable) {
                this@MainActivity.runOnUiThread(runnable)
            }
        },
    )
    internal val installedAppsLoadSession = InstalledAppsLoadSession(
        this,
        dispatchInstalledAppsLoad = { startupSession.dispatchInstalledAppsLoad(it) },
        dispatchInstalledAppsLoadSnapshot = { requestId, loaded ->
            startupSession.dispatchInstalledAppsLoadSnapshot(requestId, loaded)
        },
        dispatchInstalledAppsLoadFinished = { requestId, loaded ->
            startupSession.dispatchInstalledAppsLoadFinished(requestId, loaded)
        },
    )
    internal val secondaryNavigation = SecondaryActivityNavigator(this)
    internal val hostWiringSession = MainHostWiringSession(this, secondaryNavigation)
    internal val mainWorkspaceSession = MainWorkspaceSession(this, hostWiringSession)
    private val moduleRuntimeReloadNoticeCoordinator = ModuleRuntimeReloadNoticeCoordinator(this)
    private val processActionHost = ProcessActionHost(
        this,
        beforeTargetLaunch = { packageName ->
            if (PackageRuntimeProperties.shared.sync(packageName, hookConfigStore)) {
                null
            } else {
                getString(R.string.process_action_sync_failed)
            }
        },
        composeShell = { mainWorkspaceSession.composeShell() },
    )
    internal val runtimeLaunchSession = RuntimeLaunchSession(
        this,
        requestAppsLoad = { startupSession.requestAppsLoad() },
        composeShell = { mainWorkspaceSession.composeShell() },
        executeProcessAction = processActionHost::execute,
    )
    internal val homeWorkspaceSession = HomeWorkspaceSession(
        this,
        loadScopeState = { installedAppsLoadSession.loadScopeState() },
        quickItemCount = { startupSession.ensureWorkspaceSession().quickItemCount() },
        homeUpdateUiState = { updateSession.homeUpdateUiState },
        checkForUpdatesNow = { updateSession.checkForUpdatesNow() },
        setCurrentAppListPage = { page, submit ->
            startupSession.setCurrentAppListPage(page, submit)
        },
        dispatch = { startupSession.dispatch(it) },
        bindHomeWorkspace = { mainWorkspaceSession.bindHomeWorkspace() },
        secondaryNavigation = secondaryNavigation,
    )
    internal val startupSession: MainStartupSession = MainStartupSession(
        this,
        updateSession,
        hostWiringSession,
        mainWorkspaceSession,
        showModuleRuntimeReloadAdvice = { onDismissed ->
            moduleRuntimeReloadNoticeCoordinator.maybeShow(onDismissed)
        },
    )
    internal val scrollStateStore = AppListScrollStateStore()

    override fun onUnhandledTaskRootBack() {
        moveTaskToBack(true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isDuplicateMainEntry(intent.action, intent.categories, isTaskRoot, ::currentTaskRootClass)) {
            finish()
            return
        }
        startupSession.launch(savedInstanceState)
    }

    private fun currentTaskRootClass(): String? {
        val manager = getSystemService(ActivityManager::class.java) ?: return null
        val currentId = taskId
        for (task in manager.appTasks) {
            val info = try {
                task.taskInfo
            } catch (_: IllegalArgumentException) {
                // A task can disappear after appTasks returns its handle.
                null
            } ?: continue
            @Suppress("DEPRECATION")
            val id = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.taskId else info.id
            if (id == currentId) {
                return info.baseActivity?.takeIf { it.packageName == packageName }?.className
            }
        }
        return null
    }

    override fun onStart() {
        super.onStart()
        startupSession.onStart()
    }

    override fun onResume() {
        super.onResume()
        startupSession.onResume()
    }

    override fun handleAppearanceChangeOnResume(): Boolean {
        val shell = mainWorkspaceSession.composeShell() ?: return false
        shell.applyAppearanceInPlace()
        return true
    }

    override fun onStop() {
        startupSession.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        startupSession.onDestroy()
        super.onDestroy()
    }

    override fun onServiceStateChanged() {
        runOnUiThread { startupSession.onServiceStateChanged() }
    }

    internal fun launchActivityForResult(intent: Intent, requestCode: Int) {
        activityResultLaunchers.getValue(requestCode).launch(intent)
    }

    internal fun requestXiaomiInstalledAppsPermission() {
        xiaomiPermissionLauncher.launch(
            InstalledAppsLoadSession.XIAOMI_GET_INSTALLED_APPS_PERMISSION,
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        startupSession.onSaveInstanceState(outState)
    }

    @Deprecated("Use a ViewModel to retain state across configuration changes.")
    override fun onRetainCustomNonConfigurationInstance(): Any {
        return startupSession.retainNonConfigurationInstance()
    }

    fun showToast(messageResId: Int) {
        showToast(getString(messageResId))
    }

    fun showToast(messageResId: Int, vararg formatArgs: Any?) {
        showToast(getString(messageResId, *formatArgs))
    }

    fun showPluralToast(messageResId: Int, quantity: Int, vararg formatArgs: Any?) {
        showToast(resources.getQuantityString(messageResId, quantity, *formatArgs))
    }

    internal fun requestDiagnosticNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
            || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            || diagnosticPermissionPreferences.getBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, false)
        ) {
            return
        }
        diagnosticPermissionPreferences.edit {
            putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true)
        }
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    internal fun diagnosticNotificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
            || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun registerActivityResultLaunchers(): Map<Int, ActivityResultLauncher<Intent>> =
        listOf(
            ConfigBackupHost.REQUEST_EXPORT,
            ConfigBackupHost.REQUEST_IMPORT,
            FeedbackDiagnosticActivitySession.SAVE_REQUEST,
            TemplateWorkspaceCoordinator.REQUEST_TARGET_SELECTION,
        ).associateWith { requestCode ->
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                startupSession.onActivityResult(
                    requestCode,
                    result.resultCode,
                    result.data,
                )
            }
        }

    private fun showToast(message: CharSequence?) {
        if (isFinishing || isDestroyed) {
            return
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    fun resolvePackageVersionName(packageName: String?): String {
        if (packageName.isNullOrBlank()) {
            return ""
        }
        return try {
            packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        } catch (_: PackageManager.NameNotFoundException) {
            ""
        }
    }

    val hookConfigStore: DpisConfigStore?
        get() = DpisApplication.getActiveHookConfigStore(this)

    private companion object {
        const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "post_notifications_requested"
    }
}

internal fun isDuplicateMainEntry(
    action: String?,
    categories: Set<String>?,
    isTaskRoot: Boolean,
    currentTaskRootClass: () -> String?,
): Boolean {
    if (isTaskRoot || action != Intent.ACTION_MAIN || categories == null) return false
    if (Intent.CATEGORY_LAUNCHER !in categories &&
        "de.robv.android.xposed.category.MODULE_SETTINGS" !in categories
    ) return false

    // A manager can launch us inside its own task. Only yield to an existing DPIS root.
    val root = currentTaskRootClass()
    val main = MainActivity::class.java.name
    return root == main || root == "${main}Launcher"
}
