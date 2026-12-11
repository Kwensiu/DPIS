package com.dpis.module

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import com.dpis.module.appconfig.AppConfigSaveHandler
import com.dpis.module.applist.ui.AppListScrollStateStore
import com.dpis.module.applist.ui.InstalledAppsLoadSession
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.home.ui.HomeWorkspaceSession
import com.dpis.module.hooks.SystemScopeCoordinator
import com.dpis.module.quirks.ui.WechatDpiHelp
import com.dpis.module.runtime.ui.RuntimeLaunchSession
import com.dpis.module.settings.LocalizedActivity
import com.dpis.module.ui.MainHostWiringSession
import com.dpis.module.ui.MainStartupSession
import com.dpis.module.ui.MainWorkspaceSession
import com.dpis.module.ui.SecondaryActivityNavigator
import com.dpis.module.updates.ui.MainUpdateSession

class MainActivity :
    LocalizedActivity(),
    DpisApplication.ServiceStateListener {

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                showToast(R.string.feedback_diagnostic_notification_permission_denied)
            }
        }

    private val diagnosticPermissionPreferences by lazy {
        getSharedPreferences("diagnostic_permissions", MODE_PRIVATE)
    }

    internal val updateSession: MainUpdateSession = MainUpdateSession(
        this,
        onHomeUpdateStateChanged = { startupSession.bindHomeWorkspaceIfVisible() },
        onAppearanceChanged = { mainWorkspaceSession.composeShell()?.applyAppearanceInPlace() },
        onConfigurationChanged = {
            mainWorkspaceSession.composeShell()?.applyConfigurationInPlace()
        },
    )
    internal val wechatHelp = WechatDpiHelp(this) { mainWorkspaceSession.composeShell() }
    internal val runtimeLaunchSession = RuntimeLaunchSession(
        this,
        requestAppsLoad = { startupSession.requestAppsLoad() },
        composeShell = { mainWorkspaceSession.composeShell() },
    )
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
    )
    internal val scrollStateStore = AppListScrollStateStore()

    internal val restartActionState: com.dpis.module.process.ui.RestartActionState
        get() = startupSession.restartActionState

    override fun onUnhandledTaskRootBack() {
        moveTaskToBack(true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startupSession.launch(savedInstanceState)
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

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        startupSession.onActivityResult(requestCode, resultCode, data)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        startupSession.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        startupSession.onRequestPermissionsResult(requestCode)
    }

    override fun onRetainCustomNonConfigurationInstance(): Any {
        return startupSession.retainNonConfigurationInstance()
    }

    fun showToast(messageResId: Int) {
        showToast(getString(messageResId))
    }

    fun showToast(messageResId: Int, vararg formatArgs: Any?) {
        showToast(getString(messageResId, *formatArgs))
    }

    internal fun requestDiagnosticNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
            || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            || diagnosticPermissionPreferences.getBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, false)
        ) {
            return
        }
        diagnosticPermissionPreferences.edit()
            .putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true)
            .apply()
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    internal fun diagnosticNotificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
            || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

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
